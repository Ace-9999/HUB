package dev.personalhub.feature.college

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.personalhub.college.api.*
import dev.personalhub.design.*
import java.time.*
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle as NameStyle
import java.util.Locale

/** Short portal syncs that read one page only. */
enum class PartialSync { MARKS, BIOMETRIC }

enum class CollegePage(val title: String) { OVERVIEW("College"), TIMETABLE("Schedule"), ATTENDANCE("Attendance"), CALENDAR("Calendar"), MARKS("Marks"), CGPA("CGPA"), EXAMS("Exams"), HISTORY("Grade History") }

private val timeFmt = DateTimeFormatter.ofPattern("h:mm a")
private val clockFmt = DateTimeFormatter.ofPattern("H:mm")
private val syncFmt = DateTimeFormatter.ofPattern("d MMM, h:mm a")
private val palette @Composable get() = listOf(Hub.colors.lime, Hub.colors.mint, Hub.colors.cyan, Hub.colors.peach, Hub.colors.apricot, Hub.colors.lavender)
@Composable private fun courseColor(s: CollegeSnapshot, code: String): Color {
    val codes = s.courses.map { it.code }.plus(s.meetings.map { it.courseCode }).distinct()
    return palette[(codes.indexOf(code).coerceAtLeast(0)) % palette.size]
}
private fun duskColor(s: CollegeSnapshot, code: String): Color {
    val codes = s.courses.map { it.code }.plus(s.meetings.map { it.courseCode }).distinct()
    return Dusk.courseColors[codes.indexOf(code).coerceAtLeast(0) % Dusk.courseColors.size]
}
private fun lower(t: LocalTime) = t.format(timeFmt).lowercase()
private fun shortCode(code: String) = code.drop(4).take(3).ifBlank { code.take(3) }
private fun isLab(type: String) = componentOf(type) == "LAB"

/**
 * The College tab in the Dusk style: a navy page whose sky scrolls with the content, a slim top bar and the selected page.
 * [actions] fill the overview's top bar (bell, settings). [scroll] is the tab's own scroll state.
 */
@Composable fun CollegeScreen(vm: CollegeViewModel, page: CollegePage, onPage: (CollegePage) -> Unit, onConnect: (String?, Boolean) -> Unit,
    onPartial: (PartialSync, String?) -> Unit, scroll: ScrollState, actions: @Composable RowScope.() -> Unit = {}) {
    val ui by vm.state.collectAsStateWithLifecycle()
    var week by rememberSaveable { mutableStateOf(false) }
    var last by rememberSaveable { mutableStateOf(page) }
    LaunchedEffect(page) { if (page != last) { scroll.scrollTo(0); last = page } }
    val mode = when {
        page == CollegePage.OVERVIEW -> SkyMode.HOME
        page == CollegePage.CALENDAR || page == CollegePage.CGPA || (page == CollegePage.TIMETABLE && week) -> SkyMode.SHORT
        else -> SkyMode.COMPACT
    }
    val skyScale by animateFloatAsState(mode.scale, tween(320, easing = FastOutSlowInEasing), label = "sky")
    val density = LocalDensity.current
    val top = WindowInsets.statusBars.getTop(density)
    Box(Modifier.fillMaxSize().background(Dusk.bg)) {
        Column(Modifier.fillMaxSize().verticalScroll(scroll)
            .drawBehind { drawSky(size.width, 355.dp.toPx() * skyScale * (size.width / 370.dp.toPx()).coerceIn(0.9f, 1.25f) + top) }
            .statusBarsPadding().navigationBarsPadding().padding(horizontal = 21.dp).padding(bottom = 118.dp)) {
            DuskTopBar(page, onPage, actions)
            AnimatedContent(page, transitionSpec = { duskTransition(initialState == CollegePage.OVERVIEW) }, label = "college") { p ->
                Column(Modifier.fillMaxWidth()) {
                    when {
                        !ui.loaded -> Spacer(Modifier.height(200.dp))
                        !ui.snapshot.connected && p != CollegePage.CALENDAR -> ConnectCard(onConnect)
                        else -> when (p) {
                            CollegePage.OVERVIEW -> Overview(vm, ui, onPage, onConnect)
                            CollegePage.TIMETABLE -> Timetable(ui.snapshot, vm, week) { week = it }
                            CollegePage.ATTENDANCE -> Attendance(vm, ui) { onPartial(PartialSync.BIOMETRIC, null) }
                            CollegePage.CALENDAR -> AcademicCalendar(ui.snapshot, vm)
                            CollegePage.MARKS -> Marks(ui.snapshot, vm) { onPartial(PartialSync.MARKS, it) }
                            CollegePage.EXAMS -> Exams(ui.snapshot, vm)
                            CollegePage.HISTORY -> GradeHistory(ui.snapshot)
                            CollegePage.CGPA -> Cgpa(vm, ui)
                        }
                    }
                }
            }
        }
    }
}

private fun duskTransition(forward: Boolean): ContentTransform {
    val dir = if (forward) 1 else -1
    return (fadeIn(tween(200, 40)) + slideInHorizontally(tween(260, easing = FastOutSlowInEasing)) { it / 6 * dir }) togetherWith
        (fadeOut(tween(120)) + slideOutHorizontally(tween(260, easing = FastOutSlowInEasing)) { -it / 10 * dir })
}

@Composable private fun DuskTopBar(page: CollegePage, onPage: (CollegePage) -> Unit, actions: @Composable RowScope.() -> Unit) {
    Row(Modifier.fillMaxWidth().height(54.dp), verticalAlignment = Alignment.CenterVertically) {
        if (page != CollegePage.OVERVIEW) {
            Box(Modifier.size(36.dp).clip(CircleShape).clickable(role = Role.Button, onClickLabel = "College overview") { onPage(CollegePage.OVERVIEW) }, contentAlignment = Alignment.CenterStart) {
                Icon(DuskGlyphs.Back, "Back", tint = Dusk.fg, modifier = Modifier.size(24.dp))
            }
        }
        Text(page.title, style = duskText(20.sp, FontWeight.SemiBold, spacing = (-0.7).sp), modifier = Modifier.weight(1f), maxLines = 1)
        if (page == CollegePage.OVERVIEW) Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically, content = actions)
        else DuskIconButton(DuskGlyphs.Home, "All pages") { onPage(CollegePage.OVERVIEW) }
    }
}

@Composable private fun ConnectCard(onConnect: (String?, Boolean) -> Unit) {
    DuskHero("VTOP · Chennai", "Connect your college account", mode = SkyMode.HOME)
    DuskFine("Sign in once with your VTOP username and password. HUB keeps them encrypted on this phone and uses them only to sign in to the official portal when you sync.")
    DuskCall("Connect VTOP") { onConnect(null, true) }
    DuskFine("Timetable, attendance, marks and grade history are saved on this device for offline use.", center = true)
}

