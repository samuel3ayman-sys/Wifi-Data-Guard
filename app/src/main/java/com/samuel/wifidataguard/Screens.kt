package com.samuel.wifidataguard

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin

enum class Status { OK, WARN, MAX, PAUSED }

fun statusOf(usedMB: Double, s: AppSettings): Status = when {
    !s.monitoring -> Status.PAUSED
    usedMB >= s.maxMB -> Status.MAX
    usedMB >= s.warnMB -> Status.WARN
    else -> Status.OK
}

fun statusColor(st: Status): Color = when (st) {
    Status.OK -> Pal.Cyan
    Status.WARN -> Pal.Amber
    Status.MAX -> Pal.Red
    Status.PAUSED -> Pal.Muted
}

fun statusLabel(st: Status): String = when (st) {
    Status.OK -> tr("Within limits", "ضمن الحد")
    Status.WARN -> tr("Warning level", "مستوى التحذير")
    Status.MAX -> tr("Limit reached", "تم الوصول للحد")
    Status.PAUSED -> tr("Monitoring paused", "المراقبة متوقفة")
}

/** short label for the chart: "850 MB" or "1.4 GB" */
fun formatShort(bytes: Long): String {
    val mb = bytes / 1048576.0
    return if (mb >= 1024) String.format(Locale.US, "%.1f GB", mb / 1024.0)
    else String.format(Locale.US, "%.0f MB", mb)
}

private fun dayLabel(d: String): String = try {
    LocalDate.parse(d).dayOfWeek.getDisplayName(java.time.format.TextStyle.SHORT, Lang.locale())
} catch (_: Exception) {
    "?"
}

private fun fromPickerMillis(ms: Long): LocalDate =
    Instant.ofEpochMilli(ms).atZone(ZoneOffset.UTC).toLocalDate()

// ------------------------------------------------------------------ dashboard

@Composable
fun DashboardScreen() {
    val ctx = LocalContext.current
    val s by Store.settings.collectAsState()
    val u by Store.usage.collectAsState()
    val blocked by BlockState.active.collectAsState()
    val tick = rememberResumeTick()

    // refresh the counter every time the app comes to the foreground
    LaunchedEffect(tick) {
        withContext(Dispatchers.Default) {
            if (Store.settings.value.monitoring) UsageEngine.tick(ctx.applicationContext)
        }
    }
    val missing = remember(tick) { Permissions.all(ctx).filter { !it.granted } }
    val exact = remember(tick) { UsageEngine.hasUsageAccess(ctx) }

    val usedMB = u.bytes / 1048576.0
    val status = statusOf(usedMB, s)

    Page {
        // ---- header with the app logo (home page only) ----
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier
                    .size(52.dp)
                    .clip(RoundedCornerShape(15.dp))
                    .background(Color(0xFF0B1220)),
                contentAlignment = Alignment.Center,
            ) {
                Image(
                    painter = painterResource(R.drawable.ic_launcher_foreground),
                    contentDescription = null,
                    modifier = Modifier.requiredSize(86.dp),
                )
            }
            Spacer(Modifier.width(12.dp))
            Column {
                Text(
                    tr("Wi-Fi Data Guard", "حارس بيانات الواي فاي"),
                    color = Pal.Text, fontSize = 22.sp, fontWeight = FontWeight.Bold,
                )
                Text(
                    LocalDate.now().format(DateTimeFormatter.ofPattern("EEEE, d MMMM yyyy", Lang.locale())),
                    color = Pal.Muted, fontSize = 13.sp,
                )
            }
        }

        if (blocked) {
            SectionCard {
                Text(tr("Internet is blocked", "الإنترنت محظور"), color = Pal.Red, fontWeight = FontWeight.Bold, fontSize = 16.sp, modifier = Modifier.asHeading())
                Text(
                    tr(
                        "The VPN block is active, so no app has internet. It releases itself when Wi-Fi disconnects or a new day starts.",
                        "حظر VPN مفعّل ولا يوجد إنترنت لأي تطبيق. سيُلغى تلقائياً عند انقطاع الواي فاي أو بداية يوم جديد."
                    ),
                    color = Pal.Muted, fontSize = 13.sp,
                )
                Button(
                    onClick = { BlockVpnService.stop(ctx) },
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.buttonColors(containerColor = Pal.Red, contentColor = Pal.OnAccent),
                ) { Text(tr("Unblock internet", "إلغاء حظر الإنترنت"), fontWeight = FontWeight.Bold) }
            }
        }

        SectionCard {
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                UsageRing(usedMB, s, status)
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
                Box(
                    Modifier
                        .clip(RoundedCornerShape(50))
                        .background(statusColor(status).copy(alpha = 0.16f))
                        .padding(horizontal = 14.dp, vertical = 6.dp)
                ) {
                    Text(statusLabel(status), color = statusColor(status), fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                }
            }
        }

        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            StatTile(tr("Used", "المستخدم"), formatMB(usedMB), Modifier.weight(1f))
            StatTile(tr("Left", "المتبقي"), formatMB((s.maxMB - usedMB).coerceAtLeast(0.0)), Modifier.weight(1f))
            StatTile(tr("Warn at", "التحذير عند"), formatMB(s.warnMB.toDouble()), Modifier.weight(1f))
        }

        if (missing.isNotEmpty()) {
            SectionCard {
                Text(tr("Setup needed", "إعداد مطلوب"), color = Pal.Amber, fontWeight = FontWeight.Bold, fontSize = 16.sp, modifier = Modifier.asHeading())
                Text(
                    tr(
                        "Alerts may not appear over other apps until these are allowed.",
                        "قد لا تظهر التنبيهات فوق التطبيقات الأخرى حتى يتم السماح بما يلي."
                    ),
                    color = Pal.Muted, fontSize = 13.sp,
                )
                missing.forEach { p ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(p.title, color = Pal.Text, fontWeight = FontWeight.Medium)
                            Text(p.desc, color = Pal.Muted, fontSize = 12.sp)
                        }
                        TextButton(onClick = { p.fix(ctx) }) { Text(tr("Fix", "إصلاح"), color = Pal.Cyan) }
                    }
                }
            }
        }

        ChartCard(u, s, exact, tick)

        TopAppsCard(exact, tick)

        BannerAd()
    }
}

