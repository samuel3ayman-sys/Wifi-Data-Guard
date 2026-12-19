package com.samuel.wifidataguard

import android.Manifest
import android.app.AppOpsManager
import android.app.usage.NetworkStatsManager
import android.content.Context
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.TrafficStats
import android.os.Build
import android.os.Process
import android.os.SystemClock
import java.time.LocalDate
import java.time.ZoneId

/**
 * Counts today's Wi-Fi data and decides when to alert.
 *
 * 1) Preferred: Android's own data-usage statistics (NetworkStatsManager), the same numbers as
 *    Settings > Data usage. Needs "Usage access". It has no running total, so nothing can drift
 *    or jump after midnight, a reboot or a clock change, and it behaves the same on every brand.
 * 2) Fallback (no Usage access): traffic counters, read as small differences between readings,
 *    with protection against counter resets and impossible jumps.
 *
 * Limits are read from [Store] on every tick, so changes apply immediately.
 */
object UsageEngine {
    /** nothing on a phone can move data faster than this, so a bigger jump is a counter glitch */
    private const val MAX_BYTES_PER_SECOND = 300L * 1024L * 1024L

    // ------------------------------------------------------------------ usage access

    @Suppress("DEPRECATION")
    private fun usageOpMode(ctx: Context): Int {
        val ops = ctx.getSystemService(Context.APP_OPS_SERVICE) as AppOpsManager
        val op = "android:get_usage_stats"
        return if (Build.VERSION.SDK_INT >= 29) {
            ops.unsafeCheckOpNoThrow(op, Process.myUid(), ctx.packageName)
        } else {
            ops.checkOpNoThrow(op, Process.myUid(), ctx.packageName)
        }
    }

    fun hasUsageAccess(ctx: Context): Boolean {
        val mode = usageOpMode(ctx)
        return mode == AppOpsManager.MODE_ALLOWED ||
            (mode == AppOpsManager.MODE_DEFAULT &&
                ctx.checkSelfPermission(Manifest.permission.PACKAGE_USAGE_STATS) == PackageManager.PERMISSION_GRANTED)
    }

    fun dayStartMillis(d: LocalDate): Long =
        d.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()

    /** Wi-Fi bytes (download + upload) between two times, or -1 if the system refuses. */
    @Suppress("DEPRECATION")
    fun wifiBytesBetween(ctx: Context, start: Long, end: Long): Long {
        return try {
            val nsm = ctx.getSystemService(Context.NETWORK_STATS_SERVICE) as NetworkStatsManager
            val b = nsm.querySummaryForDevice(ConnectivityManager.TYPE_WIFI, null, start, end)
            b.rxBytes + b.txBytes
        } catch (e: Exception) {
            -1L
        }
    }

    // ------------------------------------------------------------------ fallback counters

    private fun trafficTick(u: UsageState): UsageState {
        val rx = TrafficStats.getTotalRxBytes()
        val tx = TrafficStats.getTotalTxBytes()
        if (rx < 0 || tx < 0) return u
        val mrx = TrafficStats.getMobileRxBytes()
        val mtx = TrafficStats.getMobileTxBytes()

        val totalNow = rx + tx
        val mobileNow = (if (mrx < 0) 0L else mrx) + (if (mtx < 0) 0L else mtx)
        val elapsedNow = SystemClock.elapsedRealtime()

        val lastTotal = Store.lastTotal
        val lastMobile = Store.lastMobile
        val lastElapsed = Store.lastTickElapsed
        Store.lastTotal = totalNow
        Store.lastMobile = mobileNow
        Store.lastTickElapsed = elapsedNow

        // first reading, or the phone rebooted (elapsedRealtime restarted): just set the baseline
        if (lastTotal < 0 || lastMobile < 0 || lastElapsed <= 0 || elapsedNow < lastElapsed) return u

        val dTotal = totalNow - lastTotal
        if (dTotal <= 0) return u // counters reset or did not move
        val dMobile = mobileNow - lastMobile
        // mobile counters that reset or reappear must never inflate the Wi-Fi number
        val wifi = if (dMobile > 0) dTotal - dMobile else dTotal
        if (wifi <= 0) return u

        val seconds = ((elapsedNow - lastElapsed) / 1000L).coerceAtLeast(1L)
        if (wifi > seconds * MAX_BYTES_PER_SECOND) return u // impossible speed = glitch, ignore
        return u.copy(bytes = u.bytes + wifi)
    }