// ---------------------------------------------------------------- Overview
@Composable private fun Overview(vm: CollegeViewModel, ui: CollegeUi, onPage: (CollegePage) -> Unit, onConnect: (String?, Boolean) -> Unit) {
    val s = ui.snapshot
    var now by remember { mutableStateOf(LocalDateTime.now(vm.time.clock.withZone(vm.time.zone))) }
    LaunchedEffect(Unit) { while (true) { kotlinx.coroutines.delay(30_000); now = LocalDateTime.now(vm.time.clock.withZone(vm.time.zone)) } }
    OverviewHero(vm, s, now, onPage)
    Column(Modifier.fillMaxWidth().padding(top = 5.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        AttendanceWidget(ui) { onPage(CollegePage.ATTENDANCE) }
        Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            ScheduleWidget(s, now.toLocalDate(), Modifier.weight(1f)) { onPage(CollegePage.TIMETABLE) }
            CalendarWidget(s, now.toLocalDate(), Modifier.weight(1f)) { onPage(CollegePage.CALENDAR) }
        }
        val sum = s.summary
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            StatWidget(DuskGlyphs.Cgpa, "CGPA", sum?.cgpa?.let { "%.2f".format(it) }, "/ 10", null, odd = true, Modifier.weight(1f)) { onPage(CollegePage.CGPA) }
            StatWidget(DuskGlyphs.History, "Grade history", sum?.creditsEarned?.let(::trim), "credits", if (sum?.creditsEarned == null) "${s.results.size} semesters" else null, odd = false, Modifier.weight(1f)) { onPage(CollegePage.HISTORY) }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            val scored = s.marks.count { it.scored != null }
            StatWidget(DuskGlyphs.Marks, "Marks", if (scored > 0) "$scored" else null, "scores", if (scored == 0) "Awaiting results" else null, odd = true, Modifier.weight(1f)) { onPage(CollegePage.MARKS) }
            val next = nextExam(s, now, 120)
            StatWidget(DuskGlyphs.Exams, "Exams", null, null, next?.date?.let { "Next · ${it.format(DateTimeFormatter.ofPattern("EEE d MMM"))}" } ?: if (s.exams.isEmpty()) "No dates yet" else "All done", odd = false, Modifier.weight(1f)) { onPage(CollegePage.EXAMS) }
        }
        SyncCard(vm, s, onConnect)
    }
}

@Composable private fun OverviewHero(vm: CollegeViewModel, s: CollegeSnapshot, now: LocalDateTime, onPage: (CollegePage) -> Unit) {
    fun chipFor(n: NextClass): String {
        val m = n.meeting
        return listOfNotNull(m.venue, m.slot.takeIf { it.isNotBlank() }, "${Duration.between(m.start, m.end).toMinutes()} min").joinToString("  ·  ") + "  →"
    }
    fun whenLabel(n: NextClass): String {
        val d = n.at.toLocalDate()
        val day = when (d) { now.toLocalDate() -> "Today"; now.toLocalDate().plusDays(1) -> "Tomorrow"; else -> d.dayOfWeek.getDisplayName(NameStyle.FULL, Locale.getDefault()) }
        return "$day · ${lower(n.meeting.start)}"
    }
    val nextAny = vm.nextClass(s)
    val later = nextAny?.let { "Next: ${it.at.dayOfWeek.getDisplayName(NameStyle.SHORT, Locale.getDefault())} ${lower(it.meeting.start)} · ${shortTitle(it.course?.title ?: it.meeting.courseCode)}  →" }
    val toSchedule = { onPage(CollegePage.TIMETABLE) }
    when (val st = dayStatus(s, now)) {
        is DayStatus.Next -> DuskHero(whenLabel(st.next), st.next.course?.title ?: st.next.meeting.courseCode, chipFor(st.next), SkyMode.HOME, toSchedule)
        is DayStatus.Holiday -> DuskHero("Today", "Holiday", st.label ?: later, SkyMode.HOME) { onPage(CollegePage.CALENDAR) }
        is DayStatus.ExamDay -> DuskHero("Today", "Exam day", (st.label ?: "See your papers") + "  →", SkyMode.HOME) { onPage(CollegePage.EXAMS) }
        is DayStatus.NoClasses -> DuskHero(now.format(DateTimeFormatter.ofPattern("EEEE · d MMM")), "No classes today", later, SkyMode.HOME, toSchedule)
        is DayStatus.DoneToday -> DuskHero("Today", "Classes done for today", later, SkyMode.HOME, toSchedule)
        is DayStatus.TomorrowOff -> DuskHero("Tomorrow", when { st.exam -> "Exam tomorrow"; st.holiday -> "Holiday tomorrow"; else -> "No classes tomorrow" },
            st.label ?: later, SkyMode.HOME) { onPage(if (st.exam) CollegePage.EXAMS else CollegePage.CALENDAR) }
    }
}

private fun shortTitle(t: String) = if (t.length <= 22) t else t.take(21).trimEnd() + "…"

@Composable private fun WidgetHead(icon: ImageVector, label: String, ink: Color) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
        Icon(icon, null, tint = ink, modifier = Modifier.size(17.dp))
        Text(label, style = duskText(14.sp, FontWeight.SemiBold, spacing = (-0.35).sp), modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
        Icon(DuskGlyphs.Chevron, null, tint = Color(0xAADEECFC), modifier = Modifier.size(14.dp))
    }
}

@Composable private fun Widget(tint: Color, modifier: Modifier, label: String, onClick: () -> Unit, base: Color = Color(0xCA18283D), content: @Composable ColumnScope.() -> Unit) {
    Column(modifier.duskWidget(tint, base).clickable(role = Role.Button, onClickLabel = "Open $label", onClick = onClick).padding(14.dp),
        verticalArrangement = Arrangement.SpaceBetween, content = content)
}

@Composable private fun AttendanceWidget(ui: CollegeUi, onClick: () -> Unit) {
    val rows = ui.snapshot.attendance
    val attended = rows.sumOf { it.attended }; val total = rows.sumOf { it.total }
    val pct = if (total == 0) null else attended * 100.0 / total
    val low = rows.count { (it.percent ?: 100.0) < ui.target }
    Widget(Color(0x2ED98790), Modifier.fillMaxWidth(), "Attendance", onClick, base = Color(0xBF263349)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(13.dp)) {
            Box(Modifier.size(80.dp), contentAlignment = Alignment.Center) {
                val target = ui.target
                Canvas(Modifier.fillMaxSize()) {
                    val w = 7.dp.toPx(); val inset = w / 2 + 2.dp.toPx()
                    val arcSize = androidx.compose.ui.geometry.Size(size.width - inset * 2, size.height - inset * 2)
                    drawArc(Color(0x20FFFFFF), 0f, 360f, false, Offset(inset, inset), arcSize, style = Stroke(w))
                    drawArc(Brush.linearGradient(listOf(Color(0xFFFFBE92), Color(0xFFEE9EAE))), -90f, ((pct ?: 0.0) * 3.6).toFloat(), false, Offset(inset, inset), arcSize, style = Stroke(w, cap = StrokeCap.Round))
                    val a = Math.toRadians(target * 3.6 - 90).toFloat(); val c = Offset(size.width / 2, size.height / 2); val r = arcSize.width / 2
                    drawLine(Color.White, c + Offset(kotlin.math.cos(a), kotlin.math.sin(a)) * (r - w * 0.8f), c + Offset(kotlin.math.cos(a), kotlin.math.sin(a)) * (r + w * 0.8f), 2.dp.toPx())
                }
                Text(pct?.let { "%.1f%%".format(it) } ?: "—", style = duskText(17.sp, FontWeight.Bold, spacing = (-0.7).sp))
            }
            Column(Modifier.weight(1f)) {
                WidgetHead(DuskGlyphs.Attendance, "Attendance", Color(0xFFFFBC9C))
                Text(when { rows.isEmpty() -> "No attendance yet"; low == 0 -> "All on ${ui.target}% target"; low == 1 -> "1 course below ${ui.target}%"; else -> "$low courses below ${ui.target}%" },
                    style = duskText(19.sp, FontWeight.Bold, spacing = (-0.6).sp), modifier = Modifier.padding(top = 6.dp, bottom = 2.dp))
                Text(if (low > 0) "See classes needed to catch up" else "See how many you can miss", style = duskText(12.sp, color = Color(0xFFC2D1E2)))
            }
        }
    }
}

/** The day whose classes the schedule widget previews: today, else the next day with classes. */
private fun previewDay(s: CollegeSnapshot, today: LocalDate): LocalDate? =
    (0L..7L).map { today.plusDays(it) }.firstOrNull { !s.noClassesOn(it) && s.meetingsOn(it.dayOfWeek).isNotEmpty() }

