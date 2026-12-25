package com.samuel.wifidataguard

import android.app.Application
import android.app.NotificationManager
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.abs

class WifiGuardApp : Application() {
    override fun onCreate() {
        super.onCreate()
        Store.init(this)
        Lang.init()
        Alerts.createChannels(this)
        Thread {
            try {
                com.google.android.gms.ads.MobileAds.initialize(this) {}
            } catch (_: Exception) {
            }
        }.start()
    }
}

/**
 * Background monitor. It wakes up rarely to stay light on battery and network:
 *  - screen on: every 30 s
 *  - screen off: every 10 min
 *  - close to a limit (within 5 % or 25 MB) or over it: every 15 s
 * and it checks right away when the screen turns on.
 */
class MonitorService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var job: Job? = null
    private val wake = Channel<Unit>(Channel.CONFLATED)
    private var lastNotifiedBytes = -1L
    private var lastNotifiedBlocked = false

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            forceNotification = true
            wake.trySend(Unit)
        }
    }
    @Volatile private var forceNotification = true

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        Store.init(this)
        Alerts.createChannels(this)
        try {
            val f = IntentFilter(Intent.ACTION_SCREEN_ON)
            f.addAction(Intent.ACTION_USER_PRESENT)
            ContextCompat.registerReceiver(this, screenReceiver, f, ContextCompat.RECEIVER_NOT_EXPORTED)
        } catch (_: Exception) {
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val n = Alerts.ongoing(this)
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(Alerts.ID_ONGOING, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(Alerts.ID_ONGOING, n)
        }
        if (job?.isActive != true) {
            job = scope.launch {
                // re-check immediately whenever the user changes any setting
                launch { Store.settings.drop(1).collect { runTick(force = true) } }
                while (isActive) {
                    runTick(force = false)
                    // sleep until the next check, or until the screen turns on
                    withTimeoutOrNull(Ticker.nextDelayMs(applicationContext)) { wake.receive() }
                }
            }
        }
        return START_STICKY
    }

    private fun runTick(force: Boolean) {
        try {
            if (!Store.settings.value.monitoring) {
                stopSelf()
                return
            }
            UsageEngine.tick(this)
            Ticker.scheduleNext(this) // system alarm: still fires while the phone sleeps
            // redraw the notification only when it really changed (about every 5 MB)
            val bytes = Store.usage.value.bytes
            val blocked = BlockState.active.value
            val changed = lastNotifiedBytes < 0 ||
                abs(bytes - lastNotifiedBytes) >= 5L * 1048576L ||
                blocked != lastNotifiedBlocked
            if (changed || force || forceNotification) {
                lastNotifiedBytes = bytes
                lastNotifiedBlocked = blocked
                forceNotification = false
                getSystemService(NotificationManager::class.java)
                    .notify(Alerts.ID_ONGOING, Alerts.ongoing(this))
            }
        } catch (_: Exception) {
        }
    }

    override fun onDestroy() {
        try {
            unregisterReceiver(screenReceiver)
        } catch (_: Exception) {
        }
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        fun start(ctx: Context) {
            try {
                ContextCompat.startForegroundService(ctx, Intent(ctx, MonitorService::class.java))
            } catch (_: Exception) {
            }
        }

        fun stop(ctx: Context) {
            ctx.stopService(Intent(ctx, MonitorService::class.java))
        }
    }
}

class BootReceiver : android.content.BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        Store.init(context)
        val s = Store.settings.value
        if (s.monitoring && s.startOnBoot) MonitorService.start(context)
    }
}

/** Turns monitoring on/off everywhere (service, VPN block, setting). */
fun setMonitoring(ctx: Context, on: Boolean) {
    Store.updateSettings { it.copy(monitoring = on) }
    if (on) {
        MonitorService.start(ctx)
    } else {
        MonitorService.stop(ctx)
        BlockVpnService.stop(ctx)
        Ticker.cancel(ctx)
        UsageWatcher.unregister(ctx)
    }
}
