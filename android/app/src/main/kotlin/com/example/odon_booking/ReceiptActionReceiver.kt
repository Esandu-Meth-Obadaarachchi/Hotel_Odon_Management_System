package com.example.odon_booking

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** The notification's Silence button, and swiping the notification away. */
class ReceiptActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val store = ReceiptStore.get(context)
        when (intent.action) {
            SILENCE -> store.silence()
            // While it still rings, a swipe is not an answer: sync() shows it again.
            DISMISSED -> if (!store.shouldRing()) store.hideNotification()
        }
        ReceiptAlarm.sync(context)
    }

    companion object {
        const val SILENCE = "com.example.odon_booking.SILENCE"
        const val DISMISSED = "com.example.odon_booking.DISMISSED"
    }
}