    private fun isWifiConnected(ctx: Context): Boolean {
        val cm = ctx.getSystemService(ConnectivityManager::class.java) ?: return false
        val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return false
        return caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
    }

    // ------------------------------------------------------------------ main tick

    @Synchronized
    fun tick(context: Context) {
        val ctx = context.applicationContext
        Store.init(ctx)
        val s = Store.settings.value
        val nowMs = System.currentTimeMillis()
        val todayDate = LocalDate.now()
        val today = todayDate.toString()
        var u = Store.usage.value

        // ---- new day ----
        if (u.day != today) {
            val hist = if (u.day.isNotEmpty()) (u.history + (u.day to u.bytes)).takeLast(6) else u.history
            u = UsageState(today, 0L, hist)
            Store.warnAlerted = false
            Store.lastMaxAlertAt = 0L
            Store.wifiBackAt = 0L
            BlockVpnService.stop(ctx) // a new day starts with the internet unblocked
        }

        // ---- today's Wi-Fi data ----
        var exact = false
        if (hasUsageAccess(ctx)) {
            val raw = wifiBytesBetween(ctx, dayStartMillis(todayDate), nowMs + 60_000L)
            if (raw >= 0) {
                exact = true
                u = u.copy(bytes = raw)
                Store.lastTotal = -1L
                Store.lastMobile = -1L
                if (Store.historyKey != "stats:$today") {
                    val hist = (6 downTo 1).mapNotNull { i ->
                        val d = todayDate.minusDays(i.toLong())
                        val b = wifiBytesBetween(ctx, dayStartMillis(d), dayStartMillis(d.plusDays(1)))
                        if (b >= 0) d.toString() to b else null
                    }
                    u = u.copy(history = hist)
                    Store.historyKey = "stats:$today"
                }
            }
        }
        if (!exact) {
            u = trafficTick(u)
            if (Store.historyKey.startsWith("stats:")) Store.historyKey = ""
        }
        Store.setUsage(u)

        if (!s.monitoring) return

        // ---- alerts ----
        val usedMB = u.bytes / 1048576.0
        // small dips in the figure must not restart an alert cycle, so use a margin
        val margin = 10.0
        if (usedMB < s.warnMB - margin) Store.warnAlerted = false
        if (usedMB < s.maxMB - margin) {
            Store.lastMaxAlertAt = 0L
            Store.wifiBackAt = 0L
            // limit was raised: release the VPN block
            BlockVpnService.stop(ctx)
        }

        if (usedMB >= s.maxMB && s.maxEnabled) {
            var fire = Store.lastMaxAlertAt == 0L
            if (!fire) {
                // "stop again after N minutes" counts from the moment Wi-Fi came back on
                if (isWifiConnected(ctx) && !BlockState.active.value) {
                    if (Store.wifiBackAt == 0L) Store.wifiBackAt = nowMs
                    if (s.repeatMinutes > 0 && nowMs - Store.wifiBackAt >= s.repeatMinutes * 60_000L) fire = true
                } else {
                    Store.wifiBackAt = 0L
                }
            }
            if (fire) {
                Store.lastMaxAlertAt = nowMs
                Store.wifiBackAt = 0L
                Alerts.fire(ctx, Alerts.LEVEL_MAX, u.bytes, s)
            }
        } else if (usedMB >= s.warnMB && usedMB < s.maxMB && s.warnEnabled && !Store.warnAlerted) {
            Store.warnAlerted = true
            Alerts.fire(ctx, Alerts.LEVEL_WARN, u.bytes, s)
        }

        // ask Android to wake us up when the next limit is crossed
        UsageWatcher.update(ctx)
    }
}
