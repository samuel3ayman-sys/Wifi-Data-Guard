package com.samuel.wifidataguard

import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.VpnService
import android.os.ParcelFileDescriptor
import kotlinx.coroutines.flow.MutableStateFlow
import java.io.FileInputStream

object BlockState {
    val active = MutableStateFlow(false)
}

/**
 * "Black hole" VPN: all traffic is routed into this service and thrown away,
 * so no app has internet while it is active. It releases itself when Wi-Fi disconnects,
 * when a new day starts, or when you press Unblock.
 */
class BlockVpnService : VpnService() {
    private var pfd: ParcelFileDescriptor? = null
    private var reader: Thread? = null
    private var callback: ConnectivityManager.NetworkCallback? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopBlocking()
            return START_NOT_STICKY
        }
        startBlocking()
        return START_NOT_STICKY
    }

    private fun startBlocking() {
        if (pfd != null) return
        try {
            val b = Builder()
                .setSession("Wi-Fi Data Guard (internet blocked)")
                .setBlocking(true)
                .addAddress("10.255.255.2", 32)
                .addRoute("0.0.0.0", 0)
            try {
                b.addAddress("fd00:6b6c:7d11::2", 128)
                b.addRoute("::", 0)
            } catch (_: Exception) {
            }
            val p = b.establish()
            if (p == null) {
                stopSelf()
                return
            }
            pfd = p
            BlockState.active.value = true
            val input = FileInputStream(p.fileDescriptor)
            reader = Thread {
                val buf = ByteArray(32767)
                try {
                    while (input.read(buf) >= 0) {
                        // drop every packet
                    }
                } catch (_: Exception) {
                }
            }.also {
                it.isDaemon = true
                it.start()
            }
            watchWifi()
            refreshNotification()
        } catch (e: Exception) {
            stopBlocking()
        }
    }

    private fun watchWifi() {
        try {
            val cm = getSystemService(ConnectivityManager::class.java)
            val cb = object : ConnectivityManager.NetworkCallback() {
                override fun onLost(network: Network) {
                    stopBlocking()
                }
            }
            cm.registerNetworkCallback(
                NetworkRequest.Builder().addTransportType(NetworkCapabilities.TRANSPORT_WIFI).build(), cb
            )
            callback = cb
        } catch (_: Exception) {
        }
    }

    private fun stopBlocking() {
        try {
            callback?.let { getSystemService(ConnectivityManager::class.java).unregisterNetworkCallback(it) }
        } catch (_: Exception) {
        }
        callback = null
        try {
            pfd?.close()
        } catch (_: Exception) {
        }
        pfd = null
        reader?.interrupt()
        reader = null
        BlockState.active.value = false
        refreshNotification()
        stopSelf()
    }

    private fun refreshNotification() {
        try {
            Store.init(this)
            if (Store.settings.value.monitoring) {
                getSystemService(NotificationManager::class.java)
                    .notify(Alerts.ID_ONGOING, Alerts.ongoing(this))
            }
        } catch (_: Exception) {
        }
    }

    override fun onRevoke() {
        stopBlocking()
        super.onRevoke()
    }

    override fun onDestroy() {
        if (pfd != null) stopBlocking()
        super.onDestroy()
    }

    companion object {
        const val ACTION_STOP = "com.samuel.wifidataguard.STOP_BLOCK"

        /** null = permission already granted, otherwise an intent that asks the user once */
        fun consentIntent(ctx: Context): Intent? = VpnService.prepare(ctx)

        fun start(ctx: Context): Boolean {
            if (VpnService.prepare(ctx) != null) return false
            return try {
                ctx.startService(Intent(ctx, BlockVpnService::class.java))
                true
            } catch (e: Exception) {
                false
            }
        }

        fun stop(ctx: Context) {
            if (!BlockState.active.value) return
            try {
                ctx.startService(Intent(ctx, BlockVpnService::class.java).setAction(ACTION_STOP))
            } catch (_: Exception) {
            }
        }
    }
}