@Composable private fun ScheduleWidget(s: CollegeSnapshot, today: LocalDate, modifier: Modifier, onClick: () -> Unit) {
    val day = previewDay(s, today)
    val list = day?.let { s.meetingsOn(it.dayOfWeek) }.orEmpty()
    Widget(Color(0x2E5BABC5), modifier.heightIn(min = 150.dp).fillMaxHeight(), "Schedule", onClick) {
        WidgetHead(DuskGlyphs.Schedule, "Schedule", Color(0xFFAFEAF5))
        val longest = list.maxOfOrNull { Duration.between(it.start, it.end).toMinutes() } ?: 1L
        Row(Modifier.fillMaxWidth().height(42.dp).padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.Bottom) {
            list.take(8).forEach { m ->
                val f = (Duration.between(m.start, m.end).toMinutes().toFloat() / longest).coerceIn(0.45f, 1f)
                Box(Modifier.weight(1f).fillMaxHeight(f).clip(RoundedCornerShape(5.dp)).background(duskColor(s, m.courseCode)))
            }
        }
        Column(Modifier.padding(top = 6.dp)) {
            Text(if (list.isEmpty()) "No classes" else "${list.size} ${if (list.size == 1) "class" else "classes"}", style = duskText(22.sp, FontWeight.Bold, spacing = (-0.9).sp))
            Text(day?.let { d -> "${if (d == today) "Today" else d.dayOfWeek.getDisplayName(NameStyle.SHORT, Locale.getDefault())} · ${list.first().start.format(clockFmt)} – ${list.maxOf { it.end }.format(clockFmt)}" } ?: "This week",
                style = duskText(12.sp, color = Color(0xFFC2D1E2)), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable private fun CalendarWidget(s: CollegeSnapshot, today: LocalDate, modifier: Modifier, onClick: () -> Unit) {
    val monday = today.minusDays((today.dayOfWeek.value - 1).toLong())
    Widget(Color(0x38B593FF), modifier.heightIn(min = 150.dp).fillMaxHeight(), "Calendar", onClick) {
        WidgetHead(DuskGlyphs.Calendar, "Calendar", Color(0xFFD7C1FF))
        Text(today.month.getDisplayName(NameStyle.FULL, Locale.getDefault()), style = duskText(22.sp, FontWeight.Bold, spacing = (-0.9).sp), modifier = Modifier.padding(top = 6.dp))
        Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Row { "MTWTFSS".forEach { Text("$it", style = duskText(10.sp, color = Color(0xFFBEBAD8)), textAlign = TextAlign.Center, modifier = Modifier.weight(1f)) } }
            Row {
                (0L..6L).map { monday.plusDays(it) }.forEach { d ->
                    val on = d == today
                    Text("${d.dayOfMonth}", style = duskText(11.sp, if (on) FontWeight.Bold else FontWeight.Normal, if (on) Color(0xFF241B38) else Color(0xFFF6F3FF)), textAlign = TextAlign.Center,
                        modifier = Modifier.weight(1f).clip(RoundedCornerShape(8.dp)).background(if (on) Color(0xFFDEC9FF) else Color.Transparent).padding(vertical = 4.dp))
                }
            }
        }
        val label = s.relevantCalendarOn(today).firstOrNull()?.let { kindLabel(it.kind) }
            ?: if (today.dayOfWeek.value >= 6 && s.meetingsOn(today.dayOfWeek).isEmpty()) "Weekend" else if (s.meetingsOn(today.dayOfWeek).isNotEmpty()) "Working day" else "No classes"
        Text("${today.format(DateTimeFormatter.ofPattern("EEE d"))} · $label", style = duskText(12.sp, color = Color(0xFFC2D1E2)), modifier = Modifier.padding(top = 6.dp), maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable private fun StatWidget(icon: ImageVector, label: String, value: String?, unit: String?, note: String?, odd: Boolean, modifier: Modifier, onClick: () -> Unit) {
    Widget(if (odd) Color(0x2B97A3FB) else Color(0x2986CABB), modifier.height(88.dp), label, onClick) {
        WidgetHead(icon, label, if (odd) Color(0xFFC0C9FF) else Color(0xFF9AE9D0))
        if (value != null) Row(verticalAlignment = Alignment.Bottom) {
            Text(value, style = duskText(23.sp, FontWeight.Bold, spacing = (-0.9).sp))
            unit?.let { Text(" $it", style = duskText(12.sp, color = Color(0xFFC5D4E4)), modifier = Modifier.padding(bottom = 3.dp)) }
        } else Text(note ?: "—", style = duskText(12.sp, color = Color(0xFFC2D1E2)), maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** Last sync line and the two sync buttons; tap the line for per-dataset details, semester choice and disconnect. */
@Composable private fun SyncCard(vm: CollegeViewModel, s: CollegeSnapshot, onConnect: (String?, Boolean) -> Unit) {
    var details by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().duskGlass(22.dp).padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).clickable(onClickLabel = "Sync details") { details = true }, verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(DuskGlyphs.Sync, null, tint = Dusk.accent, modifier = Modifier.size(17.dp))
            Column(Modifier.weight(1f)) {
                Text("VTOP · " + (s.syncedAt?.let { "Last synced ${it.atZone(vm.time.zone).format(syncFmt)}" } ?: "Never synced"), style = duskText(13.sp, FontWeight.SemiBold))
                s.semester?.let { Text(it.name, style = duskText(12.sp, color = Dusk.muted)) }
            }
            Text("Details", style = duskText(12.sp, FontWeight.SemiBold, Dusk.accent))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            DuskCall("Sync now", Modifier.weight(1f)) { onConnect(s.semester?.id, false) }
            DuskCall("Full refresh", Modifier.weight(1f), ghost = true) { onConnect(s.semester?.id, true) }
        }
    }
    if (details) SyncDetailsDialog(vm, s, onConnect) { details = false }
}

@Composable private fun SyncDetailsDialog(vm: CollegeViewModel, s: CollegeSnapshot, onConnect: (String?, Boolean) -> Unit, onClose: () -> Unit) {
    var confirm by remember { mutableStateOf(false) }
    androidx.compose.ui.window.Dialog(onDismissRequest = onClose) {
        DuskSheet {
            Column(Modifier.heightIn(max = 640.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Portal sync", style = duskText(20.sp, FontWeight.SemiBold, spacing = (-0.6).sp))
                s.syncedAt?.let { DuskMuted("Last sync ${it.atZone(vm.time.zone).format(syncFmt)}") }
                s.statuses.sortedBy { it.dataset.ordinal }.forEach { st ->
                    DuskLine(st.dataset.label, st.detail) {
                        DuskValue(st.state.name.lowercase().replaceFirstChar(Char::uppercase), when (st.state) { ImportState.OK -> Dusk.good; ImportState.EMPTY -> Dusk.muted; ImportState.FAILED -> Dusk.warn; ImportState.SKIPPED -> Dusk.lilac })
                    }
                }
                DuskFine("Imported values are unverified until you compare them with the portal once.")
                if (s.semesters.size > 1) {
                    DuskSection("Semester")
                    DuskTabs(s.semesters.map { shortSemester(it.name) }, s.semesters.indexOfFirst { it.id == s.semester?.id }, { onClose(); onConnect(s.semesters[it].id, true) })
                }
                DuskFine("Sync now refreshes timetable, attendance, marks (this and last semester), Biometric Info and exams. Grade history and the academic calendar refresh on semester change or Full refresh.")
                DuskCall(if (confirm) "Confirm disconnect" else "Disconnect", danger = true) { if (confirm) { onClose(); vm.disconnect { SessionHooks.clear() } } else confirm = true }
                if (confirm) Text("Disconnect deletes saved academic data from this device, signs the portal session out and forgets your saved VTOP login.", style = duskText(12.sp, color = Dusk.warn, lineHeight = 17.sp))
                DuskCall("Close", ghost = true, onClick = onClose)
            }
        }
    }
}
/** App-provided hook so the feature can clear the portal session without depending on the WebView module. */
object SessionHooks { var clear: () -> Unit = {} }

// ---------------------------------------------------------------- Timetable (REF-03)
private val weekDays = listOf(DayOfWeek.MONDAY, DayOfWeek.TUESDAY, DayOfWeek.WEDNESDAY, DayOfWeek.THURSDAY, DayOfWeek.FRIDAY, DayOfWeek.SATURDAY)

@Composable private fun Timetable(s: CollegeSnapshot, vm: CollegeViewModel, week: Boolean, onWeek: (Boolean) -> Unit) {
    val days = weekDays.filter { d -> d != DayOfWeek.SATURDAY || s.meetingsOn(d).isNotEmpty() }
    val today = vm.time.today()
    // The week shown: this one on weekdays, the coming one at the weekend.
    val monday = (if (today.dayOfWeek.value >= 6) today.plusDays((8 - today.dayOfWeek.value).toLong()) else today).let { it.minusDays((it.dayOfWeek.value - 1).toLong()) }
    var dayIndex by rememberSaveable { mutableIntStateOf(days.indexOf(today.dayOfWeek).coerceAtLeast(0)) }
    val di = dayIndex.coerceIn(0, days.lastIndex)
    val date = monday.plusDays(days[di].value - 1L)
    val list = s.meetingsOn(days[di])
    val heroTitle = if (week) "${monday.dayOfMonth} – ${monday.plusDays(days.size - 1L).format(DateTimeFormatter.ofPattern("d MMMM"))}"
        else "${days[di].getDisplayName(NameStyle.FULL, Locale.getDefault())}, ${date.format(DateTimeFormatter.ofPattern("d MMM"))}"
    DuskHero(s.semester?.name ?: "Timetable", heroTitle, if (week) null else "${list.size} ${if (list.size == 1) "class" else "classes"}", if (week) SkyMode.SHORT else SkyMode.COMPACT)
    if (s.meetings.isEmpty()) { DuskBlank("No timetable", "The last sync found no timetable grid for this semester."); return }
    DuskTabs(listOf("Day", "Week"), if (week) 1 else 0, { onWeek(it == 1) })
    if (!week) {
        DuskTabs(days.map { it.getDisplayName(NameStyle.SHORT, Locale.getDefault()) }, di, { dayIndex = it })
        if (s.noClassesOn(date)) DuskFine(s.relevantCalendarOn(date).firstOrNull()?.label?.let { "$it · the academic calendar lists no classes on this date." } ?: "The academic calendar lists no classes on this date.")
        if (list.isEmpty()) DuskBlank("Free day", "No classes in the weekly timetable.")
        list.forEach { m ->
            val course = s.course(m.courseCode, m.component)
            val sub = listOfNotNull(m.courseCode, componentLabel(m.component), (course?.slot ?: m.slot).takeIf { it.isNotBlank() }?.let { "Slot $it" }, course?.faculty?.takeIf { it.isNotBlank() }).joinToString(" · ")
            DuskLesson(m.start.format(clockFmt), m.end.format(clockFmt), course?.title ?: m.courseCode, sub, m.venue, duskColor(s, m.courseCode))
        }
    } else {
        WeekGrid(s, days) { i -> dayIndex = i; onWeek(false) }
        DuskFine("Select a class to see that day’s rooms and full course names. L indicates a lab.")
        DuskSection("Course key")
        s.meetings.map { it.courseCode }.distinct().forEach { code ->
            val c = s.course(code)
            DuskLine(c?.title ?: code, listOfNotNull(code, c?.credits?.let { "${trim(it)} cr" }).joinToString(" · ")) { DuskValue(shortCode(code), duskColor(s, code)) }
        }
    }
}

@Composable private fun WeekGrid(s: CollegeSnapshot, days: List<DayOfWeek>, onDay: (Int) -> Unit) {
    val starts = s.meetings.map { it.start }.distinct().sorted()
    Column(Modifier.fillMaxWidth().padding(top = 4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Spacer(Modifier.width(39.dp))
            days.forEachIndexed { i, d ->
                Text(d.getDisplayName(NameStyle.SHORT, Locale.getDefault()), style = duskText(12.sp, FontWeight.SemiBold, Color(0xFFB6C9DF)), textAlign = TextAlign.Center,
                    modifier = Modifier.weight(1f).clip(RoundedCornerShape(8.dp)).clickable { onDay(i) }.padding(vertical = 12.dp))
            }
        }
        starts.forEach { t ->
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(t.format(clockFmt), style = duskText(11.sp, color = Color(0xFFB6C9DF)), modifier = Modifier.width(39.dp), textAlign = TextAlign.Center)
                days.forEachIndexed { i, d ->
                    val m = s.meetingsOn(d).firstOrNull { it.start == t }
                    val c = m?.let { duskColor(s, it.courseCode) }
                    Box(Modifier.weight(1f).height(48.dp).clip(RoundedCornerShape(9.dp)).background(c?.copy(alpha = 0.14f) ?: Color(0x08FFFFFF))
                        .then(if (m != null) Modifier.clickable(onClickLabel = "${m.courseCode} on ${d.name.lowercase()}") { onDay(i) } else Modifier), contentAlignment = Alignment.Center) {
                        if (m != null) Text(shortCode(m.courseCode) + if (isLab(m.component)) " L" else "", style = duskText(12.sp, FontWeight.SemiBold, c!!), maxLines = 1)
                    }
                }
            }
        }
    }
}

// ---------------------------------------------------------------- Attendance
@Composable private fun Attendance(vm: CollegeViewModel, ui: CollegeUi, onBiometricSync: () -> Unit) {
    val s = ui.snapshot
    var bio by rememberSaveable { mutableStateOf(false) }
    val attended = s.attendance.sumOf { it.attended }; val total = s.attendance.sumOf { it.total }
    val low = s.attendance.count { (it.percent ?: 100.0) < ui.target }
    DuskHero(if (total == 0) "Attendance" else "%.1f%% overall".format(attended * 100.0 / total),
        when { s.attendance.isEmpty() -> "No records yet"; low == 0 -> "All on target"; else -> "$low below target" },
        "Biometric records  ·  " + (s.biometric?.let { b -> if (b.rows.isEmpty()) "none found" else "${b.rows.size} entries" } ?: "tap to sync")) { bio = true }
    if (bio) BiometricDialog(s.biometric, vm, onBiometricSync) { bio = false }
    DuskSection("Attendance target")
    val targets = listOf(75, 80, 85, 90)
    DuskTabs(targets.map { "$it%" }, targets.indexOf(ui.target), { vm.setTarget(targets[it]) })
    staleNote(s, Dataset.ATTENDANCE)
    if (s.attendance.isEmpty()) { DuskBlank("No attendance yet", "The portal returned no attendance rows for this semester."); return }
    s.attendance.sortedBy { it.percent ?: 101.0 }.forEach { a ->
        val pct = a.percent
        val plan = attendancePlan(a.attended, a.total, ui.target)
        val below = pct != null && pct < ui.target
        val status = when {
            a.total == 0 -> "no classes recorded yet"
            plan.mustAttend > 0 -> "Attend the next ${plan.mustAttend}"
            plan.canSkip > 0 -> "Can miss ${plan.canSkip}"
            else -> "On the edge"
        }
        val title = (a.courseTitle ?: s.course(a.courseCode, a.type)?.title ?: a.courseCode) + if (isLab(a.type)) " · Lab" else ""
        DuskLine(title, "${a.attended} of ${a.total} attended · $status" + (a.portalPercent?.let { " · portal $it%" } ?: ""),
            below = { DuskMini(((pct ?: 0.0) / 100).toFloat(), ui.target / 100f, if (below) Dusk.warn else Dusk.good) }) {
            DuskValue(pct?.let { "%.1f%%".format(it) } ?: "—", if (below) Dusk.warn else Dusk.fg, bold = true)
        }
    }
    DuskFine("Percentages are attended ÷ total; the portal may round differently and its value is shown as “portal”. The white marker is your target.")
}

/** Academics -> Biometric Info as a pop-up table with its own short sync. */
@Composable private fun BiometricDialog(log: BiometricLog?, vm: CollegeViewModel, onSync: () -> Unit, onClose: () -> Unit) {
    androidx.compose.ui.window.Dialog(onDismissRequest = onClose) {
        DuskSheet {
            Column(Modifier.heightIn(max = 620.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Biometric records", style = duskText(20.sp, FontWeight.SemiBold, spacing = (-0.6).sp))
                Text(log?.let { "Synced ${it.syncedAt.atZone(vm.time.zone).format(syncFmt)} · from VTOP Academics → Biometric Info" } ?: "Not synced yet. The sync opens only Biometric Info, so it's quick.",
                    style = duskText(12.sp, color = Dusk.muted, lineHeight = 17.sp))
                when {
                    log == null -> {}
                    log.rows.isEmpty() -> Text(log.note ?: "No biometric entries were found.", style = duskText(14.sp))
                    else -> Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) {
                        log.rows.forEach { row ->
                            // First column (usually the date) as the heading, the rest as label: value pairs.
                            DuskLine(row.firstOrNull().orEmpty().ifBlank { "—" },
                                row.drop(1).mapIndexedNotNull { i, v -> v.takeIf { it.isNotBlank() }?.let { "${log.headers.getOrNull(i + 1).orEmpty()}: $it" } }.joinToString("\n").ifBlank { null })
                        }
                    }
                }
                Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    DuskCall("Sync biometric", Modifier.weight(1f)) { onClose(); onSync() }
                    DuskCall("Close", Modifier.weight(1f), ghost = true, onClick = onClose)
                }
            }
        }
    }
}

@Composable private fun staleNote(s: CollegeSnapshot, d: Dataset) {
    val st = s.statuses.firstOrNull { it.dataset == d } ?: return
    if (st.state == ImportState.FAILED) Text("Last ${d.label.lowercase()} sync failed (${st.detail}). Showing the previously saved copy.",
        style = duskText(13.sp, FontWeight.Medium, Dusk.warn, lineHeight = 18.sp),
        modifier = Modifier.fillMaxWidth().padding(top = 8.dp).clip(RoundedCornerShape(14.dp)).background(Color(0x1CEB9380)).padding(12.dp))
}

// ---------------------------------------------------------------- Calendar (REF-04)
@Composable private fun AcademicCalendar(s: CollegeSnapshot, vm: CollegeViewModel) {
    val today = vm.time.today()
    var month by rememberSaveable { mutableStateOf(YearMonth.from(today).toString()) }
    var selected by rememberSaveable { mutableStateOf(today.toString()) }
    val ym = YearMonth.parse(month)
    val sel = LocalDate.parse(selected)
    DuskHero(s.semester?.name ?: "VTOP", "Academic calendar", mode = SkyMode.SHORT)
    DuskSection("${ym.month.getDisplayName(NameStyle.FULL, Locale.getDefault())} ${ym.year}") {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("Today", style = duskText(13.sp, FontWeight.SemiBold, Dusk.accent), modifier = Modifier.clip(RoundedCornerShape(12.dp))
                .clickable { month = YearMonth.from(today).toString(); selected = today.toString() }.padding(horizontal = 10.dp, vertical = 8.dp))
            DuskIconButton(DuskGlyphs.Back, "Previous month") { month = ym.minusMonths(1).toString() }
            DuskIconButton(DuskGlyphs.Chevron, "Next month") { month = ym.plusMonths(1).toString() }
        }
    }
    Column(Modifier.fillMaxWidth().padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            listOf("M", "T", "W", "T", "F", "S", "S").forEach { Text(it, style = duskText(12.sp, color = Color(0xFFADBED5)), textAlign = TextAlign.Center, modifier = Modifier.weight(1f).padding(vertical = 6.dp)) }
        }
        val lead = ym.atDay(1).dayOfWeek.value - 1
        val cells = List(lead) { null } + (1..ym.lengthOfMonth()).map { ym.atDay(it) }
        cells.chunked(7).forEach { week ->
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                (0 until 7).forEach { i ->
                    val date = week.getOrNull(i)
                    if (date == null) Spacer(Modifier.weight(1f)) else {
                        val (fg, bg) = dayColors(s, date)
                        val on = date == sel
                        Box(Modifier.weight(1f).height(40.dp).clip(RoundedCornerShape(14.dp)).background(if (on) Color(0xFFA6F1F3) else bg)
                            .then(if (date == today && !on) Modifier.border(1.5.dp, Dusk.accent, RoundedCornerShape(14.dp)) else Modifier)
                            .clickable(role = Role.Button, onClickLabel = date.toString()) { selected = date.toString() }, contentAlignment = Alignment.Center) {
                            Text("${date.dayOfMonth}", style = duskText(14.sp, if (on) FontWeight.Bold else FontWeight.Normal, if (on) Color(0xFF102337) else fg))
                        }
                    }
                }
            }
        }
    }
    Row(Modifier.padding(vertical = 16.dp), horizontalArrangement = Arrangement.spacedBy(13.dp)) {
        listOf(Dusk.accent to "Instructional", Color(0xFFFFBAAA) to "Holiday", Dusk.lilac to "Exam", Dusk.amber to "Weekend").forEach { (c, l) ->
            Text("● $l", style = duskText(12.sp, color = c), maxLines = 1)
        }
    }
    val labels = s.relevantCalendarOn(sel)
    val exams = s.examsOn(sel)
    val holiday = labels.any { it.kind == CalendarKind.HOLIDAY }
    val classes = if (s.noClassesOn(sel) || exams.isNotEmpty()) emptyList() else s.meetingsOn(sel.dayOfWeek)
    DuskSection(sel.format(DateTimeFormatter.ofPattern("EEEE, d MMM"))) { DuskMuted(if (classes.isEmpty()) "No classes" else "${classes.size} classes") }
    labels.forEach { DuskLine(it.label, kindLabel(it.kind) + " · VTOP academic calendar") }
    exams.forEach { e -> DuskLine("${e.examType} · ${s.course(e.courseCode)?.title ?: e.courseTitle ?: e.courseCode}", listOfNotNull(e.examTime, e.venue).joinToString(" · ").ifBlank { null }) }
    if (labels.isEmpty() && exams.isEmpty() && classes.isEmpty()) DuskLine(if (sel.dayOfWeek.value >= 6) "Weekend" else "No classes", "Nothing on the weekly timetable.")
    classes.forEach { m -> DuskLine(s.course(m.courseCode, m.component)?.title ?: m.courseCode, "${m.start.format(clockFmt)} – ${m.end.format(clockFmt)} · ${componentLabel(m.component)}") { m.venue?.let { DuskValue(it, duskColor(s, m.courseCode)) } } }
    DuskFine(when {
        s.calendar.isEmpty() -> "Academic calendar not synced yet; classes come from the weekly timetable."
        holiday -> "Holiday per the academic calendar — weekly classes hidden."
        labels.any { it.kind == CalendarKind.EXAM } -> "Exam day per the academic calendar — weekly classes hidden."
        else -> "Labels: VTOP academic calendar. Classes: weekly timetable. The two may differ."
    })
}

private fun dayColors(s: CollegeSnapshot, date: LocalDate): Pair<Color, Color> {
    val kinds = s.relevantCalendarOn(date).map { it.kind }.toSet()
    val weekend = date.dayOfWeek == DayOfWeek.SATURDAY || date.dayOfWeek == DayOfWeek.SUNDAY
    return when {
        s.examsOn(date).isNotEmpty() || CalendarKind.EXAM in kinds -> Dusk.lilac to Color(0x22D2BAFB)
        CalendarKind.HOLIDAY in kinds -> Color(0xFFFFBAAA) to Color(0x1CEB9380)
        CalendarKind.INSTRUCTIONAL in kinds -> Color(0xFFB9EDF4) to Color(0x1684DFE4)
        kinds.isNotEmpty() -> Dusk.fg to Color(0x14FFFFFF)
        s.calendar.isEmpty() && !weekend && s.meetingsOn(date.dayOfWeek).isNotEmpty() -> Color(0xFFB9EDF4) to Color(0x1684DFE4)
        weekend -> Dusk.amber to Color(0x17EFCA8B)
        else -> Color(0xFFC7D7EA) to Color(0x0AFFFFFF)
    }
}

private fun kindLabel(k: CalendarKind) = when (k) { CalendarKind.HOLIDAY -> "Holiday"; CalendarKind.EXAM -> "Exam"; CalendarKind.INSTRUCTIONAL -> "Instructional"; CalendarKind.OTHER -> "Event" }

// ---------------------------------------------------------------- Exams
private val examDateFmt = DateTimeFormatter.ofPattern("EEE d MMM")
@Composable private fun Exams(s: CollegeSnapshot, vm: CollegeViewModel) {
    val now = LocalDateTime.now(vm.time.clock.withZone(vm.time.zone))
    val next = nextExam(s, now, 365)
    DuskHero(s.semester?.name ?: "Exams", if (s.exams.isEmpty()) "No exams yet" else "${s.exams.size} ${if (s.exams.size == 1) "exam" else "exams"}",
        next?.let { "Next · ${it.date!!.format(examDateFmt)} · ${shortTitle(s.course(it.courseCode)?.title ?: it.courseTitle ?: it.courseCode)}" } ?: if (s.exams.isEmpty()) "Exam schedule" else "All papers done")
    staleNote(s, Dataset.EXAMS)
    if (s.exams.isEmpty()) {
        DuskBlank("Waiting for the timetable", "The exam office hasn’t released dates, slots or room assignments yet. They appear here after a sync once VTOP publishes them.")
        return
    }
    val today = vm.time.today()
    s.exams.groupBy { it.examType.ifBlank { "Exams" } }.forEach { (type, rows) ->
        DuskSection(type) { DuskMuted("${rows.size} ${if (rows.size == 1) "paper" else "papers"}") }
        rows.sortedWith(compareBy(nullsLast()) { it.date }).forEachIndexed { i, e ->
            val past = e.date != null && e.date!!.isBefore(today)
            val sub = listOfNotNull(e.examTime, e.reportingTime?.let { "report by $it" }, e.seatNumber?.let { "Seat $it" }, e.seatLocation, e.session).joinToString(" · ").ifBlank { null }
            DuskLesson(e.date?.dayOfMonth?.toString() ?: "TBA", e.date?.format(DateTimeFormatter.ofPattern("EEE, MMM")), s.course(e.courseCode)?.title ?: e.courseTitle ?: e.courseCode,
                sub, e.venue, Dusk.courseColors[i % Dusk.courseColors.size], Modifier.alpha(if (past) 0.55f else 1f), bigTime = true)
        }
    }
    DuskFine("Dimmed papers are already over. Seat number and position come from the VTOP exam schedule.")
}

// ---------------------------------------------------------------- Marks
@Composable private fun Marks(s: CollegeSnapshot, vm: CollegeViewModel, onSyncMarks: (String) -> Unit) {
    // Own semester choice, independent of the app's semester: e.g. check last semester's marks the moment they are out.
    var semId by rememberSaveable { mutableStateOf(s.semester?.id) }
    val sems = s.semesters.ifEmpty { listOfNotNull(s.semester) }
    val current = semId == null || semId == s.semester?.id
    val chosen = sems.firstOrNull { it.id == semId } ?: s.semester
    val marks = s.marksFor(chosen?.id)
    val known = marks.filter { it.weighted != null }
    DuskHero(chosen?.name ?: "Semester", if (known.isEmpty()) "Marks pending" else "${trim(known.sumOf { it.weighted!! })} / ${trim(known.sumOf { it.weightage ?: 0.0 })}",
        (s.marksSyncedAt[chosen?.id]?.let { "Synced ${it.atZone(vm.time.zone).format(syncFmt)}" } ?: "Not downloaded yet") + "  ·  Sync ↻") { chosen?.let { onSyncMarks(it.id) } }
    if (sems.size > 1) DuskTabs(sems.map { shortSemester(it.name) }, sems.indexOfFirst { it.id == (semId ?: s.semester?.id) }.coerceAtLeast(0), { semId = sems[it].id })
    if (current) staleNote(s, Dataset.MARKS)
    if (marks.isEmpty()) {
        DuskBlank("No marks published", if (current) "Assessment scores will appear here once they are available on VTOP." else "Tap Sync marks to download this semester's marks — it only opens the Marks page.")
        DuskCall("Sync marks") { chosen?.let { onSyncMarks(it.id) } }
        return
    }
    // Subject names: from the marks page itself, else this semester's results, grade history or timetable.
    val titles = s.grades.associate { it.courseCode to it.title } + s.results.flatMap { r -> r.courses.map { it.code to it.title } } + s.courses.associate { it.code to it.title }
    marks.groupBy { it.courseCode to it.courseType }.forEach { (key, rows) ->
        val course = if (current) s.course(key.first, key.second) else null
        val k = rows.filter { it.weighted != null }
        DuskSection(course?.title ?: rows.firstNotNullOfOrNull { it.courseTitle } ?: titles[key.first] ?: key.first) {
            DuskMuted(listOfNotNull(key.first, key.second?.let(::componentLabel)).joinToString(" · "))
        }
        rows.forEach { m ->
            DuskLine(m.title, listOfNotNull(m.weightage?.let { "Weight ${trim(it)}" }, m.weighted?.let { "weighted ${trim(it)}" }).joinToString(" · ").ifBlank { null }) {
                DuskValue(m.scored?.let { sc -> "${trim(sc)} / ${m.maxMark?.let(::trim) ?: "?"}" } ?: "pending", if (m.scored == null) Dusk.muted else Dusk.accent)
            }
        }
        DuskLine("Total so far", if (rows.size > k.size) "${rows.size - k.size} component(s) pending — not counted as zero" else null) {
            DuskValue("${trim(k.sumOf { it.weighted!! })} / ${trim(k.sumOf { it.weightage ?: 0.0 })}", Dusk.fg, bold = true)
        }
    }
    DuskFine("Scores shown as marks earned out of the maximum; weighted values count towards the course total.")
}

// ---------------------------------------------------------------- CGPA (REF-05)
@Composable private fun Cgpa(vm: CollegeViewModel, ui: CollegeUi) {
    val s = ui.snapshot
    val courses = scenarioCourses(s)
    val chosen = courses.mapNotNull { c -> ui.scenario[c.key]?.let { c.credits!! to it } }
    val base = s.summary?.creditsEarned
    val expected = scenarioCgpa(s.summary?.cgpa, base, chosen)
    val semGpa = gpa(chosen).gpa
    DuskHero(s.semester?.name ?: "CGPA", "Grade planner", mode = SkyMode.SHORT)
    DuskPair(s.summary?.cgpa?.let { "%.2f".format(it) } ?: "—", "Official" + (base?.let { " · ${trim(it)} credits" } ?: ""),
        if (chosen.isEmpty()) "—" else expected?.let { "%.2f".format(it) } ?: "?", "Projected · +${trim(chosen.sumOf { it.first })} credits")
    if (courses.isEmpty()) { DuskBlank("No credit data", "Course credits come from the timetable sync. Sync again once registration shows credits."); return }
    DuskSection("Try a grade") {
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Text("All A", style = duskText(13.sp, FontWeight.SemiBold, Dusk.accent), modifier = Modifier.clickable { courses.forEach { vm.setGrade(it.key, "A") } })
            if (ui.scenario.isNotEmpty()) Text("Reset", style = duskText(13.sp, FontWeight.SemiBold, Dusk.accent), modifier = Modifier.clickable(onClick = vm::resetScenario))
        }
    }
    courses.forEach { c ->
        Row(Modifier.fillMaxWidth().padding(top = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(c.title + if (isLab(c.type)) " · Lab" else "", style = duskText(15.sp, FontWeight.Bold), modifier = Modifier.weight(1f))
            DuskMuted("${trim(c.credits!!)} cr")
        }
        val sel = ui.scenario[c.key]?.let { scenarioGrades.indexOf(it) }
        Row(Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 3.dp), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            scenarioGrades.forEachIndexed { i, g ->
                val on = sel == i
                Box(Modifier.weight(1f).clip(RoundedCornerShape(11.dp)).background(if (on) Dusk.accent else Color(0xFF23364B))
                    .clickable(role = Role.RadioButton, onClickLabel = "${c.title} grade $g") { vm.setGrade(c.key, g.takeUnless { on }) }.padding(vertical = 10.dp), contentAlignment = Alignment.Center) {
                    Text(g, style = duskText(14.sp, if (on) FontWeight.Bold else FontWeight.Normal, if (on) Color(0xFF102236) else Dusk.fg))
                }
            }
        }
    }
    DuskFine(when {
        chosen.isEmpty() -> "Pick a grade for each course to see a scenario. No official grades are changed."
        expected == null -> "Official CGPA or earned credits weren't found, so only the semester GPA (${semGpa?.let { "%.2f".format(it) } ?: "—"}) can be estimated."
        else -> "Semester GPA %.2f over ${trim(chosen.sumOf { it.first })} credits, combined with ${trim(base!!)} earned credits. Estimate only — repeat and regulation rules aren't applied.".format(semGpa)
    })
}

// ---------------------------------------------------------------- Grade History
@Composable private fun GradeHistory(s: CollegeSnapshot) {
    val results = s.results.reversed()
    val hasAll = s.grades.isNotEmpty()
    var index by rememberSaveable { mutableIntStateOf(0) }
    val options = results.map { shortSemester(it.semester.name) } + if (hasAll) listOf("All attempts") else emptyList()
    if (options.isEmpty()) {
        DuskHero("Grade history", "No results yet")
        staleNote(s, Dataset.RESULTS)
        DuskBlank("No semester results yet", "Sync again to import Grade View for semesters with published grades.")
        return
    }
    val i = index.coerceIn(0, options.lastIndex)
    val all = hasAll && i == results.size
    val cgpa = s.summary?.cgpa?.let { "%.2f".format(it) } ?: "—"
    if (all) DuskHero("Across semesters", "${s.grades.size} attempts", "CGPA · $cgpa")
    else {
        val r = results[i]
        DuskHero(r.semester.name, r.portalGpa?.let { "%.2f GPA".format(it) } ?: "${r.courses.size} courses", "${trim(r.credits)} credits  ·  CGPA $cgpa")
    }
    DuskTabs(options, i, { index = it })
    staleNote(s, Dataset.RESULTS)
    if (all) {
        DuskSection("All attempts") { DuskMuted("Grade") }
        s.grades.forEach { g ->
            DuskLine(g.title, listOfNotNull(g.courseCode, g.examMonth, g.credits?.let { "${trim(it)} cr" }).joinToString(" · ")) { GradeText(g.grade) }
        }
    } else {
        val r = results[i]
        if (r.portalGpa == null) DuskFine("VTOP's GPA for this semester hasn't been imported yet — use Full refresh in College → Portal sync.")
        DuskSection("Course results") { DuskMuted("Grade · Mark") }
        r.courses.forEach { c -> ResultLine(c) }
    }
    DuskFine("Tap a course for its assessment breakdown and grade ranges.")
}

@Composable private fun GradeText(grade: String?, mark: Double? = null) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(grade ?: "—", style = duskText(19.sp, FontWeight.Bold, if (grade == "F") Dusk.warn else Dusk.accent))
        mark?.let { Text("  ${trim(it)}", style = duskText(14.sp, color = Dusk.accent)) }
    }
}

