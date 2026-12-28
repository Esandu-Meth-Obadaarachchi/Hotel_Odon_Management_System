package com.example.odon_booking

import android.app.Notification
import android.os.Build
import android.os.Bundle
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.util.Log
import androidx.core.app.NotificationCompat
import org.json.JSONArray
import org.json.JSONObject
import java.security.MessageDigest

/**
 * Android starts this service itself, including after a restart, once the user
 * grants notification access. It works with the app closed.
 */
class ReceiptListenerService : NotificationListenerService() {

    override fun onListenerConnected() {
        connected = true
        // Picks up receipts that arrived while the service was not running, and
        // resumes the alarm for anything still waiting.
        try {
            activeNotifications?.forEach(::handle)
        } catch (e: Exception) {
            Log.w(TAG, "Could not read current notifications", e)
        }
        ReceiptAlarm.sync(this)
        ReceiptSync.now(this)
    }

    override fun onListenerDisconnected() { connected = false }

    override fun onDestroy() {
        connected = false
        super.onDestroy()
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) = handle(sbn)

    private fun handle(sbn: StatusBarNotification) {
        val store = ReceiptStore.get(this)
        val wanted = sbn.packageName == BUSINESS || (sbn.packageName == PERSONAL && store.includePersonal)
        if (!wanted) return
        try {
            read(sbn, store)
        } catch (e: Exception) {
            // One odd notification must not stop the listener. No content logged.
            Log.e(TAG, "Could not read a WhatsApp notification: ${e.javaClass.simpleName}")
        }
    }

    private fun read(sbn: StatusBarNotification, store: ReceiptStore) {
        val n = sbn.notification
        val extras = n.extras ?: Bundle.EMPTY
        val style = NotificationCompat.MessagingStyle.extractMessagingStyleFromNotification(n)
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()
        val text = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()
        val summary = n.flags and Notification.FLAG_GROUP_SUMMARY != 0
        val group = style?.isGroupConversation == true ||
            extras.getBoolean("android.isGroupConversation", false)

        val messages = style?.messages.orEmpty()
        var alerted = 0
        if (!summary && !group) {
            if (messages.isNotEmpty()) {
                // One notification repeats the chat's earlier unread messages,
                // so each message is checked and remembered on its own.
                for (m in messages) {
                    val body = m.text?.toString()
                    val type = ReceiptClassifier.classify(body, m.dataMimeType) ?: continue
                    val sender = title ?: m.person?.name?.toString() ?: "Unknown sender"
                    if (store.add(key(sbn, m.timestamp, body), sender, type, m.timestamp)) alerted++
                }
            } else {
                val type = ReceiptClassifier.classify(text, null)
                    ?: if (extras.containsKey(Notification.EXTRA_PICTURE)) ReceiptClassifier.PHOTO else null
                if (type != null) {
                    val time = if (n.`when` > 0) n.`when` else sbn.postTime
                    if (store.add(key(sbn, time, text), title ?: "Unknown sender", type, time)) alerted++
                }
            }
        }
        if (alerted > 0) {
            ReceiptAlarm.sync(this)
            ReceiptSync.now(this)
        }

        if (DebugCapture.isOn()) {
            val rawMessages = JSONArray()
            for (m in messages) {
                rawMessages.put(
                    JSONObject().put("sender", m.person?.name?.toString() ?: "(none)")
                        .put("text", m.text?.toString() ?: "(none)")
                        .put("mimeType", m.dataMimeType ?: "(none)")
                        .put("time", m.timestamp)
                )
            }
            DebugCapture.add(
                JSONObject().put("package", sbn.packageName).put("time", sbn.postTime)
                    .put("title", title ?: "(none)").put("text", text ?: "(none)")
                    .put("bigText", extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString() ?: "(none)")
                    .put("template", extras.getString(Notification.EXTRA_TEMPLATE) ?: "(none)")
                    .put("category", n.category ?: "(none)")
                    .put("isGroup", group).put("isSummary", summary)
                    .put("extraKeys", extras.keySet().sorted().joinToString(", "))
                    .put("messages", rawMessages)
                    .put("newAlerts", alerted)
            )
        }
    }

    /** A one-way fingerprint, so no message text is written to storage. */
    private fun key(sbn: StatusBarNotification, time: Long, text: String?): String {
        val raw = "${sbn.packageName}|${sbn.tag}|${sbn.id}|$time|${text.orEmpty()}"
        return MessageDigest.getInstance("SHA-256").digest(raw.toByteArray())
            .joinToString("") { "%02x".format(it) }
    }

    companion object {
        private const val TAG = "ReceiptListener"
        const val BUSINESS = "com.whatsapp.w4b"
        const val PERSONAL = "com.whatsapp"
        @Volatile var connected = false
            private set
    }
}