@Composable
private fun StatTile(label: String, value: String, modifier: Modifier = Modifier) {
    Card(
        modifier = modifier,
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = Pal.Card),
    ) {
        Column(Modifier.padding(14.dp)) {
            Text(label, color = Pal.Muted, fontSize = 12.sp)
            Spacer(Modifier.height(4.dp))
            Text(value, color = Pal.Text, fontSize = 17.sp, fontWeight = FontWeight.Bold, maxLines = 1)
        }
    }
}

@Composable
private fun UsageRing(usedMB: Double, s: AppSettings, status: Status) {
    val frac = (usedMB / s.maxMB).coerceIn(0.0, 1.0).toFloat()
    val animated by animateFloatAsState(frac, label = "ring")
    val color = statusColor(status)
    val warnFrac = (s.warnMB.toFloat() / s.maxMB).coerceIn(0f, 1f)
    val track = Pal.Track
    val marker = Pal.Amber

    Box(Modifier.size(230.dp), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val stroke = 18.dp.toPx()
            val topLeft = Offset(stroke, stroke)
            val arcSize = Size(size.width - stroke * 2, size.height - stroke * 2)
            drawArc(
                color = track, startAngle = 135f, sweepAngle = 270f, useCenter = false,
                topLeft = topLeft, size = arcSize, style = Stroke(stroke, cap = StrokeCap.Round),
            )
            if (animated > 0.001f) {
                drawArc(
                    color = color, startAngle = 135f, sweepAngle = 270f * animated, useCenter = false,
                    topLeft = topLeft, size = arcSize, style = Stroke(stroke, cap = StrokeCap.Round),
                )
            }
            // warning marker
            val angle = Math.toRadians((135f + 270f * warnFrac).toDouble())
            val cx = size.width / 2
            val cy = size.height / 2
            val r = arcSize.width / 2
            val inner = r - stroke * 0.8f
            val outer = r + stroke * 0.8f
            drawLine(
                color = marker,
                start = Offset(cx + (inner * cos(angle)).toFloat(), cy + (inner * sin(angle)).toFloat()),
                end = Offset(cx + (outer * cos(angle)).toFloat(), cy + (outer * sin(angle)).toFloat()),
                strokeWidth = 3.dp.toPx(),
                cap = StrokeCap.Round,
            )
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(formatMB(usedMB), color = Pal.Text, fontSize = 34.sp, fontWeight = FontWeight.Bold)
            Text(tr("of ", "من ") + formatMB(s.maxMB.toDouble()), color = Pal.Muted, fontSize = 14.sp)
        }
    }
}

