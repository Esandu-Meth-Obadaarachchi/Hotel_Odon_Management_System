package com.example.odon_booking

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import com.google.android.gms.tasks.Tasks
import com.google.firebase.messaging.FirebaseMessaging
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * Shares the list with the server: every other phone and the web app can show,
 * ring for and clear it. Works with the app closed, using a device key that can
 * only reach /receipts/sync.
 *
 * The alarm never depends on this: with no internet, or a server without the
 * route, everything still works on this phone.
 */
object ReceiptSync {
    private const val TAG = "ReceiptSync"
    private const val RINGING_MS = 15_000L // so a clear on the web stops the ringing soon
    private const val QUIET_MS = 60_000L

    @Volatile private var asking = false
    private val worker = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())

    private fun prefs(context: Context) = context.getSharedPreferences("receipt_link", Context.MODE_PRIVATE)

    fun isLinked(context: Context) = prefs(context).getString("key", null) != null

    /** True when the server can ring this phone while Odon is closed. */
    fun isWakeable(context: Context) = prefs(context).getBoolean("wakes", false)

    fun link(context: Context, key: String, baseUrl: String) {
        prefs(context).edit().putString("key", key).putString("baseUrl", baseUrl).apply()
        now(context, ask = true)
    }

    /**
     * Syncs now, then keeps checking while anything is waiting. [ask] contacts
     * the server even when this phone has nothing to tell it.
     */
    fun now(context: Context, ask: Boolean = false) {
        if (ask) asking = true
        val app = context.applicationContext
        main.post {
            main.removeCallbacksAndMessages(null)
            worker.execute {
                val store = ReceiptStore.get(app)
                try {
                    if (asking || store.needsSync()) {
                        asking = false
                        run(app, store)
                    }
                } catch (e: Exception) {
                    asking = true
                    Log.w(TAG, "Sync failed, will retry: ${e.javaClass.simpleName}")
                }
                if (isLinked(app) && store.needsSync()) {
                    main.postDelayed({ now(app) }, if (store.shouldRing()) RINGING_MS else QUIET_MS)
                }
            }
        }
    }

    private fun run(app: Context, store: ReceiptStore) {
        val key = prefs(app).getString("key", null) ?: return
        val baseUrl = prefs(app).getString("baseUrl", null) ?: return
        val token = pushToken()
        val items = store.itemsToSync()
        val connection = URL("$baseUrl/receipts/sync").openConnection() as HttpURLConnection
        try {
            connection.requestMethod = "POST"
            connection.connectTimeout = 10_000
            connection.readTimeout = 15_000
            connection.doOutput = true
            connection.setRequestProperty("Content-Type", "application/json; charset=utf-8")
            connection.setRequestProperty("x-device-key", key)
            connection.outputStream.use {
                it.write(JSONObject().put("items", items).put("pushToken", token).toString().toByteArray())
            }
            when (val status = connection.responseCode) {
                200 -> {
                    val reply = JSONObject(connection.inputStream.bufferedReader().use { it.readText() })
                    val clearedHere = (0 until items.length()).map(items::getJSONObject)
                        .filter { it.optBoolean("cleared") }.map { it.getString("id") }.toSet()
                    var changed = store.applySync(clearedHere, strings(reply.getJSONArray("cleared")))
                    // Found by another phone, in case its message did not reach us.
                    val waiting = reply.optJSONArray("pending") ?: JSONArray()
                    for (i in 0 until waiting.length()) {
                        val item = waiting.getJSONObject(i)
                        if (item.optBoolean("fresh") && store.addFromServer(
                                item.getString("id"), item.getString("sender"),
                                item.getString("type"), item.getLong("time")
                            )
                        ) changed = true
                    }
                    prefs(app).edit().putBoolean("wakes", reply.optBoolean("wakes")).apply()
                    if (changed) ReceiptAlarm.sync(app)
                }
                // No longer accepted: the app links again after the next sign-in.
                401 -> prefs(app).edit().remove("key").apply()
                else -> Log.w(TAG, "Server answered $status")
            }
        } finally {
            connection.disconnect()
        }
    }

    /** Firebase's address for this phone, or null without Google Play services. */
    private fun pushToken(): String? = try {
        Tasks.await(FirebaseMessaging.getInstance().token, 10, TimeUnit.SECONDS)
    } catch (e: Exception) {
        Log.w(TAG, "No push token: ${e.javaClass.simpleName}")
        null
    }

    private fun strings(list: JSONArray) = (0 until list.length()).map(list::getString).toSet()
}
