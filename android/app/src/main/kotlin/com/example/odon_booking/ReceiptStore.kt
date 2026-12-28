package com.example.odon_booking

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

/**
 * "Payments to check", saved on this phone only: sender, type and time, never
 * the message text. Kept in the no-backup folder so guest names are not copied
 * to a Google account.
 */
class ReceiptStore private constructor(context: Context) {
    private val file = File(context.noBackupFilesDir, "receipts.json")
    private val prefs = context.getSharedPreferences("receipt_settings", Context.MODE_PRIVATE)
    private var pending = JSONArray()
    private var history = JSONArray()
    private var seen = JSONArray()

    /** Also read ordinary WhatsApp, so the feature can be tried without Business. */
    var includePersonal: Boolean
        get() = prefs.getBoolean("includePersonal", false)
        set(value) = prefs.edit().putBoolean("includePersonal", value).apply()

    init {
        try {
            if (file.exists()) {
                val saved = JSONObject(file.readText())
                pending = saved.getJSONArray("pending")
                history = saved.getJSONArray("history")
                seen = saved.getJSONArray("seen")
            }
        } catch (e: Exception) {
            // Keep the damaged file for inspection and carry on alerting.
            file.renameTo(File(file.path + ".damaged"))
            pending = JSONArray(); history = JSONArray(); seen = JSONArray()
        }
    }

    /** Adds an item unless this message was already handled. True when added. */
    @Synchronized
    fun add(key: String, sender: String, type: String, time: Long): Boolean {
        for (i in 0 until seen.length()) if (seen.getString(i) == key) return false
        seen = last(seen.put(key), 500)
        pending.put(
            JSONObject()
                .put("id", UUID.randomUUID().toString())
                .put("sender", sender)
                .put("type", type)
                .put("time", time)
        )
        save()
        return true
    }

    /** Moves one item, or all of them when [id] is null, to the history. */
    @Synchronized
    fun clear(id: String?) {
        val keep = JSONArray()
        for (i in 0 until pending.length()) {
            val item = pending.getJSONObject(i)
            if (id == null || item.getString("id") == id) {
                history.put(item.put("clearedAt", System.currentTimeMillis()))
            } else {
                keep.put(item)
            }
        }
        pending = keep
        history = last(history, 100)
        save()
    }

    /** Waiting items, plus cleared ones the server has not heard about. */
    @Synchronized
    fun itemsToSync(): JSONArray {
        val out = JSONArray()
        fun add(item: JSONObject, cleared: Boolean) {
            out.put(
                JSONObject().put("id", item.getString("id")).put("sender", item.getString("sender"))
                    .put("type", item.getString("type")).put("time", item.getLong("time"))
                    .put("cleared", cleared)
            )
        }
        for (i in 0 until history.length()) {
            val item = history.getJSONObject(i)
            if (!item.optBoolean("clearSent")) add(item, true)
        }
        for (i in 0 until pending.length()) add(pending.getJSONObject(i), false)
        return out
    }

    @Synchronized fun needsSync() = itemsToSync().length() > 0

    /** Applies the server's reply. True when it cleared something here. */
    @Synchronized
    fun applySync(clearsSent: Set<String>, clearedElsewhere: Set<String>): Boolean {
        for (i in 0 until history.length()) {
            val item = history.getJSONObject(i)
            if (item.getString("id") in clearsSent) item.put("clearSent", true)
        }
        val keep = JSONArray()
        for (i in 0 until pending.length()) {
            val item = pending.getJSONObject(i)
            if (item.getString("id") in clearedElsewhere) {
                history.put(item.put("clearedAt", System.currentTimeMillis()).put("clearSent", true))
            } else {
                keep.put(item)
            }
        }
        val changed = keep.length() != pending.length()
        pending = keep
        if (changed || clearsSent.isNotEmpty()) save()
        return changed
    }

    /** Stops the ringing for everything waiting now. The items stay listed. */
    @Synchronized
    fun silence() = mark("silenced")

    /** The quiet notification was swiped away; the items stay listed. */
    @Synchronized
    fun hideNotification() = mark("hidden")

    private fun mark(flag: String) {
        for (i in 0 until pending.length()) pending.getJSONObject(i).put(flag, true)
        save()
    }

    private fun anyWithout(flag: String): Boolean {
        for (i in 0 until pending.length()) if (!pending.getJSONObject(i).optBoolean(flag)) return true
        return false
    }

    /** True while an item has been neither silenced nor cleared. */
    @Synchronized fun shouldRing() = anyWithout("silenced")
    @Synchronized fun shouldShow() = anyWithout("hidden")

    @Synchronized fun pendingCount() = pending.length()
    @Synchronized fun latestPending(): JSONObject? = pending.optJSONObject(pending.length() - 1)
    @Synchronized fun pendingJson() = pending.toString()
    @Synchronized fun historyJson() = history.toString()

    private fun last(list: JSONArray, max: Int): JSONArray {
        if (list.length() <= max) return list
        val out = JSONArray()
        for (i in list.length() - max until list.length()) out.put(list.get(i))
        return out
    }

    // Write to a second file and swap, so a crash cannot leave half a file.
    private fun save() {
        val temp = File(file.path + ".tmp")
        temp.writeText(
            JSONObject().put("pending", pending).put("history", history).put("seen", seen).toString()
        )
        if (!temp.renameTo(file)) file.writeText(temp.readText())
    }

    companion object {
        @Volatile private var instance: ReceiptStore? = null
        fun get(context: Context): ReceiptStore = instance ?: synchronized(this) {
            instance ?: ReceiptStore(context.applicationContext).also { instance = it }
        }
    }
}