// ------------------------------------------------------------------ range selection (one per card)

class RangeState(initialMode: Int = 0) {
    /** 0 = last 7 days, 1 = one day, 2 = one month, 3 = custom dates */
    var mode by mutableIntStateOf(initialMode)
    var day by mutableStateOf(LocalDate.now())
    var month by mutableStateOf(YearMonth.now())
    var fromDay by mutableStateOf(LocalDate.now().minusDays(13))
    var toDay by mutableStateOf(LocalDate.now())

    val key: String get() = "$mode|$day|$month|$fromDay|$toDay"

    /** start and end of the selected period, in milliseconds */
    fun bounds(): Pair<Long, Long> {
        val now = System.currentTimeMillis()
        return when (mode) {
            1 -> Pair(UsageEngine.dayStartMillis(day), UsageEngine.dayStartMillis(day.plusDays(1)))
            2 -> Pair(
                UsageEngine.dayStartMillis(month.atDay(1)),
                UsageEngine.dayStartMillis(month.plusMonths(1).atDay(1))
            )
            3 -> {
                val a = if (fromDay.isAfter(toDay)) toDay else fromDay
                val b = if (fromDay.isAfter(toDay)) fromDay else toDay
                Pair(UsageEngine.dayStartMillis(a), UsageEngine.dayStartMillis(b.plusDays(1)))
            }
            else -> Pair(UsageEngine.dayStartMillis(LocalDate.now().minusDays(6)), now + 60_000L)
        }
    }
}

private val RangeSaver = listSaver<RangeState, String>(
    save = { listOf(it.mode.toString(), it.day.toString(), it.month.toString(), it.fromDay.toString(), it.toDay.toString()) },
    restore = { v ->
        RangeState(v[0].toInt()).also {
            it.day = LocalDate.parse(v[1])
            it.month = YearMonth.parse(v[2])
            it.fromDay = LocalDate.parse(v[3])
            it.toDay = LocalDate.parse(v[4])
        }
    },
)

@Composable
private fun rememberRangeState(): RangeState = rememberSaveable(saver = RangeSaver) { RangeState(0) }

/** the day / week / month / custom selector (each card has its own) */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun RangeControls(r: RangeState) {
    var picker by remember { mutableIntStateOf(0) } // 1 = day picker, 2 = range picker
    val today = LocalDate.now()
    val dateFmt = DateTimeFormatter.ofPattern("d MMM yyyy", Lang.locale())
    val monthFmt = DateTimeFormatter.ofPattern("MMMM yyyy", Lang.locale())

    ChoiceChips(
        options = listOf(
            tr("7 days", "7 أيام") to 0,
            tr("Day", "يوم") to 1,
            tr("Month", "شهر") to 2,
            tr("Custom", "مخصص") to 3,
        ),
        selected = r.mode,
        onSelect = { r.mode = it },
    )

    when (r.mode) {
        1 -> NavRow(
            label = r.day.format(dateFmt),
            canNext = r.day.isBefore(today),
            onPrev = { r.day = r.day.minusDays(1) },
            onNext = { r.day = r.day.plusDays(1) },
            onTap = { picker = 1 },
        )
        2 -> NavRow(
            label = r.month.format(monthFmt),
            canNext = r.month.isBefore(YearMonth.now()),
            onPrev = { r.month = r.month.minusMonths(1) },
            onNext = { r.month = r.month.plusMonths(1) },
            onTap = null,
        )
        3 -> OutlinedButton(
            onClick = { picker = 2 },
            modifier = Modifier.fillMaxWidth(),
        ) { Text("${r.fromDay.format(dateFmt)}  \u2013  ${r.toDay.format(dateFmt)}", color = Pal.Text) }
    }

    if (picker == 1) {
        val st = rememberDatePickerState(
            initialSelectedDateMillis = r.day.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
        )
        DatePickerDialog(
            onDismissRequest = { picker = 0 },
            confirmButton = {
                TextButton(onClick = {
                    val ms = st.selectedDateMillis
                    if (ms != null) {
                        val d = fromPickerMillis(ms)
                        r.day = if (d.isAfter(today)) today else d
                    }
                    picker = 0
                }) { Text(tr("OK", "موافق")) }
            },
            dismissButton = { TextButton(onClick = { picker = 0 }) { Text(tr("Cancel", "إلغاء")) } },
        ) { DatePicker(state = st) }
    }
    if (picker == 2) {
        val st = rememberDateRangePickerState(
            initialSelectedStartDateMillis = r.fromDay.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli(),
            initialSelectedEndDateMillis = r.toDay.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli(),
        )
        DatePickerDialog(
            onDismissRequest = { picker = 0 },
            confirmButton = {
                TextButton(onClick = {
                    val a = st.selectedStartDateMillis
                    val b = st.selectedEndDateMillis
                    if (a != null) {
                        val f = fromPickerMillis(a)
                        val e = if (b != null) fromPickerMillis(b) else f
                        r.fromDay = if (f.isAfter(today)) today else f
                        r.toDay = if (e.isAfter(today)) today else e
                    }
                    picker = 0
                }) { Text(tr("OK", "موافق")) }
            },
            dismissButton = { TextButton(onClick = { picker = 0 }) { Text(tr("Cancel", "إلغاء")) } },
        ) { DateRangePicker(state = st, modifier = Modifier.height(500.dp)) }
    }
}