private fun shortSemester(name: String): String {
    val season = listOf("Fall", "Winter", "Summer", "Short").firstOrNull { name.contains(it, ignoreCase = true) } ?: return name.take(18)
    val year = Regex("""\d{4}-\d{2}""").find(name)?.value ?: return season
    return "$season $year"
}

/** Compact course result; tap for the full breakdown and grade ranges in a pop-up. */
@Composable private fun ResultLine(c: GradedCourse) {
    var open by remember { mutableStateOf(false) }
    DuskLine(c.title, listOfNotNull(c.code, c.type?.let(::componentLabel), c.credits?.let { "${trim(it)} cr" }).joinToString(" · "), onClick = { open = true }) { GradeText(c.grade, c.grandTotal) }
    if (open) ResultDialog(c) { open = false }
}

@Composable private fun ResultDialog(c: GradedCourse, onClose: () -> Unit) {
    androidx.compose.ui.window.Dialog(onDismissRequest = onClose) {
        DuskSheet {
            Column(Modifier.heightIn(max = 600.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(verticalAlignment = Alignment.Top) {
                    Column(Modifier.weight(1f)) {
                        Text(c.title, style = duskText(19.sp, FontWeight.SemiBold, spacing = (-0.5).sp))
                        DuskMuted(listOfNotNull(c.code, c.type?.let(::componentLabel), c.credits?.let { "${trim(it)} cr" }).joinToString(" · "), Modifier.padding(top = 4.dp))
                    }
                    Text(c.grade ?: "—", style = duskText(30.sp, FontWeight.Bold, if (c.grade == "F") Dusk.warn else Dusk.accent))
                }
                if (c.components.isNotEmpty()) {
                    c.components.forEach { m ->
                        DuskLine(m.title, m.weighted?.let { "weighted ${trim(it)}${m.weightage?.let { w -> " / ${trim(w)}" } ?: ""}" }) {
                            DuskValue(m.scored?.let { sc -> "${trim(sc)} / ${m.maxMark?.let(::trim) ?: "?"}" } ?: "—")
                        }
                    }
                    c.grandTotal?.let { DuskLine("Total") { DuskValue(trim(it), Dusk.fg, bold = true) } }
                } else DuskFine("No mark breakdown published for this course.")
                if (c.ranges.isNotEmpty()) {
                    Text("Grade ranges", style = duskText(13.sp, FontWeight.SemiBold, Dusk.muted), modifier = Modifier.padding(top = 8.dp))
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        run {
                            c.ranges.forEach { g ->
                                val on = g.grade == c.grade
                                Text("${g.grade} ${g.range}", style = duskText(12.sp, if (on) FontWeight.Bold else FontWeight.Normal, if (on) Dusk.onAccent else Dusk.fg), maxLines = 1,
                                    modifier = Modifier.clip(RoundedCornerShape(10.dp)).background(if (on) Dusk.accent else Color(0xFF23364B)).padding(horizontal = 8.dp, vertical = 5.dp))
                            }
                        }
                    }
                }
                DuskCall("Close", Modifier.padding(top = 8.dp), ghost = true, onClick = onClose)
            }
        }
    }
}

