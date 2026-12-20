package com.samuel.wifidataguard

import android.app.AppOpsManager
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Process
import android.os.PowerManager
import android.provider.Settings
import androidx.core.app.NotificationManagerCompat

data class PermStatus(
    val title: String,
    val desc: String,
    val granted: Boolean,
    val fix: (Context) -> Unit,
)

object Permissions {
    @Suppress("DEPRECATION")
    private fun appOpAllowed(ctx: Context): Boolean {
        return try {
            val ops = ctx.getSystemService(Context.APP_OPS_SERVICE) as AppOpsManager
            val mode = ops.checkOpNoThrow("android:change_wifi_state", Process.myUid(), ctx.packageName)
            mode == AppOpsManager.MODE_ALLOWED || mode == AppOpsManager.MODE_DEFAULT
        } catch (_: Exception) {
            true
        }
    }

    /**
     * Can the app switch Wi-Fi off by itself? This only READS what is known (the result of the last
     * real attempt or Test, and the phone's permission record). It never touches Wi-Fi, so it can
     * never make the phone show a permission pop-up.
     */
    fun wifiChangeAllowed(ctx: Context): Boolean = when (Store.directState) {
        1 -> true
        -1 -> false
        else -> appOpAllowed(ctx)
    }

    /** Opens the page where the permission is switched on (the phone's own editor when it has one). */
    fun openAppPermissions(c: Context) {
        Store.directState = 0 // assume it will be allowed now; the next real attempt or Test shows the truth
        try {
            val i = Intent("miui.intent.action.APP_PERM_EDITOR")
                .setClassName("com.miui.securitycenter", "com.miui.permcenter.permissions.PermissionsEditorActivity")
                .putExtra("extra_pkgname", c.packageName)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            c.startActivity(i)
        } catch (_: Exception) {
            openAppDetails(c)
        }
    }

    fun openAppDetails(c: Context) {
        launch(c, Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${c.packageName}")))
    }

    fun launch(c: Context, i: Intent) {
        try {
            c.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (_: Exception) {
            try {
                c.startActivity(
                    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${c.packageName}"))
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                )
            } catch (_: Exception) {
            }
        }
    }

    fun all(ctx: Context): List<PermStatus> {
        val list = mutableListOf<PermStatus>()
        val s = Store.settings.value
        val usesDirect = s.stopMethod == METHOD_DIRECT || (s.fallback && s.stopMethod != METHOD_NONE)

        list += PermStatus(
            tr("Usage access", "الوصول إلى الاستخدام"),
            tr("Gives exact Wi-Fi numbers that match Android's data usage, and shows the top apps.", "يعطي أرقام واي فاي دقيقة تطابق استهلاك البيانات في أندرويد ويعرض أكثر التطبيقات استهلاكاً."),
            UsageEngine.hasUsageAccess(ctx)
        ) { c ->
            try {
                c.startActivity(
                    Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS, Uri.parse("package:${c.packageName}"))
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                )
            } catch (_: Exception) {
                launch(c, Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS))
            }
        }

        list += PermStatus(
            tr("Notifications", "الإشعارات"),
            tr("Needed to show warning and limit alerts.", "مطلوبة لعرض تنبيهات التحذير والحد."),
            NotificationManagerCompat.from(ctx).areNotificationsEnabled()
        ) { c ->
            launch(
                c, Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                    .putExtra(Settings.EXTRA_APP_PACKAGE, c.packageName)
            )
        }

        list += PermStatus(
            tr("Display over other apps", "العرض فوق التطبيقات الأخرى"),
            tr("Lets the alert pop up on top of other apps.", "يسمح للتنبيه بالظهور فوق التطبيقات الأخرى."),
            Settings.canDrawOverlays(ctx)
        ) { c ->
            launch(c, Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${c.packageName}")))
        }

        if (usesDirect) {
            list += PermStatus(
                tr("Change Wi-Fi connectivity", "تغيير اتصال الواي فاي"),
                tr(
                    "Recommended: lets the app switch Wi-Fi off by itself at the limit. Without it the app can only open the Wi-Fi panel.",
                    "موصى به: يسمح للتطبيق بإطفاء الواي فاي تلقائياً عند الحد. بدونه يستطيع التطبيق فتح لوحة الواي فاي فقط."
                ),
                wifiChangeAllowed(ctx)
            ) { c -> openAppPermissions(c) }
        }

        val pm = ctx.getSystemService(PowerManager::class.java)
        list += PermStatus(
            tr("Unrestricted battery", "بطارية غير مقيّدة"),
            tr("Stops Android from closing the monitor in the background.", "يمنع أندرويد من إغلاق المراقبة في الخلفية."),
            pm?.isIgnoringBatteryOptimizations(ctx.packageName) ?: true
        ) { c ->
            launch(c, Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:${c.packageName}")))
        }

        if (Build.VERSION.SDK_INT >= 34) {
            val nm = ctx.getSystemService(NotificationManager::class.java)
            list += PermStatus(
                tr("Full-screen alerts", "تنبيهات ملء الشاشة"),
                tr("Lets the alert open on the lock screen.", "يسمح للتنبيه بالظهور على شاشة القفل."),
                nm.canUseFullScreenIntent()
            ) { c ->
                launch(c, Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, Uri.parse("package:${c.packageName}")))
            }
        }
        return list
    }
}
