package com.samuel.wifidataguard

import android.content.Context
import android.net.wifi.WifiManager
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.widget.Toast
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Stops the Wi-Fi when the maximum limit is reached, using the method chosen in the Action tab
 * and (optionally) falling back to the other methods if it does not work.
 */
object Enforcer {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    @Volatile private var job: Job? = null
    @Volatile private var cancelled = false

    fun methodName(m: Int): String = when (m) {
        METHOD_DIRECT -> tr("Wi-Fi control", "التحكم في الواي فاي")
        METHOD_ACCESS -> tr("Accessibility", "إمكانية الوصول")
        METHOD_VPN -> tr("VPN block", "حظر VPN")
        METHOD_OPEN -> tr("Open Wi-Fi settings", "فتح إعدادات الواي فاي")
        else -> tr("Alert only", "تنبيه فقط")
    }

    fun order(s: AppSettings): List<Int> {
        if (s.stopMethod == METHOD_NONE) return emptyList()
        val all = listOf(METHOD_DIRECT, METHOD_ACCESS, METHOD_VPN, METHOD_OPEN)
        return if (s.fallback) listOf(s.stopMethod) + all.filter { it != s.stopMethod } else listOf(s.stopMethod)
    }

    fun cancel() {
        cancelled = true
        WifiAccessibilityService.cancelRequest()
    }

    fun schedule(ctx: Context, s: AppSettings) {
        if (s.stopMethod == METHOD_NONE) return
        if (job?.isActive == true) return
        val app = ctx.applicationContext
        cancelled = false
        job = scope.launch {
            try {
                val wm = app.getSystemService(Context.WIFI_SERVICE) as WifiManager
                if (!wm.isWifiEnabled) {
                    OverlayAlert.setStatus(tr("Wi-Fi is already off.", "الواي فاي مطفأ بالفعل."))
                    return@launch
                }
                var left = s.graceSeconds
                while (left > 0 && !cancelled) {
                    OverlayAlert.setStatus(tr("Stopping Wi-Fi in $left s...", "سيتم إيقاف الواي فاي خلال $left ث..."), pending = true)
                    delay(1000)
                    left--
                }
                if (cancelled) {
                    OverlayAlert.setStatus(tr("Cancelled. Wi-Fi stays on.", "تم الإلغاء. الواي فاي يبقى يعمل."))
                    return@launch
                }
                OverlayAlert.setStatus(tr("Stopping Wi-Fi...", "جارٍ إيقاف الواي فاي..."))
                val result = runMethods(app, s, wm)
                OverlayAlert.setStatus(result, showUnblock = BlockState.active.value)
            } catch (_: Exception) {
            }
        }
    }

    private suspend fun runMethods(app: Context, s: AppSettings, wm: WifiManager): String {
        for (m in order(s)) {
            when (m) {
                METHOD_DIRECT -> if (tryDirect(wm)) return tr("Wi-Fi turned off.", "تم إطفاء الواي فاي.")
                METHOD_ACCESS -> if (tryAccessibility(app, wm)) return tr("Wi-Fi turned off.", "تم إطفاء الواي فاي.")
                METHOD_VPN -> if (tryVpn(app)) return tr("Internet blocked with VPN.", "تم حظر الإنترنت عبر VPN.")
                METHOD_OPEN -> {
                    openWifiSettings(app)
                    return tr("Could not switch Wi-Fi off by itself. Turn it off in the Wi-Fi panel.", "تعذّر إطفاء الواي فاي تلقائياً. أطفئه من لوحة الواي فاي.")
                }
            }
        }
        return tr("Could not stop Wi-Fi automatically.", "تعذّر إيقاف الواي فاي تلقائياً.")
    }

    private suspend fun waitWifiOff(wm: WifiManager, ms: Long): Boolean {
        val end = SystemClock.elapsedRealtime() + ms
        while (SystemClock.elapsedRealtime() < end) {
            val st = wm.wifiState
            if (st == WifiManager.WIFI_STATE_DISABLED || st == WifiManager.WIFI_STATE_DISABLING) return true
            delay(250)
        }
        return false
    }

    private suspend fun tryDirect(wm: WifiManager): Boolean {
        @Suppress("DEPRECATION")
        val accepted = try {
            wm.setWifiEnabled(false)
        } catch (e: Exception) {
            false
        }
        val ok = accepted && waitWifiOff(wm, 4000)
        Store.directState = if (ok) 1 else -1
        return ok
    }

    private suspend fun tryAccessibility(app: Context, wm: WifiManager): Boolean {
        if (!WifiAccessibilityService.isEnabled(app)) return false
        WifiAccessibilityService.requestDisable()
        openWifiSettings(app)
        val ok = waitWifiOff(wm, 12_000)
        if (!ok) WifiAccessibilityService.cancelRequest()
        return ok
    }

    private suspend fun tryVpn(app: Context): Boolean {
        if (!BlockVpnService.start(app)) return false
        val end = SystemClock.elapsedRealtime() + 3000
        while (SystemClock.elapsedRealtime() < end) {
            if (BlockState.active.value) return true
            delay(200)
        }
        return BlockState.active.value
    }

    // ---------------- tests used by the Action tab ----------------

    private fun toast(app: Context, msg: String) {
        Handler(Looper.getMainLooper()).post { Toast.makeText(app, msg, Toast.LENGTH_LONG).show() }
    }

    /** Switches Wi-Fi off for 3 seconds and back on, to check that "Wi-Fi control" works on this phone. */
    fun testDirect(ctx: Context) {
        val app = ctx.applicationContext
        scope.launch {
            val wm = app.getSystemService(Context.WIFI_SERVICE) as WifiManager
            if (!wm.isWifiEnabled) {
                toast(app, tr("Turn Wi-Fi on first, then test.", "شغّل الواي فاي أولاً ثم جرّب."))
                return@launch
            }
            toast(app, tr("Testing: Wi-Fi will go off for 3 seconds...", "اختبار: سيُطفأ الواي فاي لمدة 3 ثوانٍ..."))
            val ok = tryDirect(wm)
            if (ok) {
                delay(3000)
                @Suppress("DEPRECATION")
                try { wm.setWifiEnabled(true) } catch (_: Exception) {}
                toast(app, tr("Wi-Fi control works on this phone.", "التحكم في الواي فاي يعمل على هذا الهاتف."))
            } else {
                toast(app, tr("Blocked by the system. Allow 'Wi-Fi control' in the app's permissions, or use another method.", "تم المنع من النظام. اسمح بصلاحية 'التحكم في الواي فاي' للتطبيق أو استخدم طريقة أخرى."))
            }
        }
    }

    /** Blocks the internet with the VPN for 5 seconds. */
    fun testVpn(ctx: Context) {
        val app = ctx.applicationContext
        scope.launch {
            if (!BlockVpnService.start(app)) {
                toast(app, tr("VPN permission is not allowed yet.", "لم يتم السماح بصلاحية VPN بعد."))
                return@launch
            }
            toast(app, tr("Internet is blocked for 5 seconds...", "الإنترنت محظور لمدة 5 ثوانٍ..."))
            delay(5000)
            BlockVpnService.stop(app)
        }
    }
}