// ---------------------------------------------------------------- Shared with the Today page
/** Swipeable strip of upcoming classes: swipe for the class after, tap to open the schedule. Cards share one size. */
@Composable fun UpcomingClasses(vm: CollegeViewModel, s: CollegeSnapshot, onOpen: () -> Unit) {
    val list = remember(s) { vm.upcoming(s) }
    if (list.isEmpty()) return
    val pager = androidx.compose.foundation.pager.rememberPagerState { list.size }
    androidx.compose.foundation.pager.HorizontalPager(pager, Modifier.fillMaxWidth(), pageSpacing = 8.dp, beyondViewportPageCount = 1) { i ->
        NextClassCard(list[i], s, onClick = onOpen, label = if (i == 0) "Next class" else "Then", position = "${i + 1}/${list.size}")
    }
}

@Composable fun NextClassCard(next: NextClass, s: CollegeSnapshot, modifier: Modifier = Modifier, onClick: (() -> Unit)? = null, label: String = "Next class", position: String? = null) {
    val m = next.meeting
    val today = next.at.toLocalDate() == LocalDate.now()
    HubCard(if (today) "$label · ${next.at.toLocalTime().format(timeFmt)}" else "$label · ${next.at.dayOfWeek.getDisplayName(NameStyle.SHORT, Locale.getDefault())} ${next.at.toLocalTime().format(timeFmt)}",
        modifier, color = courseColor(s, m.courseCode), onClick = onClick, trailing = position?.let { p -> { Pill(p, Hub.colors.surface) } }) {
        Text(next.course?.title ?: m.courseCode, style = MaterialTheme.typography.headlineSmall, color = Hub.colors.onAccent)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Pill(m.courseCode, Hub.colors.surface)
            Pill(componentLabel(m.component), Hub.colors.surface)
            m.venue?.let { Pill(it, Hub.colors.surface) }
        }
        Text("${m.start.format(timeFmt)} – ${m.end.format(timeFmt)} · slot ${m.slot}", style = MaterialTheme.typography.bodyMedium, color = Hub.colors.onAccent)
    }
}

