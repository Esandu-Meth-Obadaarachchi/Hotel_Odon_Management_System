package com.example.odon_booking

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.VibrationEffect
import android.os.Vibrator
import android.util.Log
import androidx.core.app.NotificationCompat

/**
 * Rings, and keeps an Odon notification up, while any payment is waiting. The
 * only way to stop it is to clear the items in the app.
 *
 * It rings for 30 seconds in every minute, on the alarm volume, so the phone's
 * silent switch does not mute it.
 */
object ReceiptAlarm {
    const val EXTRA_OPEN = "openReceipts"
    private const val CHANNEL = "payments_to_check"
    private const val NOTIFICATION_ID = 7001
    private const val RING_MS = 30_000L
    private const val PAUSE_MS = 30_000L
    private const val TAG = "ReceiptAlarm"

    private val main = Handler(Looper.getMainLooper())
    // Separate, so stopping the ring never drops a waiting sync() for a new item.
    private val ringer = Handler(Looper.getMainLooper())
    private var active = false
    private var player: MediaPlayer? = null
    private var savedVolume: Int? = null
    private var wakeLock: PowerManager.WakeLock? = null

    /** Makes the alarm and notification match the list. Safe to call any time. */
    fun sync(context: Context) {
        val app = context.applicationContext
        main.post {
            if (ReceiptStore.get(app).pendingCount() == 0) {
                stop(app)
            } else {
                showNotification(app)
                if (!active) {
                    active = true
                    ring(app)
                }
            }
        }
    }

    private fun ring(app: Context) {
        if (!active) return
        // Held across the pause as well, otherwise a sleeping phone would not
        // wake up for the next ring.
        val lock = wakeLock ?: (app.getSystemService(Context.POWER_SERVICE) as PowerManager)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "odon:receiptAlarm")
            .apply { setReferenceCounted(false) }.also { wakeLock = it }
        lock.acquire(RING_MS + PAUSE_MS + 10_000L)

        startSound(app)
        vibrate(app)
        ringer.postDelayed({ if (active) quiet(app) }, RING_MS)
        ringer.postDelayed({ ring(app) }, RING_MS + PAUSE_MS)
    }

    private fun startSound(app: Context) {
        quiet(app)
        val audio = app.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        try {
            savedVolume = audio.getStreamVolume(AudioManager.STREAM_ALARM)
            audio.setStreamVolume(
                AudioManager.STREAM_ALARM, audio.getStreamMaxVolume(AudioManager.STREAM_ALARM), 0
            )
        } catch (e: Exception) {
            Log.w(TAG, "Could not raise the alarm volume", e)
        }
        val sounds = listOf(RingtoneManager.TYPE_ALARM, RingtoneManager.TYPE_RINGTONE, RingtoneManager.TYPE_NOTIFICATION)
        for (type in sounds) {
            val uri = RingtoneManager.getActualDefaultRingtoneUri(app, type)
                ?: RingtoneManager.getDefaultUri(type) ?: continue
            val candidate = MediaPlayer()
            try {
                candidate.setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ALARM)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build()
                )
                candidate.setDataSource(app, uri)
                candidate.isLooping = true
                candidate.prepare()
                candidate.start()
                player = candidate
                return
            } catch (e: Exception) {
                Log.w(TAG, "Alarm sound $type failed", e)
                candidate.release()
            }
        }
    }

    private fun vibrate(app: Context) {
        try {
            val vibrator = app.getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val attributes = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).build()
                vibrator.vibrate(VibrationEffect.createWaveform(longArrayOf(0, 800, 600), 0), attributes)
            } else {
                @Suppress("DEPRECATION") vibrator.vibrate(longArrayOf(0, 800, 600), 0)
            }
        } catch (e: Exception) {
            Log.w(TAG, "Vibration failed", e)
        }
    }

    /** Ends the current ring and puts the user's alarm volume back. */
    private fun quiet(app: Context) {
        player?.let { try { it.stop() } catch (_: Exception) {}; it.release() }
        player = null
        (app.getSystemService(Context.VIBRATOR_SERVICE) as Vibrator).cancel()
        savedVolume?.let {
            try {
                (app.getSystemService(Context.AUDIO_SERVICE) as AudioManager)
                    .setStreamVolume(AudioManager.STREAM_ALARM, it, 0)
            } catch (_: Exception) {}
        }
        savedVolume = null
    }

    private fun stop(app: Context) {
        active = false
        ringer.removeCallbacksAndMessages(null)
        quiet(app)
        wakeLock?.let { if (it.isHeld) it.release() }
        (app.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).cancel(NOTIFICATION_ID)
    }

    private fun showNotification(app: Context) {
        val manager = app.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL, "Payments to check", NotificationManager.IMPORTANCE_HIGH).apply {
                    description = "Shown until each payment is cleared in the app"
                    setSound(null, null) // the alarm above makes the sound
                    enableVibration(false)
                }
            )
        }
        val store = ReceiptStore.get(app)
        val count = store.pendingCount()
        val latest = store.latestPending() ?: return
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        val open = PendingIntent.getActivity(
            app, 1,
            Intent(app, MainActivity::class.java).putExtra(EXTRA_OPEN, true)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            flags
        )
        // Android 14+ lets people swipe away even "ongoing" notifications.
        val dismissed = PendingIntent.getBroadcast(app, 2, Intent(app, ReceiptDismissedReceiver::class.java), flags)
        val kind = if (latest.getString("type") == ReceiptClassifier.DOCUMENT) "document" else "photo"
        val notification = NotificationCompat.Builder(app, CHANNEL)
            .setSmallIcon(R.drawable.ic_receipt_alert)
            .setContentTitle(if (count == 1) "Payment to check" else "$count payments to check")
            .setContentText("${latest.getString("sender")} sent a $kind. Open Odon and press Clear.")
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setOngoing(true)
            .setAutoCancel(false)
            .setContentIntent(open)
            .setDeleteIntent(dismissed)
            .build()
        notification.flags = notification.flags or Notification.FLAG_NO_CLEAR
        try {
            manager.notify(NOTIFICATION_ID, notification)
        } catch (e: SecurityException) {
            Log.w(TAG, "Notifications are not allowed", e)
        }
    }
}
