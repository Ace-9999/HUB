package dev.personalhub.app

import android.Manifest
import android.content.Intent
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.foundation.background
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.compose.currentStateAsState
import dev.personalhub.app.signals.Place
import dev.personalhub.app.signals.StepHistory
import dev.personalhub.app.signals.StepLog
import dev.personalhub.app.signals.Steps
import dev.personalhub.app.signals.Sun
import dev.personalhub.app.signals.formatDistance
import dev.personalhub.college.api.CalendarKind
import dev.personalhub.college.api.noClassesOn
import dev.personalhub.design.*
import dev.personalhub.feature.college.CollegeViewModel
import dev.personalhub.feature.focus.FocusViewModel
import dev.personalhub.feature.focus.UsageViewModel
import dev.personalhub.feature.focus.format
import dev.personalhub.focus.api.SectionKind
import dev.personalhub.focus.api.agenda
import dev.personalhub.focus.api.goalMet
import dev.personalhub.usage.api.Surface
import dev.personalhub.usage.api.formatDuration
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Duration
import java.time.LocalDate
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Small emoji stat tile for the Today glance grid: plain surface, bold value (calm, like the workout history boxes). [color] is unused. */
@Composable private fun Glance(emoji: String, value: String, label: String, @Suppress("UNUSED_PARAMETER") color: Color, modifier: Modifier, onClick: () -> Unit) {
    HubSurface(modifier, color = Hub.colors.surface, radius = 16.dp, shadow = 3.dp, onClick = onClick, onClickLabel = label) {
        Column(Modifier.fillMaxSize().padding(vertical = 12.dp, horizontal = 8.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(2.dp, Alignment.CenterVertically)) {
            Text(emoji, style = MaterialTheme.typography.headlineMedium)
            Text(value, style = MaterialTheme.typography.headlineSmall, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold, color = Hub.colors.ink, maxLines = 1, softWrap = false)
            Text(label, style = MaterialTheme.typography.labelSmall, color = Hub.colors.inkSoft, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
        }
    }
}

@Composable fun TodayGlance(app: PersonalHubApplication, focus: FocusViewModel, college: CollegeViewModel, usage: UsageViewModel,
    openCollege: () -> Unit, openTasks: () -> Unit, openUsage: () -> Unit, openSettings: () -> Unit) {
    val f by focus.state.collectAsStateWithLifecycle()
    val c by college.state.collectAsStateWithLifecycle()
    val u by usage.state.collectAsStateWithLifecycle()
    val today = f.today
    val holiday = c.snapshot.calendarOn(today).any { it.kind == CalendarKind.HOLIDAY }
    val classes = if (c.snapshot.noClassesOn(today)) 0 else c.snapshot.meetingsOn(today.dayOfWeek).size
    val tasksLeft = agenda(f.snapshot, today).filter { it.kind == SectionKind.OVERDUE || it.kind == SectionKind.TODAY }.sumOf { it.items.size }
    val screen = u.today?.time() ?: Duration.ZERO
    // Steps on the left; classes, tasks and scrolling stacked on the right. The steps bars stretch to match.
    Row(Modifier.height(340.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Column(Modifier.weight(2f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            StepsTile(app, Modifier.fillMaxWidth().weight(1f), openSettings)
            AttendanceTile(c.snapshot.attendance, Modifier.fillMaxWidth().height(68.dp), openCollege)
        }
        Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Glance(if (holiday) "🎉" else "📚", if (holiday) "Off" else "$classes", if (holiday) "holiday" else "classes", Hub.colors.cyan, Modifier.fillMaxWidth().weight(1f), openCollege)
            Glance(if (tasksLeft == 0) "✅" else "📝", "$tasksLeft", "tasks left", Hub.colors.lime, Modifier.fillMaxWidth().weight(1f), openTasks)
            Glance("📱", short(screen), "scrolling today", Hub.colors.lavender, Modifier.fillMaxWidth().weight(1f), openUsage)
        }
    }
}

/** Steps today inside a ring that fills toward the daily goal (set in Settings), with distance walked underneath. */
@Composable private fun StepsTile(app: PersonalHubApplication, modifier: Modifier, openSettings: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val hasSensor = remember { Steps.available(context) }
    var granted by remember { mutableStateOf(Steps.granted(context)) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok -> granted = ok; if (ok) Steps.schedule(context) }
    val goal by app.settings.stepGoal.collectAsStateWithLifecycle(SettingsStore.DEFAULT_STEP_GOAL)
    val stride by app.settings.strideCm.collectAsStateWithLifecycle(SettingsStore.DEFAULT_STRIDE_CM)
    val saved by remember { Steps.log(context) }.collectAsStateWithLifecycle(null)
    var live by remember { mutableStateOf<Long?>(null) }
    val today = LocalDate.now()
    if (granted && hasSensor) DisposableEffect(Unit) {
        val sm = context.getSystemService(SensorManager::class.java)
        var savedAt = 0L
        val listener = object : SensorEventListener {
            override fun onSensorChanged(e: SensorEvent) {
                val v = e.values[0].toLong(); live = v
                // Persist at most every 30 s while walking; the 15-minute sampler covers the rest.
                if (System.currentTimeMillis() - savedAt > 30_000) { savedAt = System.currentTimeMillis(); scope.launch { Steps.record(context, v, LocalDate.now()) } }
            }
            override fun onAccuracyChanged(s: Sensor?, a: Int) {}
        }
        sm.registerListener(listener, sm.getDefaultSensor(Sensor.TYPE_STEP_COUNTER), SensorManager.SENSOR_DELAY_NORMAL)
        onDispose { sm.unregisterListener(listener); live?.let { v -> app.scope.launch { Steps.record(context, v, LocalDate.now()) } } }
    }
    val history by remember { Steps.history(context) }.collectAsStateWithLifecycle(emptyMap())
    val steps = live?.let { StepLog.of(saved, it, today).steps } ?: saved?.takeIf { it.day == today }?.steps ?: 0L
    val ready = granted && hasSensor
    val week = StepHistory.week(history, today, if (ready) steps else 0)
    val cardInk = Color.White
    HubSurface(modifier, color = StepCard, radius = 24.dp, shadow = 3.dp, onClickLabel = if (ready) "Step goal settings" else "Allow step counting",
        onClick = { if (ready) openSettings() else if (hasSensor) ask.launch(Manifest.permission.ACTIVITY_RECOGNITION) }) {
        Column(Modifier.fillMaxSize().padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(Modifier.height(96.dp).padding(start = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f).fillMaxHeight().padding(vertical = 4.dp), verticalArrangement = Arrangement.SpaceBetween) {
                    Text("Steps", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Medium, color = cardInk)
                    Column {
                        Text(when { !hasSensor -> "no sensor"; !granted -> "tap to count"; else -> "%,d".format(goal) },
                            style = MaterialTheme.typography.titleSmall, color = StepMuted, maxLines = 1)
                        Text(if (ready) "%,d".format(steps) else "–", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold,
                            color = cardInk, maxLines = 1, softWrap = false)
                        Text("📍 ${formatDistance(if (ready) steps else 0, stride)}", style = MaterialTheme.typography.labelMedium, color = StepMuted, maxLines = 1, softWrap = false)
                    }
                }
                Box(Modifier.size(92.dp), contentAlignment = Alignment.Center) {
                    StepRing(if (goal > 0) steps / goal.toFloat() else 0f, Modifier.fillMaxSize())
                    androidx.compose.material3.Icon(HubIcons.Walk, null, Modifier.size(28.dp), tint = cardInk)
                }
            }
            StepWeek(week, today, goal, Modifier.weight(1f))
        }
    }
}

/** Overall attendance across all courses (attended / total), with a bar in the steps accent. */
@Composable private fun AttendanceTile(records: List<dev.personalhub.college.api.AttendanceRecord>, modifier: Modifier, onClick: () -> Unit) {
    val total = records.sumOf { it.total }
    val pct = if (total == 0) null else records.sumOf { it.attended } * 100.0 / total
    val f by animateFloatAsState(((pct ?: 0.0) / 100).toFloat().coerceIn(0f, 1f), tween(600), label = "att")
    HubSurface(modifier, color = StepCard, radius = 24.dp, shadow = 3.dp, onClick = onClick, onClickLabel = "Open attendance") {
        Column(Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterVertically)) {
            Row(verticalAlignment = Alignment.Bottom) {
                Text("Attendance", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Medium, color = Color.White, modifier = Modifier.weight(1f))
                Text(pct?.let { "%.1f%%".format(Locale.US, it) } ?: "–", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, color = Color.White, maxLines = 1)
            }
            Box(Modifier.fillMaxWidth().height(10.dp).clip(androidx.compose.foundation.shape.RoundedCornerShape(50)).drawBehind { hatch(5.dp.toPx()) }) {
                Box(Modifier.fillMaxHeight().fillMaxWidth(f).background(StepAccent, androidx.compose.foundation.shape.RoundedCornerShape(50)))
            }
        }
    }
}

private val StepCard = Color(0xFF141414)
private val StepPanel = Color(0xFF242424)
private val StepAccent = Color(0xFF5560FF)
private val StepMuted = Color(0xFF8C8C8C)
private val StepHatch = Color(0xFF4A4A4A)

/** Steep "/" hatching across the whole draw area, used for the unfilled part of the ring and the bars. */
private fun androidx.compose.ui.graphics.drawscope.DrawScope.hatch(gap: Float = 7.dp.toPx()) {
    val lean = size.height * 0.36f
    var x = -lean
    while (x < size.width + lean) { drawLine(StepHatch, Offset(x, size.height), Offset(x + lean, 0f), 1.dp.toPx()); x += gap }
}

/** Thick orange arc from 12 o'clock toward the goal over a hatched track. */
@Composable private fun StepRing(fraction: Float, modifier: Modifier) {
    val f by animateFloatAsState(fraction.coerceIn(0f, 1f), tween(600), label = "steps")
    Canvas(modifier) {
        val w = 13.dp.toPx()
        val track = androidx.compose.ui.graphics.Path().apply {
            fillType = androidx.compose.ui.graphics.PathFillType.EvenOdd
            addOval(androidx.compose.ui.geometry.Rect(Offset.Zero, size))
            addOval(androidx.compose.ui.geometry.Rect(Offset(w, w), Size(size.width - w * 2, size.height - w * 2)))
        }
        clipPath(track) { hatch(5.dp.toPx()) }
        if (f > 0f) drawArc(StepAccent, -90f, 360f * f, false, Offset(w / 2, w / 2), Size(size.width - w, size.height - w), style = Stroke(w, cap = StrokeCap.Round))
    }
}

/** "Progress" panel: Monday to Sunday bars filled toward the goal, with the week's average share of the goal. */
@Composable private fun StepWeek(week: List<Pair<LocalDate, Long>>, today: LocalDate, goal: Int, modifier: Modifier = Modifier) {
    HubSurface(modifier.fillMaxWidth(), color = StepPanel, radius = 18.dp, shadow = 0.dp, stroke = 0.dp) {
        Column(Modifier.fillMaxSize().padding(horizontal = 10.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Progress", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Medium, color = Color.White, modifier = Modifier.weight(1f))
                Text("${StepHistory.weekPercent(week, today, goal)}%", style = MaterialTheme.typography.titleSmall, color = StepMuted)
            }
            Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                week.forEach { (day, n) ->
                    Column(Modifier.weight(1f).fillMaxHeight(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(day.dayOfWeek.getDisplayName(java.time.format.TextStyle.SHORT, Locale.ENGLISH), fontSize = 10.sp,
                            color = StepMuted, maxLines = 1, softWrap = false)
                        val frac = if (goal > 0) (n / goal.toFloat()).coerceIn(0f, 1f) else 0f
                        Box(Modifier.fillMaxWidth(0.6f).weight(1f).heightIn(min = 12.dp).clip(androidx.compose.foundation.shape.RoundedCornerShape(5.dp))
                            .drawBehind { hatch(5.dp.toPx()) }, contentAlignment = Alignment.BottomCenter) {
                            if (n > 0) Box(Modifier.fillMaxWidth().fillMaxHeight(frac.coerceAtLeast(0.06f)).background(StepAccent, androidx.compose.foundation.shape.RoundedCornerShape(5.dp)))
                            else Box(Modifier.fillMaxWidth().height(3.dp).background(StepMuted.copy(alpha = 0.6f)))
                        }
                        Text(if (n > 0) "%,d".format(n) else "0", fontSize = 10.sp, fontWeight = if (n > 0) FontWeight.Bold else FontWeight.Normal,
                            color = if (n > 0) Color.White else StepMuted, maxLines = 1, softWrap = false)
                    }
                }
            }
        }
    }
}

/** "Sunrise at 6:17" before dawn, "Sunset at 17:41" during the day; worked out offline from the saved approximate place. */
@Composable fun SunLine() {
    val context = LocalContext.current
    var granted by remember { mutableStateOf(Place.granted(context)) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok -> granted = ok }
    val place by remember { Place.saved(context) }.collectAsStateWithLifecycle(null)
    LaunchedEffect(granted) { if (granted) withContext(Dispatchers.IO) { Place.refresh(context) } }
    var now by remember { mutableStateOf(ZonedDateTime.now()) }
    LaunchedEffect(Unit) { while (true) { delay(60_000); now = ZonedDateTime.now() } }
    val p = place
    if (p == null) {
        if (!granted) Text("🌅 Tap to show sunrise & sunset", style = MaterialTheme.typography.titleMedium, color = Hub.colors.inkSoft,
            modifier = Modifier.clickable(onClickLabel = "Allow approximate location") { ask.launch(Manifest.permission.ACCESS_COARSE_LOCATION) })
        return
    }
    val e = Sun.next(now, p.first, p.second) ?: return
    val fmt = DateTimeFormatter.ofPattern(if (android.text.format.DateFormat.is24HourFormat(context)) "HH:mm" else "h:mm a", Locale.ENGLISH)
    val at = e.at.atZone(now.zone).format(fmt)
    Text(if (e.sunrise) "🌅 Sunrise at $at" else "🌇 Sunset at $at", style = MaterialTheme.typography.titleMedium, color = Hub.colors.ink)
}

/** Tile-sized duration: "45s", "12m", "1h 28m" (no seconds once past a minute). */
private fun short(d: Duration): String = when {
    d.toMinutes() < 1 -> "${d.seconds}s"
    d.toHours() < 1 -> "${d.toMinutes()}m"
    else -> "${d.toHours()}h ${d.toMinutes() % 60}m"
}

/** Quick habit chips: tap to open Habits; shows today's value or "–" (private habits stay hidden). */
@Composable fun HabitsTodayCard(focus: FocusViewModel, onOpen: () -> Unit) {
    val f by focus.state.collectAsStateWithLifecycle()
    val habits = f.snapshot.habits
    if (habits.isEmpty()) return
    HubCard("💧 Habits today", onClick = onOpen, trailing = { Pill("${habits.count { h -> f.snapshot.habitEntries.any { it.habitId == h.id && it.day == f.today } }}/${habits.size}", Hub.colors.mint) }) {
        Row(Modifier.horizontalScrollRow(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            habits.take(8).forEach { h ->
                val e = f.snapshot.habitEntries.firstOrNull { it.habitId == h.id && it.day == f.today }
                val met = goalMet(h, e)
                Pill(if (h.sensitive) "🔒 Private" else "${h.label} · ${e?.let { h.unit.format(it.value) } ?: "–"}",
                    when (met) { true -> Hub.colors.mint; false -> Hub.colors.apricot; null -> Hub.colors.surface })
            }
        }
    }
}

@Composable private fun Modifier.horizontalScrollRow() = this.horizontalScroll(androidx.compose.foundation.rememberScrollState())

/** Screen-time widget: reels and feed minutes against the active limits. */
@Composable fun ScreenTimeCard(usage: UsageViewModel, onOpen: () -> Unit) {
    val u by usage.state.collectAsStateWithLifecycle()
    if (!u.settings.tracking) return
    val day = u.today ?: return
    val rules = dev.personalhub.usage.api.activeRules(u.rules, u.settings).filter { it.target == null }
    HubCard("📱 Screen time", onClick = onOpen, trailing = { Pill(formatDuration(day.time()), Hub.colors.lavender) }) {
        listOf(Surface.VIDEO to "🎬 Reels", Surface.TEXT_FEED to "📰 Feeds").forEach { (s, label) ->
            val used = day.time(s)
            val limit = rules.firstOrNull { it.surface == s }?.dailyMinutes
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(label, style = MaterialTheme.typography.bodyMedium, color = Hub.colors.ink, modifier = Modifier.width(132.dp))
                HubBar(if (limit == null || limit == 0) (if (used > Duration.ZERO) 1f else 0f).coerceAtMost(if (limit == null) 0.3f else 1f) else used.seconds / (limit * 60f),
                    Modifier.weight(1f), color = if (limit != null && used.seconds >= limit * 60L) Hub.colors.peach else Hub.colors.mint)
                Text(" ${formatDuration(used)}${limit?.let { " / ${it}m" } ?: ""}", style = MaterialTheme.typography.labelMedium, color = Hub.colors.ink)
            }
        }
    }
}