fun componentLabel(type: String): String = when (componentOf(type)) { "THEORY" -> "Theory"; "LAB" -> "Lab"; "PROJECT" -> "Project"; else -> type }
internal fun trim(v: Double) = if (v % 1.0 == 0.0) v.toLong().toString() else "%.1f".format(v)

/** Today-page summary: day status (holiday / working day / next class), next exam and lowest attendance. [fact] is shown on days off. */
@Composable fun CollegeTodayCards(vm: CollegeViewModel, onOpen: (CollegePage) -> Unit, fact: String? = null) {
    val ui by vm.state.collectAsStateWithLifecycle()
    val s = ui.snapshot
    if (!ui.loaded) return
    if (!s.connected) {
        HubCard("College", trailing = { Pill("Not connected", Hub.colors.lavender) }, onClick = { onOpen(CollegePage.OVERVIEW) }) {
            Text("Connect VTOP to see your next class and attendance here.", style = MaterialTheme.typography.bodyLarge, color = Hub.colors.inkSoft)
        }
        return
    }
    // Re-evaluate every 30 s so "next class" / "next exam" move on as soon as one ends, without leaving the page.
    var now by remember { mutableStateOf(java.time.LocalDateTime.now(vm.time.clock.withZone(vm.time.zone))) }
    LaunchedEffect(Unit) { while (true) { kotlinx.coroutines.delay(30_000); now = java.time.LocalDateTime.now(vm.time.clock.withZone(vm.time.zone)) } }
    DayStatusCard(vm, s, fact, onOpen, now)
    nextExam(s, now)?.let { e ->
        val today = now.toLocalDate()
        HubCard("📝 Next exam · ${if (e.date == today) "Today" else e.date!!.format(examDateFmt)}", color = Hub.colors.lime, onClick = { onOpen(CollegePage.EXAMS) }) {
            Text("${e.examType} · ${s.course(e.courseCode)?.title ?: e.courseTitle ?: e.courseCode}", style = MaterialTheme.typography.titleMedium, color = Hub.colors.onAccent)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                e.seatNumber?.let { Pill("Seat $it", Hub.colors.surface, small = true) }; e.seatLocation?.let { Pill(it, Hub.colors.surface, small = true) }; e.venue?.let { Pill(it, Hub.colors.surface, small = true) }
            }
            e.examTime?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = Hub.colors.onAccent) }
        }
    }
    val low = s.attendance.filter { (it.percent ?: 100.0) < ui.target }.minByOrNull { it.percent ?: 100.0 }
    if (low != null) HubCard("⚠️ Attendance warning", color = Hub.colors.peach, onClick = { onOpen(CollegePage.ATTENDANCE) }) {
        val plan = attendancePlan(low.attended, low.total, ui.target)
        Text("${low.courseTitle ?: low.courseCode} is at %.0f%%. Attend the next ${plan.mustAttend} to reach ${ui.target}%%.".format(Math.floor(low.percent!!)), style = MaterialTheme.typography.bodyLarge, color = Hub.colors.onAccent)
    }
}

