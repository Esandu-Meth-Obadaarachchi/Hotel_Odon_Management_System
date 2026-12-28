package com.example.odon_booking

import android.Manifest
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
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
        if (takeOpenRequest()) channel?.invokeMethod("openReceipts", null)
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
                if (access && !ReceiptListenerService.connected && Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                    NotificationListenerService.requestRebind(ComponentName(this, ReceiptListenerService::class.java))
                }
                val power = getSystemService(Context.POWER_SERVICE) as PowerManager
                result.success(
                    mapOf(
                        "access" to access,
                        "running" to (access && ReceiptListenerService.connected),
                        "notifications" to NotificationManagerCompat.from(this).areNotificationsEnabled(),
                        "batteryUnrestricted" to power.isIgnoringBatteryOptimizations(packageName),
                        "includePersonal" to store.includePersonal,
                        "capture" to DebugCapture.isOn(),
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
                result.success(null)
            }
            "testAlert" -> {
                val now = System.currentTimeMillis()
                store.add("test-$now", "Test alert", ReceiptClassifier.PHOTO, now)
                ReceiptAlarm.sync(this)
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