@Composable
private fun AllowUsageAccessNote(ctx: android.content.Context, text: String) {
    Text(text, color = Pal.Muted, fontSize = 13.sp)
    Button(
        onClick = {
            Permissions.all(ctx).firstOrNull { !it.granted && it.title == tr("Usage access", "الوصول إلى الاستخدام") }?.fix?.invoke(ctx)
        },
        colors = ButtonDefaults.buttonColors(containerColor = Pal.Cyan, contentColor = Pal.OnAccent),
    ) { Text(tr("Allow", "السماح")) }
}

private fun buildBars(
    ctx: android.content.Context,
    mode: Int,
    day: LocalDate,
    month: YearMonth,
    fromD: LocalDate,
    toD: LocalDate,
    u: UsageState,
): List<Bar> = when (mode) {
    1 -> Insights.dayBars(ctx, day)
    2 -> Insights.monthBars(ctx, month)
    3 -> {
        val a = if (fromD.isAfter(toD)) toD else fromD
        val b = if (fromD.isAfter(toD)) fromD else toD
        Insights.dayRangeBars(ctx, a, b)
    }
    else -> {
        val days = (u.history + Pair(u.day, u.bytes)).filter { it.first.isNotEmpty() }.takeLast(7)
        days.map { (d, bytes) -> Bar(if (d == u.day) tr("Today", "اليوم") else dayLabel(d), bytes, d) }
    }
}

// ------------------------------------------------------------------ card 1: consumption chart

@Composable
private fun ChartCard(u: UsageState, s: AppSettings, exact: Boolean, tick: Int) {
    val ctx = LocalContext.current
    val r = rememberRangeState()
    var selected by remember { mutableIntStateOf(-1) }
    var bars by remember { mutableStateOf<List<Bar>?>(null) }
    var loading by remember { mutableStateOf(false) }

    val mode = r.mode
    val day = r.day
    val month = r.month
    val fromD = r.fromDay
    val toD = r.toDay
    val needsAccess = mode != 0 && !exact
    val key = listOf(r.key, tick, exact, u.bytes / 20_000_000L, s.language).joinToString("|")
    LaunchedEffect(key) {
        if (needsAccess) {
            bars = null
        } else {
            loading = true
            bars = try {
                withContext(Dispatchers.IO) { buildBars(ctx, mode, day, month, fromD, toD, u) }
            } catch (_: Exception) {
                null
            }
            loading = false
        }
        selected = -1
    }

    SectionCard {
        Text(tr("Usage", "الاستهلاك"), color = Pal.Text, fontWeight = FontWeight.Bold, fontSize = 16.sp, modifier = Modifier.asHeading())
        RangeControls(r)

        if (needsAccess) {
            AllowUsageAccessNote(ctx, tr("Allow Usage access to see other dates.", "اسمح بالوصول إلى الاستخدام لعرض تواريخ أخرى."))
        } else {
            val list = bars
            if (list == null || loading) {
                Text(tr("Loading...", "جارٍ التحميل..."), color = Pal.Muted, fontSize = 13.sp)
            }
            if (list != null) {
                val sel = list.getOrNull(selected)
                Text(
                    if (sel != null) "${sel.detail}  \u2022  ${formatShort(sel.bytes)}"
                    else tr("Total: ", "الإجمالي: ") + formatShort(list.sumOf { it.bytes }),
                    color = Pal.Text, fontWeight = FontWeight.SemiBold, fontSize = 14.sp,
                )
                BarChart(list, s, colorByLimit = mode != 1, selected = selected, onSelect = { selected = if (selected == it) -1 else it })
            }
        }
    }
}

