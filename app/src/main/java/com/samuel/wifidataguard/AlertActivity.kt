package com.samuel.wifidataguard

import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.getValue
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** The pop-up that appears on top of any app (and on the lock screen). */
class AlertActivity : ComponentActivity() {
    private var level by mutableIntStateOf(Alerts.LEVEL_MAX)
    private var usedBytes by mutableLongStateOf(0L)

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(Lang.wrap(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Store.init(this)
        if (Build.VERSION.SDK_INT >= 27) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(
                WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
                    WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON
            )
        }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        handle(intent)
        setContent {
            WifiGuardTheme {
                val s by Store.settings.collectAsState()
                AlertCard(
                    level = level,
                    usedBytes = usedBytes,
                    maxMB = s.maxMB,
                    warnMB = s.warnMB,
                    onOpenWifi = { openWifiSettings(this) },
                    onDismiss = { dismiss() },
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handle(intent)
    }

    private fun handle(i: Intent) {
        level = i.getIntExtra(Alerts.EXTRA_LEVEL, Alerts.LEVEL_MAX)
        usedBytes = i.getLongExtra(Alerts.EXTRA_BYTES, Store.usage.value.bytes)
    }

    private fun dismiss() {
        SoundPlayer.stop()
        finish()
    }

    override fun onDestroy() {
        SoundPlayer.stop()
        super.onDestroy()
    }
}

@androidx.compose.runtime.Composable
private fun AlertCard(
    level: Int,
    usedBytes: Long,
    maxMB: Int,
    warnMB: Int,
    onOpenWifi: () -> Unit,
    onDismiss: () -> Unit,
) {
    val isMax = level == Alerts.LEVEL_MAX
    val accent = if (isMax) Pal.Red else Pal.Amber
    val usedMB = usedBytes / 1048576.0
    val frac = (usedMB / maxMB).coerceIn(0.0, 1.0).toFloat()

    Box(
        Modifier
            .fillMaxSize()
            .background(Color(0xCC000000)),
        contentAlignment = Alignment.Center,
    ) {
        Card(
            modifier = Modifier.padding(24.dp),
            shape = RoundedCornerShape(28.dp),
            colors = CardDefaults.cardColors(containerColor = Pal.Card),
        ) {
            Column(
                Modifier.padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Box(
                    Modifier
                        .size(64.dp)
                        .clip(CircleShape)
                        .background(accent.copy(alpha = 0.18f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Text("!", color = accent, fontSize = 34.sp, fontWeight = FontWeight.Bold)
                }
                Text(
                    if (isMax) tr("Wi-Fi limit reached", "تم الوصول لحد الواي فاي") else tr("Wi-Fi usage warning", "تحذير استهلاك الواي فاي"),
                    color = Pal.Text, fontSize = 22.sp, fontWeight = FontWeight.Bold,
                )
                Text(
                    if (isMax)
                        tr(
                            "You have used ${formatMB(usedMB)} today. The maximum of ${formatMB(maxMB.toDouble())} is reached.",
                            "استهلكت ${formatMB(usedMB)} اليوم. تم الوصول للحد الأقصى ${formatMB(maxMB.toDouble())}."
                        )
                    else
                        tr(
                            "You have used ${formatMB(usedMB)} today. You passed your warning limit of ${formatMB(warnMB.toDouble())}.",
                            "استهلكت ${formatMB(usedMB)} اليوم. تجاوزت حد التحذير ${formatMB(warnMB.toDouble())}."
                        ),
                    color = Pal.Muted, fontSize = 15.sp, textAlign = TextAlign.Center,
                )
                LinearProgressIndicator(
                    progress = { frac },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(10.dp)
                        .clip(RoundedCornerShape(5.dp)),
                    color = accent,
                    trackColor = Pal.Track,
                )
                Spacer(Modifier.height(4.dp))
                if (isMax) {
                    Button(
                        onClick = onOpenWifi,
                        modifier = Modifier.fillMaxWidth(),
                        colors = ButtonDefaults.buttonColors(containerColor = accent, contentColor = Pal.OnAccent),
                    ) { Text(tr("Open Wi-Fi settings", "فتح إعدادات الواي فاي"), fontWeight = FontWeight.Bold) }
                }
                TextButton(onClick = onDismiss, modifier = Modifier.fillMaxWidth()) {
                    Text(tr("Dismiss", "إغلاق"), color = Pal.Text)
                }
            }
        }
    }
}
