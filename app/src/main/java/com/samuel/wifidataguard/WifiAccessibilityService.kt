package com.samuel.wifidataguard

import android.accessibilityservice.AccessibilityService
import android.content.ComponentName
import android.content.Context
import android.net.wifi.WifiManager
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo

/**
 * Switches Wi-Fi off by tapping the Wi-Fi switch in the system Wi-Fi panel.
 * It only acts for a few seconds after the app asks for it (when a limit is reached).
 */
class WifiAccessibilityService : AccessibilityService() {
    private val handler = Handler(Looper.getMainLooper())
    private var lastClickAt = 0L

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
    }

    override fun onUnbind(intent: android.content.Intent?): Boolean {
        if (instance === this) instance = null
        return super.onUnbind(intent)
    }

    override fun onInterrupt() {}

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (!wantOff) return
        if (SystemClock.elapsedRealtime() > deadline) {
            wantOff = false
            return
        }
        val wm = applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
        val st = wm.wifiState
        if (st == WifiManager.WIFI_STATE_DISABLED || st == WifiManager.WIFI_STATE_DISABLING) {
            finish()
            return
        }
        val now = SystemClock.elapsedRealtime()
        if (now - lastClickAt < 700) return
        val root = rootInActiveWindow ?: return
        val target = findWifiSwitch(root) ?: return
        lastClickAt = now
        clickNode(target)
    }

    private fun finish() {
        wantOff = false
        // close the Wi-Fi panel again
        handler.postDelayed({ performGlobalAction(GLOBAL_ACTION_BACK) }, 700)
    }

    private fun findWifiSwitch(root: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        val checked = mutableListOf<AccessibilityNodeInfo>()
        collectChecked(root, checked)
        if (checked.isEmpty()) return null
        for (n in checked) {
            if (labelLooksLikeWifi(n)) return n
        }
        return if (checked.size == 1) checked[0] else null
    }

    private fun collectChecked(n: AccessibilityNodeInfo?, out: MutableList<AccessibilityNodeInfo>) {
        if (n == null) return
        if (n.isCheckable && n.isChecked) out.add(n)
        for (i in 0 until n.childCount) collectChecked(n.getChild(i), out)
    }

    private fun countCheckable(n: AccessibilityNodeInfo?): Int {
        if (n == null) return 0
        var c = if (n.isCheckable) 1 else 0
        for (i in 0 until n.childCount) c += countCheckable(n.getChild(i))
        return c
    }

    private fun collectText(n: AccessibilityNodeInfo?, sb: StringBuilder) {
        if (n == null) return
        n.text?.let { sb.append(it).append(' ') }
        n.contentDescription?.let { sb.append(it).append(' ') }
        for (i in 0 until n.childCount) collectText(n.getChild(i), sb)
    }

    /** looks at the text next to the switch (only inside parents that hold just this one switch) */
    private fun labelLooksLikeWifi(sw: AccessibilityNodeInfo): Boolean {
        val own = StringBuilder()
        sw.text?.let { own.append(it) }
        sw.contentDescription?.let { own.append(' ').append(it) }
        if (WIFI_REGEX.containsMatchIn(own)) return true
        var p = sw.parent
        var depth = 0
        while (p != null && depth < 4) {
            if (countCheckable(p) > 1) return false
            val sb = StringBuilder()
            collectText(p, sb)
            if (WIFI_REGEX.containsMatchIn(sb)) return true
            p = p.parent
            depth++
        }
        return false
    }

    private fun clickNode(n: AccessibilityNodeInfo): Boolean {
        var cur: AccessibilityNodeInfo? = n
        var depth = 0
        while (cur != null && depth < 5) {
            if (cur.isClickable) return cur.performAction(AccessibilityNodeInfo.ACTION_CLICK)
            cur = cur.parent
            depth++
        }
        return false
    }

    companion object {
        @Volatile var instance: WifiAccessibilityService? = null
        @Volatile private var wantOff = false
        @Volatile private var deadline = 0L
        private val WIFI_REGEX = Regex("wi-?fi|wlan|\u0648\u0627\u064a \u0641\u0627\u064a|\u0648\u0627\u064a\u0641\u0627\u064a|\u0648\u0627\u0649 \u0641\u0627\u0649", RegexOption.IGNORE_CASE)

        fun requestDisable(timeoutMs: Long = 15_000L) {
            deadline = SystemClock.elapsedRealtime() + timeoutMs
            wantOff = true
        }

        fun cancelRequest() {
            wantOff = false
        }

        fun isEnabled(ctx: Context): Boolean {
            if (instance != null) return true
            val enabled = Settings.Secure.getString(ctx.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
                ?: return false
            val me = ComponentName(ctx, WifiAccessibilityService::class.java)
            return enabled.split(':').any { ComponentName.unflattenFromString(it) == me }
        }
    }
}