// ------------------------------------------------------------------ card 2: top 5 apps

@Composable
private fun TopAppsCard(exact: Boolean, tick: Int) {
    val ctx = LocalContext.current
    val r = rememberRangeState()
    var apps by remember { mutableStateOf<List<AppUsage>?>(null) }
    var loading by remember { mutableStateOf(false) }

    val bounds = r.bounds()
    val key = listOf(r.key, tick, exact).joinToString("|")
    LaunchedEffect(key) {
        if (!exact) {
            apps = null
        } else {
            loading = true
            apps = try {
                withContext(Dispatchers.IO) { Insights.topApps(ctx, bounds.first, bounds.second) }
            } catch (_: Exception) {
                null
            }
            loading = false
        }
    }

    SectionCard {
        Text(tr("Top 5 apps", "أكثر 5 تطبيقات استهلاكاً"), color = Pal.Text, fontWeight = FontWeight.Bold, fontSize = 16.sp, modifier = Modifier.asHeading())
        RangeControls(r)

        if (!exact) {
            AllowUsageAccessNote(ctx, tr("Allow Usage access to see the top apps.", "اسمح بالوصول إلى الاستخدام لعرض أكثر التطبيقات استهلاكاً."))
        } else {
            val list = apps
            if (list == null || loading) {
                Text(tr("Loading...", "جارٍ التحميل..."), color = Pal.Muted, fontSize = 13.sp)
            } else if (list.isEmpty()) {
                Text(tr("No data for this period.", "لا توجد بيانات لهذه الفترة."), color = Pal.Muted, fontSize = 13.sp)
            } else {
                val top = list.first().bytes.toFloat().coerceAtLeast(1f)
                list.forEach { AppRow(it, it.bytes / top) }
            }
        }
    }
}

@Composable
private fun NavRow(label: String, canNext: Boolean, onPrev: () -> Unit, onNext: () -> Unit, onTap: (() -> Unit)?) {
    val ar = Lang.isArabic()
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        TextButton(
            onClick = onPrev,
            modifier = Modifier.semantics { contentDescription = tr("Previous", "السابق") },
        ) { Text(if (ar) "\u203A" else "\u2039", fontSize = 26.sp, color = Pal.Cyan) }
        Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
            Text(
                label,
                color = Pal.Text,
                fontWeight = FontWeight.SemiBold,
                modifier = if (onTap != null) Modifier.clickable { onTap() }.padding(8.dp) else Modifier.padding(8.dp),
            )
        }
        TextButton(
            onClick = onNext,
            enabled = canNext,
            modifier = Modifier.semantics { contentDescription = tr("Next", "التالي") },
        ) {
            Text(if (ar) "\u2039" else "\u203A", fontSize = 26.sp, color = if (canNext) Pal.Cyan else Pal.Muted)
        }
    }
}

