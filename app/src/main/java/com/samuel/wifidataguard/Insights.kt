package com.samuel.wifidataguard

import android.app.usage.NetworkStats
import android.app.usage.NetworkStatsManager
import android.content.Context
import android.net.ConnectivityManager
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.graphics.drawable.toBitmap
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId

/** one bar of the usage chart */
data class Bar(val label: String, val bytes: Long, val detail: String)

/** one row of the "top apps" list */
data class AppUsage(val label: String, val pkg: String?, val bytes: Long, val icon: ImageBitmap?)

object Insights {
    private fun zone(): ZoneId = ZoneId.systemDefault()

    private fun ms(d: LocalDate): Long = UsageEngine.dayStartMillis(d)

    // Periods that ended more than 3 hours ago never change, so they are only asked once.
    private val bytesCache = java.util.concurrent.ConcurrentHashMap<String, Long>()
    private val appsCache = object : LinkedHashMap<String, List<AppUsage>>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, List<AppUsage>>?): Boolean = size > 12
    }

    private fun settled(end: Long): Boolean = end <= System.currentTimeMillis() - 3L * 3_600_000L

    private fun bytes(ctx: Context, start: Long, end: Long): Long {
        val key = "$start-$end"
        val canCache = settled(end)
        if (canCache) bytesCache[key]?.let { return it }
        val v = UsageEngine.wifiBytesBetween(ctx, start, end)
        if (v >= 0 && canCache) bytesCache[key] = v
        return v.coerceAtLeast(0L)
    }

    /** 24 bars, one per hour of [date] */
    fun dayBars(ctx: Context, date: LocalDate): List<Bar> {
        val now = System.currentTimeMillis()
        val first = date.atStartOfDay(zone())
        return (0 until 24).map { h ->
            val start = first.plusHours(h.toLong()).toInstant().toEpochMilli()
            val end = first.plusHours(h + 1L).toInstant().toEpochMilli()
            val b = if (start > now) 0L else bytes(ctx, start, end)
            Bar(h.toString(), b, "$h:00")
        }
    }

    /** one bar per day between [from] and [to] (inclusive) */
    fun dayRangeBars(ctx: Context, from: LocalDate, to: LocalDate): List<Bar> {
        val out = ArrayList<Bar>()
        var d = from
        val today = LocalDate.now()
        val fmt = java.time.format.DateTimeFormatter.ofPattern("d MMM", Lang.locale())
        while (!d.isAfter(to) && out.size < 93) {
            val b = if (d.isAfter(today)) 0L else bytes(ctx, ms(d), ms(d.plusDays(1)))
            out.add(Bar(d.dayOfMonth.toString(), b, d.format(fmt)))
            d = d.plusDays(1)
        }
        return out
    }

    fun monthBars(ctx: Context, month: YearMonth): List<Bar> =
        dayRangeBars(ctx, month.atDay(1), month.atEndOfMonth())

    private fun describe(ctx: Context, uid: Int): Triple<String, String?, ImageBitmap?> {
        when (uid) {
            NetworkStats.Bucket.UID_REMOVED -> return Triple(tr("Removed apps", "تطبيقات محذوفة"), null, null)
            NetworkStats.Bucket.UID_TETHERING -> return Triple(tr("Hotspot sharing", "مشاركة الإنترنت"), null, null)
        }
        if (uid in 0..9999) return Triple(tr("Android system", "نظام أندرويد"), null, null)
        val pm = ctx.packageManager
        val pkg = try {
            pm.getPackagesForUid(uid)?.firstOrNull()
        } catch (_: Exception) {
            null
        } ?: return Triple(tr("Other app", "تطبيق آخر"), null, null)
        return try {
            val info = pm.getApplicationInfo(pkg, 0)
            val label = pm.getApplicationLabel(info).toString()
            val icon = try {
                pm.getApplicationIcon(pkg).toBitmap(96, 96).asImageBitmap()
            } catch (_: Exception) {
                null
            }
            Triple(label, pkg, icon)
        } catch (_: Exception) {
            Triple(pkg, pkg, null)
        }
    }

    /** the apps that used the most Wi-Fi data between [start] and [end] */
    /** same as [queryTopApps], but remembers the result for periods that are already finished */
    fun topApps(ctx: Context, start: Long, end: Long, n: Int = 5): List<AppUsage> {
        val key = "$start-$end-$n-${Lang.isArabic()}"
        val canCache = settled(end)
        if (canCache) synchronized(appsCache) { appsCache[key]?.let { return it } }
        val result = queryTopApps(ctx, start, end, n)
        if (canCache && result.isNotEmpty()) synchronized(appsCache) { appsCache[key] = result }
        return result
    }

    @Suppress("DEPRECATION")
    private fun queryTopApps(ctx: Context, start: Long, end: Long, n: Int): List<AppUsage> {
        val perUid = HashMap<Int, Long>()
        try {
            val nsm = ctx.getSystemService(Context.NETWORK_STATS_SERVICE) as NetworkStatsManager
            val stats = nsm.querySummary(ConnectivityManager.TYPE_WIFI, null, start, end)
            val bucket = NetworkStats.Bucket()
            while (stats.hasNextBucket()) {
                stats.getNextBucket(bucket)
                perUid[bucket.uid] = (perUid[bucket.uid] ?: 0L) + bucket.rxBytes + bucket.txBytes
            }
            stats.close()
        } catch (_: Exception) {
            return emptyList()
        }
        // several uids can share one name (for example the system), so merge by name
        val merged = LinkedHashMap<String, AppUsage>()
        for ((uid, b) in perUid) {
            if (b <= 0L) continue
            val (label, pkg, icon) = describe(ctx, uid)
            val key = pkg ?: label
            val old = merged[key]
            merged[key] = if (old == null) AppUsage(label, pkg, b, icon) else old.copy(bytes = old.bytes + b)
        }
        return merged.values.sortedByDescending { it.bytes }.take(n)
    }
}
