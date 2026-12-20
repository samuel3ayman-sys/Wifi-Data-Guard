package com.samuel.wifidataguard

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.media.RingtoneManager
import android.net.Uri
import android.provider.OpenableColumns
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

fun soundTitle(ctx: Context, spec: String?, isMax: Boolean): String {
    if (spec == null) return tr("Default sound", "الصوت الافتراضي")
    if (spec.isEmpty()) return tr("Silent", "صامت")
    val builtin = BuiltinSounds.find(spec)
    if (builtin != null) return builtin.label
    return displayName(ctx, Uri.parse(spec)) ?: tr("Custom sound", "صوت مخصص")
}

private fun displayName(ctx: Context, uri: Uri): String? {
    var name: String? = null
    try {
        val c = ctx.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
        if (c != null) {
            try {
                if (c.moveToFirst()) {
                    val i = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (i >= 0) name = c.getString(i)
                }
            } finally {
                c.close()
            }
        }
    } catch (_: Exception) {
    }
    if (name != null) return name
    return try {
        RingtoneManager.getRingtone(ctx, uri)?.getTitle(ctx)
    } catch (_: Exception) {
        null
    }
}

@Composable
fun ActionScreen() {
    val ctx = LocalContext.current
    val s by Store.settings.collectAsState()
    val tick = rememberResumeTick()
    var vpnTick by remember { mutableIntStateOf(0) }
    val overlayOk = remember(tick) { OverlayAlert.canShow(ctx) }
    val accessOk = remember(tick) { WifiAccessibilityService.isEnabled(ctx) }
    val vpnOk = remember(tick, vpnTick) { BlockVpnService.consentIntent(ctx) == null }
    val directOk = remember(tick) { Permissions.wifiChangeAllowed(ctx) }

    var pendingLevel by remember { mutableIntStateOf(Alerts.LEVEL_WARN) }
    var soundDialog by remember { mutableIntStateOf(0) } // 0 = closed, 1 = warning, 2 = limit

    fun setSound(level: Int, spec: String?) {
        Store.updateSettings { if (level == Alerts.LEVEL_MAX) it.copy(maxSound = spec) else it.copy(warnSound = spec) }
    }

    val ringtoneLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        if (r.resultCode == Activity.RESULT_OK) {
            @Suppress("DEPRECATION")
            val uri: Uri? = r.data?.getParcelableExtra(RingtoneManager.EXTRA_RINGTONE_PICKED_URI)
            setSound(pendingLevel, uri?.toString() ?: "")
        }
    }
    val fileLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) {
            try {
                ctx.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            } catch (_: Exception) {
            }
            setSound(pendingLevel, uri.toString())
        }
    }
    val vpnLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        vpnTick++
    }

    Page {
        H1(tr("Action", "الإجراء"), tr("What the app does when a limit is reached.", "ما يفعله التطبيق عند الوصول إلى حد."))

        // ---------------- monitoring ----------------
        SectionCard {
            ToggleRow(
                title = tr("Monitoring", "المراقبة"),
                subtitle = if (s.monitoring) tr("On: counting Wi-Fi data in the background", "مفعّلة: يتم حساب بيانات الواي فاي في الخلفية")
                else tr("Off: nothing is counted or blocked", "متوقفة: لا يتم حساب أو حظر أي شيء"),
                checked = s.monitoring,
                onChange = { on -> setMonitoring(ctx, on) },
            )
        }

        // ---------------- alerts ----------------
        SectionCard {
            SectionTitle(tr("Alerts", "التنبيهات"))
            ToggleRow(
                title = tr("Warning alert", "تنبيه التحذير"),
                subtitle = tr("At ", "عند ") + formatMB(s.warnMB.toDouble()),
                checked = s.warnEnabled,
                onChange = { v -> Store.updateSettings { it.copy(warnEnabled = v) } },
            )
            HorizontalDivider(color = Pal.Track)
            ToggleRow(
                title = tr("Limit alert", "تنبيه الحد الأقصى"),
                subtitle = tr("At ", "عند ") + formatMB(s.maxMB.toDouble()),
                checked = s.maxEnabled,
                onChange = { v -> Store.updateSettings { it.copy(maxEnabled = v) } },
            )
            HorizontalDivider(color = Pal.Track)
            ToggleRow(
                title = tr("Pop-up window", "نافذة منبثقة"),
                subtitle = tr("Appears on top of any app the moment a limit is reached", "تظهر فوق أي تطبيق لحظة الوصول إلى الحد"),
                checked = s.popupEnabled,
                onChange = { v -> Store.updateSettings { it.copy(popupEnabled = v) } },
            )
            if (s.popupEnabled && !overlayOk) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        tr(
                            "Needs \"Display over other apps\" to appear on top of other apps.",
                            "تحتاج صلاحية \"العرض فوق التطبيقات الأخرى\" لتظهر فوق التطبيقات."
                        ),
                        color = Pal.Red, fontSize = 12.sp, modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = {
                        Permissions.launch(
                            ctx,
                            Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${ctx.packageName}"))
                        )
                    }) { Text(tr("Fix", "إصلاح"), color = Pal.Cyan) }
                }
            }
        }

        // ---------------- sounds ----------------
        SectionCard {
            SectionTitle(tr("Sounds", "الأصوات"))
            ToggleRow(
                title = tr("Play sound", "تشغيل الصوت"),
                subtitle = tr("Off = notification and pop-up only", "إيقاف = إشعار ونافذة فقط"),
                checked = s.soundEnabled,
                onChange = { v -> Store.updateSettings { it.copy(soundEnabled = v) } },
            )
            HorizontalDivider(color = Pal.Track)
            SoundRow(
                title = tr("Warning sound", "صوت التحذير"),
                name = soundTitle(ctx, s.warnSound, false),
                enabled = s.soundEnabled,
                onPlay = { SoundPlayer.playSpec(ctx, s.warnSound, false, s.soundStream, false) },
                onChange = { soundDialog = 1 },
            )
            SoundRow(
                title = tr("Limit sound", "صوت الحد الأقصى"),
                name = soundTitle(ctx, s.maxSound, true),
                enabled = s.soundEnabled,
                onPlay = { SoundPlayer.playSpec(ctx, s.maxSound, true, s.soundStream, false) },
                onChange = { soundDialog = 2 },
            )
            HorizontalDivider(color = Pal.Track)
            Text(tr("Play on", "التشغيل على"), color = Pal.Text, fontWeight = FontWeight.Medium)
            ChoiceChips(
                options = listOf(
                    tr("Alarm volume", "صوت المنبه") to 0,
                    tr("Media volume", "صوت الوسائط") to 1,
                    tr("Notification volume", "صوت الإشعارات") to 2,
                ),
                selected = s.soundStream,
                onSelect = { v -> Store.updateSettings { it.copy(soundStream = v) } },
            )
            ToggleRow(
                title = tr("Repeat sound", "تكرار الصوت"),
                subtitle = tr("Keeps playing (up to 30 s) until you dismiss the pop-up", "يستمر بالتشغيل (حتى 30 ثانية) حتى تغلق النافذة"),
                checked = s.repeatSound,
                enabled = s.soundEnabled,
                onChange = { v -> Store.updateSettings { it.copy(repeatSound = v) } },
            )
        }

        // ---------------- stop method ----------------
        SectionCard {
            SectionTitle(
                tr("When the limit is reached", "عند الوصول إلى الحد الأقصى"),
                tr("Choose how the app stops your Wi-Fi.", "اختر كيف يوقف التطبيق الواي فاي.")
            )
            MethodRow(
                selected = s.stopMethod == METHOD_NONE,
                title = tr("Alert only", "تنبيه فقط"),
                desc = tr("Do not stop anything, just warn me.", "لا توقف شيئاً، فقط نبّهني."),
                onSelect = { Store.updateSettings { it.copy(stopMethod = METHOD_NONE) } },
            )
            MethodRow(
                selected = s.stopMethod == METHOD_DIRECT,
                title = tr("Wi-Fi control (turn Wi-Fi off)", "التحكم في الواي فاي (إطفاء الواي فاي)"),
                desc = tr(
                    "Switches Wi-Fi off directly, no taps needed. Needs the \"Wi-Fi control\" permission to be allowed.",
                    "يطفئ الواي فاي مباشرة دون أي ضغطات. يحتاج السماح بصلاحية \"التحكم في الواي فاي\"."
                ),
                status = if (directOk) tr("Allowed", "مسموح") else tr("Needs \"Change Wi-Fi connectivity\" permission", "يحتاج صلاحية \"تغيير اتصال الواي فاي\""),
                statusColor = if (directOk) Pal.Green else Pal.Amber,
                actionLabel = if (directOk) tr("Test", "اختبار") else tr("Allow", "السماح"),
                onAction = { if (directOk) Enforcer.testDirect(ctx) else Permissions.openAppPermissions(ctx) },
                onSelect = { Store.updateSettings { it.copy(stopMethod = METHOD_DIRECT) } },
            )
            MethodRow(
                selected = s.stopMethod == METHOD_ACCESS,
                title = tr("Accessibility", "إمكانية الوصول"),
                desc = tr("Opens the Wi-Fi panel and taps the Wi-Fi switch for you.", "يفتح لوحة الواي فاي ويضغط على مفتاح الواي فاي نيابةً عنك."),
                status = if (accessOk) tr("Enabled", "مفعّل") else tr("Not enabled yet", "غير مفعّل بعد"),
                statusColor = if (accessOk) Pal.Green else Pal.Amber,
                actionLabel = if (accessOk) null else tr("Enable", "تفعيل"),
                onAction = { Permissions.launch(ctx, Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) },
                onSelect = { Store.updateSettings { it.copy(stopMethod = METHOD_ACCESS) } },
            )
            MethodRow(
                selected = s.stopMethod == METHOD_VPN,
                title = tr("VPN block", "حظر VPN"),
                desc = tr(
                    "Blocks internet for every app with a local VPN (also blocks mobile data while active). Releases when Wi-Fi disconnects or a new day starts.",
                    "يحظر الإنترنت عن كل التطبيقات عبر VPN محلي (ويحظر بيانات الجوال أثناء التفعيل). يُلغى عند انقطاع الواي فاي أو بداية يوم جديد."
                ),
                status = if (vpnOk) tr("Allowed", "مسموح") else tr("Needs your permission once", "يحتاج إلى سماحك مرة واحدة"),
                statusColor = if (vpnOk) Pal.Green else Pal.Amber,
                actionLabel = if (vpnOk) tr("Test", "اختبار") else tr("Allow", "السماح"),
                onAction = {
                    val i = BlockVpnService.consentIntent(ctx)
                    if (i != null) vpnLauncher.launch(i) else Enforcer.testVpn(ctx)
                },
                onSelect = { Store.updateSettings { it.copy(stopMethod = METHOD_VPN) } },
            )
            MethodRow(
                selected = s.stopMethod == METHOD_OPEN,
                title = tr("Open Wi-Fi settings", "فتح إعدادات الواي فاي"),
                desc = tr("Opens the Wi-Fi panel and you switch it off yourself.", "يفتح لوحة الواي فاي وتطفئه بنفسك."),
                onSelect = { Store.updateSettings { it.copy(stopMethod = METHOD_OPEN) } },
            )
            HorizontalDivider(color = Pal.Track)
            ToggleRow(
                title = tr("Try the other methods if it fails", "جرّب الطرق الأخرى إذا فشلت"),
                subtitle = tr(
                    "Order: Wi-Fi control, Accessibility, VPN block, open settings",
                    "الترتيب: التحكم في الواي فاي، إمكانية الوصول، حظر VPN، فتح الإعدادات"
                ),
                checked = s.fallback,
                enabled = s.stopMethod != METHOD_NONE,
                onChange = { v -> Store.updateSettings { it.copy(fallback = v) } },
            )
            Text(tr("Wait before stopping", "الانتظار قبل الإيقاف"), color = Pal.Text, fontWeight = FontWeight.Medium)
            Text(
                tr("The pop-up counts down and lets you press \"Keep Wi-Fi on\".", "تعدّ النافذة تنازلياً وتتيح لك الضغط على \"إبقاء الواي فاي يعمل\"."),
                color = Pal.Muted, fontSize = 12.sp,
            )
            ChoiceChips(
                options = listOf(
                    tr("Now", "فوراً") to 0,
                    tr("5 s", "5 ث") to 5,
                    tr("10 s", "10 ث") to 10,
                    tr("30 s", "30 ث") to 30,
                ),
                selected = s.graceSeconds,
                onSelect = { v -> Store.updateSettings { it.copy(graceSeconds = v) } },
            )
            Text(
                tr("If Wi-Fi is switched on again, stop it again after", "إذا أُعيد تشغيل الواي فاي، أوقفه مجدداً بعد"),
                color = Pal.Text, fontWeight = FontWeight.Medium,
            )
            ChoiceChips(
                options = listOf(
                    tr("Never", "أبداً") to 0,
                    tr("1 min", "1 د") to 1,
                    tr("5 min", "5 د") to 5,
                    tr("10 min", "10 د") to 10,
                    tr("30 min", "30 د") to 30,
                ),
                selected = s.repeatMinutes,
                onSelect = { v -> Store.updateSettings { it.copy(repeatMinutes = v) } },
            )
        }
    }

    if (soundDialog != 0) {
        val lvl = if (soundDialog == 2) Alerts.LEVEL_MAX else Alerts.LEVEL_WARN
        val current = if (lvl == Alerts.LEVEL_MAX) s.maxSound else s.warnSound
        val builtins = if (lvl == Alerts.LEVEL_MAX) BuiltinSounds.limit else BuiltinSounds.warning
        AlertDialog(
            onDismissRequest = { soundDialog = 0 },
            title = { Text(if (lvl == Alerts.LEVEL_MAX) tr("Limit sound", "صوت الحد الأقصى") else tr("Warning sound", "صوت التحذير")) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    DialogOption(tr("Default sound", "الصوت الافتراضي")) { setSound(lvl, null); soundDialog = 0 }
                    builtins.forEach { b ->
                        DialogOption(b.label) { setSound(lvl, BuiltinSounds.spec(b)); soundDialog = 0 }
                    }
                    DialogOption(tr("Phone sounds...", "أصوات الهاتف...")) {
                        pendingLevel = lvl
                        soundDialog = 0
                        val i = Intent(RingtoneManager.ACTION_RINGTONE_PICKER).apply {
                            putExtra(RingtoneManager.EXTRA_RINGTONE_TYPE, RingtoneManager.TYPE_ALL)
                            putExtra(RingtoneManager.EXTRA_RINGTONE_TITLE, tr("Alert sound", "صوت التنبيه"))
                            putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_DEFAULT, true)
                            putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_SILENT, true)
                            if (current != null && current.isNotEmpty() && !current.startsWith(BuiltinSounds.PREFIX)) {
                                putExtra(RingtoneManager.EXTRA_RINGTONE_EXISTING_URI, Uri.parse(current))
                            }
                        }
                        ringtoneLauncher.launch(i)
                    }
                    DialogOption(tr("Choose an audio file...", "اختر ملفاً صوتياً...")) {
                        pendingLevel = lvl
                        soundDialog = 0
                        fileLauncher.launch(arrayOf("audio/*"))
                    }
                    DialogOption(tr("Silent", "صامت")) { setSound(lvl, ""); soundDialog = 0 }
                }
            },
            confirmButton = {},
            dismissButton = { TextButton(onClick = { soundDialog = 0 }) { Text(tr("Cancel", "إلغاء")) } },
        )
    }
}

