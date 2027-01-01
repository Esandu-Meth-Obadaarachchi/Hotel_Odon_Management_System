package com.example.odon_booking

import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage

/**
 * Hears from the server that another phone found a payment, or that someone
 * cleared one. Android starts it for each message, even with the app closed.
 */
class ReceiptPushService : FirebaseMessagingService() {

    override fun onNewToken(token: String) = ReceiptSync.now(this, ask = true)

    override fun onMessageReceived(message: RemoteMessage) {
        if (!ReceiptSync.isLinked(this)) return
        val data = message.data
        val id = data["id"] ?: return
        val store = ReceiptStore.get(this)
        val changed = when (data["kind"]) {
            "new" -> store.addFromServer(
                id, data["sender"] ?: "Unknown sender", data["type"] ?: ReceiptClassifier.PHOTO,
                data["time"]?.toLongOrNull() ?: System.currentTimeMillis()
            )
            "cleared" -> store.clearedOnServer(id)
            else -> false
        }
        if (changed) {
            ReceiptAlarm.sync(this)
            ReceiptSync.now(this)
        }
    }
}
