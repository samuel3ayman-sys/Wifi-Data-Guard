package com.samuel.wifidataguard

import android.app.usage.NetworkStatsManager
import android.content.Context
import android.net.ConnectivityManager
import android.os.PowerManager
import kotlin.math.max

/**
 * Asks Android to call us the moment Wi-Fi usage crosses the next limit, so alerts are not
 * late even when the phone is asleep. (The regular checks stay as a safety net.)
 */
object UsageWatcher {
    private var callback: NetworkStatsManager.UsageCallback? = null
    private var armedTarget = -1
    private var armedUsed = 0L
    private var armedThreshold = 0L

    @Suppress("DEPRECATION")
    @Synchronized
    fun update(ctx: Context) {
        val app = ctx.applicationContext
        val s = Store.settings.value
        val usedBytes = Store.usage.value.bytes
        val usedMB = usedBytes / 1048576.0

        val target: Int? = when {
            s.warnEnabled && usedMB < s.warnMB && !Store.warnAlerted -> s.warnMB
            s.maxEnabled && usedMB < s.maxMB -> s.maxMB
            else -> null
        }
        if (!s.monitoring || target == null || !UsageEngine.hasUsageAccess(app)) {
            unregister(app)
            return
        }
        val remaining = target * 1048576L - usedBytes
        val threshold = (remaining - 1_000_000L).coerceAtLeast(2_100_000L) // the system minimum is 2 MB
        val drift = usedBytes - armedUsed
        if (callback != null && armedTarget == target && drift < max(5_000_000L, armedThreshold / 10)) return

        unregister(app)
        val cb = object : NetworkStatsManager.UsageCallback() {
            override fun onThresholdReached(networkType: Int, subscriberId: String?) {
                Thread {
                    var wl: PowerManager.WakeLock? = null
                    try {
                        val pm = app.getSystemService(PowerManager::class.java)
                        wl = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "wifiguard:threshold")
                        wl.acquire(30_000L)
                        UsageEngine.tick(app)
                    } catch (_: Exception) {
                    } finally {
                        try { if (wl != null && wl.isHeld) wl.release() } catch (_: Exception) {}
                    }
                }.start()
            }
        }
        try {
            val nsm = app.getSystemService(Context.NETWORK_STATS_SERVICE) as NetworkStatsManager
            nsm.registerUsageCallback(ConnectivityManager.TYPE_WIFI, null, threshold, cb)
            callback = cb
            armedTarget = target
            armedUsed = usedBytes
            armedThreshold = threshold
        } catch (e: Exception) {
            callback = null
        }
    }

    @Suppress("DEPRECATION")
    @Synchronized
    fun unregister(ctx: Context) {
        val cb = callback ?: return
        callback = null
        armedTarget = -1
        try {
            val nsm = ctx.applicationContext.getSystemService(Context.NETWORK_STATS_SERVICE) as NetworkStatsManager
            nsm.unregisterUsageCallback(cb)
        } catch (_: Exception) {
        }
    }
}