@Composable
private fun BarChart(bars: List<Bar>, s: AppSettings, colorByLimit: Boolean, selected: Int, onSelect: (Int) -> Unit) {
    if (bars.isEmpty()) return
    val many = bars.size > 8
    val labelEvery = when {
        bars.size <= 8 -> 1
        bars.size <= 24 -> 4
        else -> 5
    }
    val peak = max(bars.maxOf { it.bytes }.toDouble(), if (colorByLimit) s.maxMB * 1048576.0 else 1.0)
    Row(
        Modifier
            .fillMaxWidth()
            .height(170.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.Bottom,
    ) {
        bars.forEachIndexed { i, b ->
            val mb = b.bytes / 1048576.0
            val base = if (!colorByLimit) Pal.Cyan else when {
                mb >= s.maxMB -> Pal.Red
                mb >= s.warnMB -> Pal.Amber
                else -> Pal.Cyan
            }
            val color = base.copy(alpha = if (selected < 0 || selected == i) 1f else 0.4f)
            val h = (100f * (b.bytes / peak).toFloat()).dp.coerceAtLeast(2.dp)
            Column(
                Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .clickable(role = Role.Button, onClickLabel = tr("Show details", "عرض التفاصيل")) { onSelect(i) }
                    .semantics(mergeDescendants = true) { contentDescription = "${b.detail}, ${formatShort(b.bytes)}" },
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Bottom,
            ) {
                if (!many) {
                    Text(
                        formatShort(b.bytes),
                        color = Pal.Text, fontSize = 10.sp, fontWeight = FontWeight.SemiBold,
                        maxLines = 1, softWrap = false,
                    )
                    Spacer(Modifier.height(4.dp))
                }
                Box(
                    (if (many) Modifier.fillMaxWidth(0.7f) else Modifier.width(20.dp))
                        .height(h)
                        .clip(RoundedCornerShape(if (many) 3.dp else 6.dp))
                        .background(color)
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    if (i % labelEvery == 0) b.label else " ",
                    color = Pal.Muted, fontSize = if (many) 9.sp else 11.sp, maxLines = 1, softWrap = false,
                )
            }
        }
    }
}

@Composable
private fun AppRow(app: AppUsage, fraction: Float) {
    Row(Modifier.semantics(mergeDescendants = true) {}, verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier
                .size(38.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(Pal.CardAlt),
            contentAlignment = Alignment.Center,
        ) {
            val icon = app.icon
            if (icon != null) {
                Image(bitmap = icon, contentDescription = null, modifier = Modifier.fillMaxSize())
            } else {
                Text(app.label.take(1), color = Pal.Muted, fontWeight = FontWeight.Bold)
            }
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Row {
                Text(app.label, color = Pal.Text, fontWeight = FontWeight.Medium, fontSize = 14.sp, maxLines = 1, modifier = Modifier.weight(1f))
                Spacer(Modifier.width(8.dp))
                Text(formatShort(app.bytes), color = Pal.Muted, fontSize = 13.sp, maxLines = 1)
            }
            Spacer(Modifier.height(4.dp))
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(6.dp)
                    .clip(RoundedCornerShape(3.dp))
                    .background(Pal.Track)
            ) {
                Box(
                    Modifier
                        .fillMaxWidth(fraction.coerceIn(0.02f, 1f))
                        .height(6.dp)
                        .clip(RoundedCornerShape(3.dp))
                        .background(Pal.Cyan)
                )
            }
        }
    }
}

// ------------------------------------------------------------------ limits

