package com.example.odon_booking

import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat

/**
 * Runs only while the alarm rings. A phone that does not read WhatsApp has
 * nothing else keeping Odon alive, so Android would freeze it mid-ring.
 */
class ReceiptRingService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        running = this
        val ringing = ReceiptStore.get(this).shouldRing()
        try {
            // Always first: Android closes an app that starts this kind of
            // service and does not show its notification.
            ServiceCompat.startForeground(
                this, ReceiptAlarm.NOTIFICATION_ID, ReceiptAlarm.notification(this, ringing),
                if (Build.VERSION.SDK_INT >= 29) ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK else 0
            )
        } catch (e: Exception) {
            Log.w(TAG, "Ringing without the service: ${e.javaClass.simpleName}")
            stopSelf()
            return START_NOT_STICKY
        }
        if (!ringing) finish()
        // Shows the right notification, and rings again if Android restarted us.
        ReceiptAlarm.sync(this)
        return if (ringing) START_STICKY else START_NOT_STICKY
    }

    private fun finish() {
        // Leaves the notification for ReceiptAlarm to update or remove.
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_DETACH)
        stopSelf()
    }

    override fun onDestroy() {
        if (running === this) running = null
        super.onDestroy()
    }

    companion object {
        private const val TAG = "ReceiptRingService"
        private var running: ReceiptRingService? = null

        /** Android may refuse when Odon is in the background; it still rings then. */
        fun start(app: Context) {
            try {
                ContextCompat.startForegroundService(app, Intent(app, ReceiptRingService::class.java))
            } catch (e: Exception) {
                Log.w(TAG, "Not allowed to start: ${e.javaClass.simpleName}")
            }
        }

        /** One that is still starting sees for itself that ringing has stopped. */
        fun stop() {
            running?.finish()
        }
    }
}
