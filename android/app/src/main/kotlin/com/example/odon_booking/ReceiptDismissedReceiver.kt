package com.example.odon_booking

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** Puts the notification back when it is swiped away before being cleared. */
class ReceiptDismissedReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) = ReceiptAlarm.sync(context)
}
