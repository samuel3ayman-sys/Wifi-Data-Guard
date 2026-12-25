package com.samuel.wifidataguard

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.PowerManager
import android.os.SystemClock
import kotlin.math.abs
import kotlin.math.max

/**
 * Wake-up timer that works even when the phone sleeps. (Timers inside the app stop while the
 * CPU is asleep, which is why checks used to be late with the screen off.)
 */
object Ticker {
    const val ACTION = "com.samuel.wifidataguard.TICK"

    /** how long to wait before the next check */
    fun nextDelayMs(ctx: Context): Long {
        val s = Store.settings.value
        val usedMB = Store.usage.value.bytes / 1048576.0
        val near = usedMB >= s.maxMB ||
            listOf(s.warnMB, s.maxMB).any { abs(it - usedMB) <= max(25.0, it * 0.05) }
        val pm = ctx.getSystemService(PowerManager::class.java)
        val screenOn = pm != null && pm.isInteractive
        return when {
            near && screenOn -> 15_000L
            near -> 60_000L
            screenOn -> 30_000L
            else -> 300_000L
        }
    }

    fun scheduleNext(ctx: Context) {
        val app = ctx.applicationContext
        try {
            val am = app.getSystemService(AlarmManager::class.java)
            val pi = pending(app)
            val at = SystemClock.elapsedRealtime() + nextDelayMs(app)
            try {
                if (Build.VERSION.SDK_INT < 31 || am.canScheduleExactAlarms()) {
                    am.setExactAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, at, pi)
                } else {
                    am.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, at, pi)
                }
            } catch (e: SecurityException) {
                am.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, at, pi)
            }
        } catch (_: Exception) {
        }
    }

    fun cancel(ctx: Context) {
        try {
            val app = ctx.applicationContext
            app.getSystemService(AlarmManager::class.java).cancel(pending(app))
        } catch (_: Exception) {
        }
    }

    private fun pending(app: Context): PendingIntent =
        PendingIntent.getBroadcast(
            app, 77,
            Intent(app, TickReceiver::class.java).setAction(ACTION),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
}

class TickReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val app = context.applicationContext
        Store.init(app)
        if (!Store.settings.value.monitoring) return
        val pending = goAsync()
        Thread {
            try {
                UsageEngine.tick(app)
                MonitorService.start(app) // makes sure the service is alive again
            } catch (_: Exception) {
            } finally {
                Ticker.scheduleNext(app)
                pending.finish()
            }
        }.start()
    }
}
