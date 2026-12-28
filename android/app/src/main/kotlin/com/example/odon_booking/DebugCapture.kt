package com.example.odon_booking

import org.json.JSONArray
import org.json.JSONObject

/**
 * Raw WhatsApp notifications for the debug screen. This can include ordinary
 * chat text, so it is held in memory only, is off by default and switches
 * itself off after 30 minutes.
 */
object DebugCapture {
    private const val LIMIT_MS = 30 * 60 * 1000L
    private val entries = ArrayDeque<JSONObject>()
    private var until = 0L

    @Synchronized fun isOn() = System.currentTimeMillis() < until

    @Synchronized fun set(on: Boolean) {
        until = if (on) System.currentTimeMillis() + LIMIT_MS else 0L
    }

    @Synchronized fun add(entry: JSONObject) {
        if (!isOn()) return
        entries.addFirst(entry)
        while (entries.size > 50) entries.removeLast()
    }

    @Synchronized fun clear() = entries.clear()
    @Synchronized fun json() = JSONArray(entries.toList()).toString()
}