@Composable
fun LimitsScreen() {
    val ctx = LocalContext.current
    val s by Store.settings.collectAsState()
    val u by Store.usage.collectAsState()

    // what you type is a draft until you press "Save limits"
    var warnText by remember { mutableStateOf(s.warnMB.toString()) }
    var maxText by remember { mutableStateOf(s.maxMB.toString()) }
    LaunchedEffect(s.warnMB, s.maxMB) {
        warnText = s.warnMB.toString()
        maxText = s.maxMB.toString()
    }

    val w = warnText.toIntOrNull()
    val m = maxText.toIntOrNull()
    val warnErr = if (w == null || w < 1) tr("Enter a number of at least 1", "أدخل رقماً لا يقل عن 1") else null
    val maxErr = when {
        m == null -> tr("Enter a number", "أدخل رقماً")
        w != null && m <= w -> tr("Must be greater than the warning limit", "يجب أن يكون أكبر من حد التحذير")
        m > 1_000_000 -> tr("Too large", "الرقم كبير جداً")
        else -> null
    }
    val valid = warnErr == null && maxErr == null
    val dirty = w != s.warnMB || m != s.maxMB

    Page {
        H1(
            tr("Limits", "الحدود"),
            tr("Daily Wi-Fi data. Type the numbers, then press Save.", "بيانات الواي فاي اليومية. اكتب الأرقام ثم اضغط حفظ.")
        )

        SectionCard {
            LimitEditor(
                label = tr("Warning limit", "حد التحذير"),
                color = Pal.Amber,
                text = warnText,
                error = warnErr,
                onText = { warnText = it.filter(Char::isDigit).take(7) },
                onStep = { d -> warnText = (((warnText.toIntOrNull() ?: s.warnMB) + d).coerceAtLeast(1)).toString() },
            )
            HorizontalDivider(color = Pal.Track)
            LimitEditor(
                label = tr("Maximum limit", "الحد الأقصى"),
                color = Pal.Red,
                text = maxText,
                error = maxErr,
                onText = { maxText = it.filter(Char::isDigit).take(7) },
                onStep = { d -> maxText = (((maxText.toIntOrNull() ?: s.maxMB) + d).coerceAtLeast(2)).toString() },
            )
        }

        SectionCard {
            Text(tr("Quick presets", "إعدادات سريعة"), color = Pal.Text, fontWeight = FontWeight.Bold)
            Row(
                Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                listOf(500 to 1000, 1024 to 2048, 2048 to 3072).forEach { (a, b) ->
                    AssistChip(
                        onClick = { warnText = a.toString(); maxText = b.toString() },
                        label = {
                            Text(
                                "${formatMB(a.toDouble())} / ${formatMB(b.toDouble())}",
                                fontSize = 12.sp, maxLines = 1, softWrap = false,
                            )
                        },
                        colors = AssistChipDefaults.assistChipColors(labelColor = Pal.Text),
                    )
                }
            }
        }

        if (dirty) {
            Text(tr("You have unsaved changes.", "لديك تغييرات غير محفوظة."), color = Pal.Amber, fontSize = 13.sp)
        }
        Button(
            onClick = {
                val nw = w
                val nm = m
                if (nw != null && nm != null) {
                    Store.updateSettings { it.copy(warnMB = nw, maxMB = nm) }
                    toast(ctx, tr("Limits saved", "تم حفظ الحدود"))
                }
            },
            enabled = valid && dirty,
            modifier = Modifier
                .fillMaxWidth()
                .height(52.dp),
            shape = RoundedCornerShape(16.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = Pal.Cyan,
                contentColor = Pal.OnAccent,
                disabledContainerColor = Pal.CardAlt,
                disabledContentColor = Pal.Muted,
            ),
        ) { Text(tr("Save limits", "حفظ الحدود"), fontWeight = FontWeight.Bold, fontSize = 16.sp) }

        if (dirty) {
            TextButton(
                onClick = { warnText = s.warnMB.toString(); maxText = s.maxMB.toString() },
                modifier = Modifier.fillMaxWidth(),
            ) { Text(tr("Discard changes", "تجاهل التغييرات"), color = Pal.Muted) }
        }

        SectionCard {
            Text(tr("Currently active", "المفعّل حالياً"), color = Pal.Muted, fontSize = 13.sp)
            Text(
                tr("Warning at ", "التحذير عند ") + formatMB(s.warnMB.toDouble()) +
                    "  \u2022  " + tr("Limit ", "الحد ") + formatMB(s.maxMB.toDouble()),
                color = Pal.Text, fontWeight = FontWeight.SemiBold,
            )
            Text(tr("Used today: ", "المستخدم اليوم: ") + formatBytes(u.bytes), color = Pal.Muted, fontSize = 13.sp)
        }
    }
}

@Composable
private fun LimitEditor(
    label: String,
    color: Color,
    text: String,
    error: String?,
    onText: (String) -> Unit,
    onStep: (Int) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(label, color = color, fontWeight = FontWeight.Bold, fontSize = 15.sp)
        Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(
                onClick = { onStep(-50) },
                modifier = Modifier.size(56.dp).semantics { contentDescription = tr("Decrease by 50 MB", "إنقاص 50 ميجابايت") },
                contentPadding = PaddingValues(0.dp),
                shape = RoundedCornerShape(14.dp),
            ) { Text("\u2212", fontSize = 24.sp, color = Pal.Text) }

            OutlinedTextField(
                value = text,
                onValueChange = onText,
                modifier = Modifier.weight(1f),
                singleLine = true,
                isError = error != null,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                suffix = { Text("MB", color = Pal.Muted) },
                supportingText = {
                    val n = text.toIntOrNull()
                    Text(error ?: if (n != null) "\u2248 ${formatMB(n.toDouble())}" else "")
                },
                shape = RoundedCornerShape(14.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedTextColor = Pal.Text,
                    unfocusedTextColor = Pal.Text,
                    focusedBorderColor = color,
                    unfocusedBorderColor = Pal.Track,
                    cursorColor = color,
                ),
            )

            OutlinedButton(
                onClick = { onStep(50) },
                modifier = Modifier.size(56.dp).semantics { contentDescription = tr("Increase by 50 MB", "زيادة 50 ميجابايت") },
                contentPadding = PaddingValues(0.dp),
                shape = RoundedCornerShape(14.dp),
            ) { Text("+", fontSize = 24.sp, color = Pal.Text) }
        }
    }
}
