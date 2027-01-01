package com.example.odon_booking

import android.Manifest
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.service.notification.NotificationListenerService
import androidx.core.app.NotificationManagerCompat
import io.flutter.embedding.android.FlutterActivity
import io.flutter.embedding.engine.FlutterEngine
import io.flutter.plugin.common.MethodCall
import io.flutter.plugin.common.MethodChannel

class MainActivity : FlutterActivity() {
    private var channel: MethodChannel? = null

    override fun configureFlutterEngine(flutterEngine: FlutterEngine) {
        super.configureFlutterEngine(flutterEngine)
        channel = MethodChannel(flutterEngine.dartExecutor.binaryMessenger, "odon/receipts").apply {
            setMethodCallHandler(::onCall)
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        silenceIfTapped()
        if (takeOpenRequest()) channel?.invokeMethod("openReceipts", null)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        // Reopening from recent apps replays the old tap; it must not silence a
        // payment that arrived since.
        if (intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0) {
            intent.removeExtra(ReceiptAlarm.EXTRA_OPEN)
        }
        super.onCreate(savedInstanceState)
        silenceIfTapped()
    }

    /** Someone tapped the notification, so they have seen it: stop ringing. */
    private fun silenceIfTapped() {
        if (intent?.getBooleanExtra(ReceiptAlarm.EXTRA_OPEN, false) == true) silence()
    }

    private fun silence() {
        ReceiptStore.get(this).silence()
        ReceiptAlarm.sync(this)
    }

    /** True once per tap on the payment notification. */
    private fun takeOpenRequest(): Boolean {
        val open = intent?.getBooleanExtra(ReceiptAlarm.EXTRA_OPEN, false) == true
        if (open) intent.removeExtra(ReceiptAlarm.EXTRA_OPEN)
        return open
    }

    private fun hasAccess() =
        NotificationManagerCompat.getEnabledListenerPackages(this).contains(packageName)

    private fun onCall(call: MethodCall, result: MethodChannel.Result) {
        val store = ReceiptStore.get(this)
        when (call.method) {
            "getState" -> {
                val access = hasAccess()
                if (access && !store.isReader) store.isReader = true
                if (access && !ReceiptListenerService.connected && Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                    NotificationListenerService.requestRebind(ComponentName(this, ReceiptListenerService::class.java))
                }
                val power = getSystemService(Context.POWER_SERVICE) as PowerManager
                result.success(
                    mapOf(
                        "access" to access,
                        "isReader" to store.isReader,
                        "wakeable" to ReceiptSync.isWakeable(this),
                        "running" to (access && ReceiptListenerService.connected),
                        "notifications" to NotificationManagerCompat.from(this).areNotificationsEnabled(),
                        "batteryUnrestricted" to power.isIgnoringBatteryOptimizations(packageName),
                        "includePersonal" to store.includePersonal,
                        "capture" to DebugCapture.isOn(),
                        "linked" to ReceiptSync.isLinked(this),
                        "ringing" to store.shouldRing(),
                        "pending" to store.pendingJson(),
                        "history" to store.historyJson(),
                        "raw" to DebugCapture.json(),
                    )
                )
            }
            "takeOpenRequest" -> result.success(takeOpenRequest())
            "clear" -> {
                store.clear(call.argument<String>("id"))
                ReceiptAlarm.sync(this)
                ReceiptSync.now(this)
                result.success(null)
            }
            "sync" -> { ReceiptSync.now(this, ask = true); result.success(null) }
            "link" -> {
                ReceiptSync.link(this, call.argument<String>("key")!!, call.argument<String>("baseUrl")!!)
                result.success(null)
            }
            "silence" -> { silence(); result.success(null) }
            "testAlert" -> {
                val now = System.currentTimeMillis()
                store.add("test-$now", "Test alert", ReceiptClassifier.PHOTO, now)
                ReceiptAlarm.sync(this)
                ReceiptSync.now(this)
                result.success(null)
            }
            "setCapture" -> { DebugCapture.set(call.argument<Boolean>("on") == true); result.success(null) }
            "clearRaw" -> { DebugCapture.clear(); result.success(null) }
            "setIncludePersonal" -> { store.includePersonal = call.argument<Boolean>("on") == true; result.success(null) }
            "openAccessSettings" -> open(result, Intent("android.settings.ACTION_NOTIFICATION_LISTENER_SETTINGS"))
            "openAppInfo" -> open(result, appInfo())
            "openBatterySettings" -> open(result, Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
            "allowNotifications" -> {
                if (Build.VERSION.SDK_INT >= 33 && !askedNotifications) {
                    askedNotifications = true
                    requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 71)
                    result.success(null)
                } else {
                    open(result, appInfo())
                }
            }
            else -> result.notImplemented()
        }
    }

    private var askedNotifications = false

    private fun appInfo() =
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null))

    private fun open(result: MethodChannel.Result, target: Intent) {
        try {
            startActivity(target)
        } catch (e: Exception) {
            startActivity(Intent(Settings.ACTION_SETTINGS))
        }
        result.success(null)
    }
}
