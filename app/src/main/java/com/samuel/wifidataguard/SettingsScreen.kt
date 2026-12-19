package com.samuel.wifidataguard

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

const val FEEDBACK_EMAIL = "samuel3ayman@gmail.com"

fun appVersion(ctx: Context): String = try {
    ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName ?: "?"
} catch (_: Exception) {
    "?"
}

fun sendFeedback(ctx: Context) {
    val version = appVersion(ctx)
    val body = "\n\n---\nApp: $version\nAndroid: ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})\n" +
        "Device: ${Build.MANUFACTURER} ${Build.MODEL}"
    val i = Intent(Intent.ACTION_SENDTO).apply {
        data = Uri.parse("mailto:")
        putExtra(Intent.EXTRA_EMAIL, arrayOf(FEEDBACK_EMAIL))
        putExtra(Intent.EXTRA_SUBJECT, "Wi-Fi Data Guard $version feedback")
        putExtra(Intent.EXTRA_TEXT, body)
    }
    try {
        ctx.startActivity(Intent.createChooser(i, tr("Send feedback", "إرسال ملاحظات")))
    } catch (_: Exception) {
        toast(ctx, tr("No email app found.", "لا يوجد تطبيق بريد إلكتروني."))
    }
}

@Composable
fun SettingsScreen() {
    val ctx = LocalContext.current
    val s by Store.settings.collectAsState()
    val tick = rememberResumeTick()
    val perms = remember(tick) { Permissions.all(ctx) }
    var confirmReset by remember { mutableStateOf(false) }

    Page {
        H1(tr("Settings", "الإعدادات"))

        SectionCard {
            SectionTitle(tr("Language", "اللغة"))
            ChoiceChips(
                options = listOf(
                    tr("System", "النظام") to 0,
                    "English" to 1,
                    "العربية" to 2,
                ),
                selected = s.language,
                onSelect = { v ->
                    Store.updateSettings { it.copy(language = v) }
                    (ctx as? Activity)?.recreate()
                },
            )
        }

        SectionCard {
            SectionTitle(tr("Appearance", "المظهر"))
            ChoiceChips(
                options = listOf(
                    tr("Follow system", "حسب النظام") to 0,
                    tr("Light", "فاتح") to 1,
                    tr("Dark", "داكن") to 2,
                ),
                selected = s.themeMode,
                onSelect = { v -> Store.updateSettings { it.copy(themeMode = v) } },
            )
        }

        SectionCard {
            SectionTitle(tr("General", "عام"))
            ToggleRow(
                title = tr("Start when the phone starts", "التشغيل عند بدء الهاتف"),
                subtitle = tr("Keeps monitoring after a restart", "يستمر بالمراقبة بعد إعادة التشغيل"),
                checked = s.startOnBoot,
                onChange = { v -> Store.updateSettings { it.copy(startOnBoot = v) } },
            )
        }

        SectionCard {
            SectionTitle(
                tr("Permissions", "الصلاحيات"),
                tr("Helps alerts appear on top of other apps and keeps the monitor running.", "تساعد التنبيهات على الظهور فوق التطبيقات الأخرى وتُبقي المراقبة تعمل.")
            )
            perms.forEach { p ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier
                            .size(10.dp)
                            .clip(CircleShape)
                            .background(if (p.granted) Pal.Green else Pal.Amber)
                    )
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(p.title, color = Pal.Text, fontWeight = FontWeight.Medium)
                        Text(p.desc, color = Pal.Muted, fontSize = 12.sp)
                    }
                    if (!p.granted) TextButton(onClick = { p.fix(ctx) }) { Text(tr("Fix", "إصلاح"), color = Pal.Cyan) }
                    else Text(tr("OK", "تم"), color = Pal.Green, fontSize = 13.sp)
                }
            }
            HorizontalDivider(color = Pal.Track)
            OutlinedButton(
                onClick = { Permissions.openAppDetails(ctx) },
                modifier = Modifier.fillMaxWidth(),
            ) { Text(tr("Open this app's system permissions", "فتح صلاحيات التطبيق في النظام"), color = Pal.Text) }
        }

        SectionCard {
            SectionTitle(tr("About", "حول التطبيق"))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(tr("Version", "الإصدار"), color = Pal.Muted, modifier = Modifier.weight(1f))
                Text(appVersion(ctx), color = Pal.Text, fontWeight = FontWeight.SemiBold)
            }
            Button(
                onClick = { sendFeedback(ctx) },
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.buttonColors(containerColor = Pal.Cyan, contentColor = Pal.OnAccent),
            ) { Text(tr("Send feedback", "إرسال ملاحظات"), fontWeight = FontWeight.Bold) }
        }

        OutlinedButton(
            onClick = { confirmReset = true },
            modifier = Modifier.fillMaxWidth(),
            colors = ButtonDefaults.outlinedButtonColors(contentColor = Pal.Muted),
        ) { Text(tr("Reset all settings (keeps limits)", "إعادة ضبط كل الإعدادات (مع الإبقاء على الحدود)")) }
    }

    if (confirmReset) {
        AlertDialog(
            onDismissRequest = { confirmReset = false },
            title = { Text(tr("Reset settings?", "إعادة ضبط الإعدادات؟")) },
            text = {
                Text(
                    tr(
                        "Sounds, pop-up, stop method and appearance go back to defaults. Your limits and today's usage stay.",
                        "ترجع الأصوات والنافذة وطريقة الإيقاف والمظهر إلى الإعدادات الافتراضية. تبقى حدودك واستهلاك اليوم."
                    )
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    Store.updateSettings { AppSettings(warnMB = it.warnMB, maxMB = it.maxMB, monitoring = it.monitoring, language = it.language) }
                    confirmReset = false
                }) { Text(tr("Reset", "إعادة ضبط")) }
            },
            dismissButton = { TextButton(onClick = { confirmReset = false }) { Text(tr("Cancel", "إلغاء")) } },
        )
    }
}