@Composable
private fun DialogOption(label: String, onClick: () -> Unit) {
    Text(
        label,
        color = Pal.Text,
        fontSize = 16.sp,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable { onClick() }
            .padding(vertical = 14.dp, horizontal = 8.dp),
    )
}

@Composable
private fun SoundRow(title: String, name: String, enabled: Boolean, onPlay: () -> Unit, onChange: () -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, color = if (enabled) Pal.Text else Pal.Muted, fontWeight = FontWeight.Medium)
            Text(name, color = Pal.Muted, fontSize = 12.sp, maxLines = 1)
        }
        TextButton(onClick = onPlay, enabled = enabled) { Text(tr("Play", "تشغيل"), color = if (enabled) Pal.Green else Pal.Muted) }
        TextButton(onClick = onChange, enabled = enabled) { Text(tr("Change", "تغيير"), color = if (enabled) Pal.Cyan else Pal.Muted) }
    }
}

@Composable
private fun MethodRow(
    selected: Boolean,
    title: String,
    desc: String,
    status: String? = null,
    statusColor: Color = Pal.Muted,
    actionLabel: String? = null,
    onAction: () -> Unit = {},
    onSelect: () -> Unit,
) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        // the option itself is one radio item for screen readers; its action button stays separate
        Row(
            Modifier
                .weight(1f)
                .heightIn(min = 48.dp)
                .clip(RoundedCornerShape(14.dp))
                .selectable(selected = selected, role = Role.RadioButton, onClick = onSelect)
                .padding(vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            RadioButton(
                selected = selected,
                onClick = null,
                colors = RadioButtonDefaults.colors(selectedColor = Pal.Cyan, unselectedColor = Pal.Muted),
            )
            Column(Modifier.weight(1f)) {
                Text(title, color = Pal.Text, fontWeight = FontWeight.Medium, fontSize = 15.sp)
                Text(desc, color = Pal.Muted, fontSize = 12.sp)
                if (status != null) Text(status, color = statusColor, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            }
        }
        if (actionLabel != null) {
            TextButton(onClick = onAction) { Text(actionLabel, color = Pal.Cyan) }
        }
    }
}