/**
 * What kind of day it is, from the portal academic calendar plus the weekly timetable:
 * holiday (calendar) -> holiday card with a fun fact; working day -> next class today; after the last class -> "done" until 7 pm,
 * then tomorrow's first class if tomorrow is a working day. Days without classes and no holiday label show "no classes".
 */
@Composable private fun DayStatusCard(vm: CollegeViewModel, s: CollegeSnapshot, fact: String?, onOpen: (CollegePage) -> Unit, now: java.time.LocalDateTime) {
    val status = dayStatus(s, now)
    when (status) {
        is DayStatus.Holiday -> HubCard("🎉 Today is a holiday!", color = Hub.colors.peach, onClick = { onOpen(CollegePage.CALENDAR) }) {
            Text("Enjoy your day.${status.label?.let { " ($it)" } ?: ""}", style = MaterialTheme.typography.titleMedium, color = Hub.colors.onAccent)
            fact?.let { FactLine(it) }
        }
        is DayStatus.ExamDay -> HubCard("📝 Exam · No classes today", onClick = { onOpen(CollegePage.EXAMS) }) {
            status.label?.let { Text(it, style = MaterialTheme.typography.titleMedium, color = Hub.colors.ink) }
            val exams = s.examsOn(now.toLocalDate())
            if (exams.isEmpty()) Text("Check the Exams page for your schedule. All the best! 🍀", style = MaterialTheme.typography.bodyMedium, color = Hub.colors.ink)
            exams.forEach { e ->
                val done = examEnd(e)?.isBefore(now) == true
                Text("${if (done) "✅ " else ""}${s.course(e.courseCode)?.title ?: e.courseTitle ?: e.courseCode}${e.examTime?.let { " · $it" } ?: ""}", style = MaterialTheme.typography.bodyMedium,
                    color = if (done) Hub.colors.inkSoft else Hub.colors.ink)
                if (!done) FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    e.seatNumber?.let { Pill("Seat $it", Hub.colors.lime, small = true) }; e.seatLocation?.let { Pill(it, Hub.colors.lime, small = true) }; e.venue?.let { Pill(it, Hub.colors.surface, small = true) }
                }
            }
        }
        is DayStatus.NoClasses -> HubCard("😴 No classes today", color = Hub.colors.lavender, onClick = { onOpen(CollegePage.CALENDAR) }) {
            Text(status.label ?: "Nothing on the timetable. Rest up.", style = MaterialTheme.typography.titleMedium, color = Hub.colors.onAccent)
            fact?.let { FactLine(it) }
        }
        is DayStatus.Next -> NextClassCard(status.next, s, onClick = { onOpen(CollegePage.TIMETABLE) }, label = if (status.tomorrow) "Tomorrow" else "Next class")
        is DayStatus.DoneToday -> HubCard("✅ Classes done for today", color = Hub.colors.mint, onClick = { onOpen(CollegePage.TIMETABLE) }) {
            Text(when (status.tomorrow) {
                TomorrowKind.HOLIDAY -> "Tomorrow is a holiday 🎉"
                TomorrowKind.EXAM -> "Tomorrow is an exam day 📝 — no classes."
                TomorrowKind.FREE -> "No classes tomorrow."
                TomorrowKind.WORKING -> "Tomorrow's first class shows here after 7 pm."
            }, style = MaterialTheme.typography.bodyLarge, color = Hub.colors.onAccent)
        }
        is DayStatus.TomorrowOff -> HubCard(when { status.exam -> "📝 Exam tomorrow"; status.holiday -> "🎉 Tomorrow is a holiday"; else -> "😴 No classes tomorrow" },
            color = if (status.exam) Hub.colors.lime else Hub.colors.peach, onClick = { onOpen(if (status.exam) CollegePage.EXAMS else CollegePage.CALENDAR) }) {
            Text(status.label ?: "Enjoy the evening.", style = MaterialTheme.typography.bodyLarge, color = Hub.colors.onAccent)
        }
    }
}

@Composable private fun FactLine(fact: String) {
    HubSurface(Modifier.fillMaxWidth(), color = Hub.colors.surface, radius = 12.dp, shadow = 2.dp) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("FUN FACT", style = MaterialTheme.typography.labelSmall, color = Hub.colors.inkSoft)
            Text(fact, style = MaterialTheme.typography.bodyMedium, color = Hub.colors.ink)
        }
    }
}
