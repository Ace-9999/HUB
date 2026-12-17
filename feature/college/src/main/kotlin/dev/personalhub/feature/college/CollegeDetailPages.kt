package dev.personalhub.feature.college

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.*
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.personalhub.college.api.*
import dev.personalhub.design.HubDisplayFont
import dev.personalhub.design.HubIcons
import java.time.*
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle as NameStyle
import java.util.Locale

@Composable private fun quickColor(c: Color) = animateColorAsState(c, tween(160), label = "cell")
private fun display(size: Int, color: Color = Color.White) = TextStyle(fontFamily = HubDisplayFont, fontSize = size.sp, color = color)
private fun slide(forward: Boolean) = (if (forward) 1 else -1).let { d ->
    (slideInHorizontally(spring(0.9f, 420f)) { it / 3 * d } + fadeIn(tween(160))) togetherWith (slideOutHorizontally(tween(170)) { -it / 4 * d } + fadeOut(tween(110)))
}

@Composable private fun StaleNote(s: CollegeSnapshot, d: Dataset) {
    val st = s.statuses.firstOrNull { it.dataset == d && it.state == ImportState.FAILED } ?: return
    Text("The last ${d.label.lowercase()} sync failed (${st.detail}). Showing your saved copy.", style = mq(13.sp, FontWeight.Medium, Mq.amber, 19.sp),
        modifier = Modifier.padding(start = Edge, end = Edge, top = 16.dp).fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Color(0xFF2A2210)).padding(14.dp))
}

// ---------------------------------------------------------------- Schedule (REF-03)
@Composable internal fun Schedule(ui: CollegeUi, now: LocalDateTime) {
    val s = ui.snapshot; val today = now.toLocalDate()
    val dates = remember(today) { (0L..20L).map { today.plusDays(it) } }
    var picked by rememberSaveable { mutableStateOf((dates.firstOrNull { d -> !s.noClassesOn(d) && s.meetingsOn(d.dayOfWeek).any { d != today || it.end.isAfter(now.toLocalTime()) } } ?: today).toString()) }
    var grid by rememberSaveable { mutableStateOf(false) }
    var kind by rememberSaveable { mutableStateOf<String?>(null) }
    var course by remember { mutableStateOf<String?>(null) }
    val date = LocalDate.parse(picked).let { if (it in dates) it else today }
    BarSpace()
    if (s.meetings.isEmpty()) { MqEmpty(Art.SCHEDULE, "No timetable yet", "The last sync found no classes for this semester."); return }
    if (!grid) DateStrip(dates, date, { s.noClassesOn(it) || s.meetingsOn(it.dayOfWeek).isEmpty() }) { picked = it.toString() }
    MqChips(Modifier.padding(top = 14.dp)) {
        MqChip("Day", !grid, MqGlyphs.Rows) { grid = false }
        MqChip("Whole week", grid, MqGlyphs.Grid) { grid = true }
        MqChip("Theory", kind == "THEORY", HubIcons.Book) { kind = if (kind == "THEORY") null else "THEORY" }
        MqChip("Labs", kind == "LAB", HubIcons.Computer) { kind = if (kind == "LAB") null else "LAB" }
    }
    fun keep(m: ClassMeeting) = kind == null || componentOf(m.component) == kind
    if (grid) { WeekGrid(s, ::keep) { course = it }; MqNote("Tap a class for its room, teacher and attendance. L marks a lab.") }
    else AnimatedContent(date, transitionSpec = { slide(targetState > initialState) }, label = "day") { d ->
        Column(Modifier.fillMaxWidth()) {
            val off = s.noClassesOn(d)
            val list = if (off) emptyList() else s.meetingsOn(d.dayOfWeek).filter(::keep)
            Row(Modifier.padding(horizontal = Edge).padding(top = 24.dp, bottom = 6.dp)) {
                Text("Showing ", style = mq(15.5.sp, color = Mq.soft))
                Text(if (kind == "LAB") plural(list.size, "lab") else plural(list.size, "class", "classes"), style = mq(15.5.sp, FontWeight.Bold))
                Text(" for ${if (d == today) "today" else d.dayOfWeek.full()}", style = mq(15.5.sp, color = Mq.soft))
            }
            if (list.isEmpty()) MqEmpty(Art.SCHEDULE, "Nothing on", when { off -> "The academic calendar lists no classes on this date."; kind != null -> "Clear the filter to see the rest of the day."; else -> "Your weekly timetable is empty for ${d.dayOfWeek.full()}." })
            list.forEachIndexed { i, m ->
                ClassRow(s, m, ui.target, i, live = d == today && !m.start.isAfter(now.toLocalTime()) && m.end.isAfter(now.toLocalTime()), over = d == today && !m.end.isAfter(now.toLocalTime())) { course = m.courseCode }
                if (i < list.lastIndex) MqRule()
            }
        }
    }
    course?.let { CourseSheet(s, it, ui.target) { course = null } }
}

@Composable private fun ClassRow(s: CollegeSnapshot, m: ClassMeeting, target: Int, i: Int, live: Boolean, over: Boolean, onClick: () -> Unit) {
    val c = s.course(m.courseCode, m.component); val pct = attendanceFor(s, m.courseCode, m.component)?.percent
    Column(Modifier.enter(i).alpha(if (over) 0.5f else 1f).press("About ${c?.title ?: m.courseCode}", depth = 0.98f, onClick = onClick).padding(horizontal = Edge, vertical = 18.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            CourseLogo(number(m.courseCode), hue(s, m.courseCode))
            Column(Modifier.weight(1f)) {
                Text(clean(c?.title ?: m.courseCode) + "  ›", style = mq(15.5.sp, FontWeight.SemiBold), maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(dots("Slot ${m.slot}".takeIf { m.slot.isNotBlank() }, c?.faculty), style = mq(12.5.sp, color = Mq.dim), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 2.dp))
            }
            if (live) MqBadge("On now", Mq.good, size = 12.sp) else if (over) MqBadge("Done", Mq.raised, size = 12.sp)
        }
        Row(Modifier.padding(top = 13.dp), horizontalArrangement = Arrangement.spacedBy(9.dp)) {
            MqSlot(m.start.format(timeFmt), "till ${m.end.format(timeFmt)}", Modifier.weight(1f), color = if (live) Mq.goodText else Mq.fg, rim = if (live) Mq.good else Mq.rim)
            MqSlot(m.venue ?: "TBA", if (isLab(m.component)) "Lab" else "Theory", Modifier.weight(1f))
            MqSlot(pct?.let { "%.0f%%".format(Math.floor(it)) } ?: "—", "attended", Modifier.weight(1f), color = when { pct == null -> Mq.soft; pct < target -> Mq.badText; else -> Mq.goodText })
        }
    }
}

/** Month capsule on its side, then one cell per day; the picked day is a white tile. */
@Composable private fun DateStrip(dates: List<LocalDate>, picked: LocalDate, quiet: (LocalDate) -> Boolean, onPick: (LocalDate) -> Unit) {
    Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = Edge), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        dates.forEachIndexed { i, d ->
            if (i == 0 || d.dayOfMonth == 1) Box(Modifier.padding(end = 2.dp).size(28.dp, 60.dp).clip(RoundedCornerShape(14.dp)).background(Mq.raised), contentAlignment = Alignment.Center) {
                Text(d.month.getDisplayName(NameStyle.SHORT, Locale.getDefault()).uppercase(), style = mq(12.sp, FontWeight.Medium), softWrap = false, maxLines = 1, modifier = Modifier.wrapContentSize(unbounded = true).rotate(-90f))
            }
            val on = d == picked; val faint = quiet(d)
            val pop by animateFloatAsState(if (on) 1f else 0f, spring(0.6f, 480f), label = "date")
            Column(Modifier.press("${d.dayOfWeek.full()} ${d.dayOfMonth}", Role.Tab, 0.88f) { onPick(d) }.semantics { selected = on }.size(54.dp, 60.dp).drawBehind {
                val k = 0.7f + 0.3f * pop.coerceIn(0f, 1.15f); val w = size.width * k; val h = size.height * k
                drawRoundRect(Color.White.copy(alpha = pop.coerceIn(0f, 1f)), Offset((size.width - w) / 2, (size.height - h) / 2), Size(w, h), CornerRadius(14.dp.toPx()))
            }, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                Text("${d.dayOfMonth}", style = mq(17.sp, FontWeight.SemiBold, if (on) Mq.ink else if (faint) Color(0xFF66666C) else Mq.fg))
                Text(d.dayOfWeek.short(), style = mq(12.5.sp, color = if (on) Mq.ink else if (faint) Color(0xFF66666C) else Mq.soft))
            }
        }
    }
}

@Composable private fun WeekGrid(s: CollegeSnapshot, keep: (ClassMeeting) -> Boolean, onCourse: (String) -> Unit) {
    val days = DayOfWeek.entries.filter { it.value <= 5 || s.meetingsOn(it).isNotEmpty() }
    Column(Modifier.padding(horizontal = Edge).padding(top = 20.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Spacer(Modifier.width(38.dp))
            days.forEach { Text(it.short(), style = mq(13.sp, FontWeight.Medium, Mq.soft), textAlign = TextAlign.Center, modifier = Modifier.weight(1f).padding(bottom = 4.dp)) }
        }
        s.meetings.map { it.start }.distinct().sorted().forEachIndexed { r, t ->
            Row(Modifier.enter(r), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(t.format(DateTimeFormatter.ofPattern("h:mm")), style = mq(12.sp, color = Mq.dim), modifier = Modifier.width(38.dp))
                days.forEach { d ->
                    val m = s.meetingsOn(d).firstOrNull { it.start == t && keep(it) }; val shape = RoundedCornerShape(12.dp)
                    if (m == null) Box(Modifier.weight(1f).height(50.dp).clip(shape).background(Color(0xFF18181A)))
                    else {
                        val c = hue(s, m.courseCode)
                        Box(Modifier.weight(1f).press("${s.course(m.courseCode)?.title ?: m.courseCode}, ${d.full()}", depth = 0.88f) { onCourse(m.courseCode) }.height(50.dp).clip(shape)
                            .background(Brush.verticalGradient(listOf(c, mix(c, Color.Black, 0.42f)))), contentAlignment = Alignment.Center) {
                            Text(number(m.courseCode) + if (isLab(m.component)) " L" else "", style = mq(13.5.sp, FontWeight.Bold), maxLines = 1, softWrap = false)
                        }
                    }
                }
            }
        }
    }
}

// ---------------------------------------------------------------- Attendance
@Composable internal fun Attendance(vm: CollegeViewModel, ui: CollegeUi, onBiometricSync: () -> Unit) {
    val s = ui.snapshot
    var bio by rememberSaveable { mutableStateOf(false) }
    var lowOnly by rememberSaveable { mutableStateOf(false) }
    var course by remember { mutableStateOf<String?>(null) }
    val attended = s.attendance.sumOf { it.attended }; val total = s.attendance.sumOf { it.total }
    val low = s.attendance.filter { (it.percent ?: 100.0) < ui.target }
    Stage {
        Headline(if (total == 0) "No records" else "%.1f%%".format(attended * 100.0 / total), if (total == 0) listOf("yet") else if (low.isEmpty()) listOf("all", "on", "target") else listOf("${low.size}", "below", "${ui.target}%"))
        if (total > 0) Text("✦  $attended of $total classes attended  ✦", style = mq(13.sp, FontWeight.Medium), modifier = Modifier.padding(top = 16.dp))
    }
    MqChips(Modifier.padding(top = 16.dp)) {
        listOf(75, 80, 85, 90).forEach { t -> MqChip("$t%", t == ui.target) { vm.setTarget(t) } }
        MqChip("Below target", lowOnly) { lowOnly = !lowOnly }
    }
    StaleNote(s, Dataset.ATTENDANCE)
    if (s.attendance.isEmpty()) MqEmpty(Art.ATTENDANCE, "No attendance yet", "VTOP returned no attendance for this semester.")
    else {
        MqSection(if (lowOnly) "Below ${ui.target}%" else "All courses")
        Column(Modifier.padding(horizontal = Edge).animateContentSize(spring(0.9f, 420f)), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (lowOnly && low.isEmpty()) Text("Every course is on target. Nicely done.", style = mq(14.sp, color = Mq.soft))
            (if (lowOnly) low else s.attendance).sortedBy { it.percent ?: 101.0 }.forEachIndexed { i, a -> key(a.key) { AttendanceCard(s, a, ui.target, i) { course = a.courseCode } } }
        }
    }
    Row(Modifier.padding(start = Edge, end = Edge, top = 26.dp).press("Open biometric records", depth = 0.97f) { bio = true }.fillMaxWidth().clip(RoundedCornerShape(20.dp))
        .background(Brush.horizontalGradient(listOf(Color(0xFF08080A), Color(0xFF2C1C5C)))).border(1.dp, Mq.rim, RoundedCornerShape(20.dp)).padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text("Biometric records", style = mq(15.5.sp, FontWeight.SemiBold))
            Text(s.biometric?.let { b -> if (b.rows.isEmpty()) "None found yet" else "${plural(b.rows.size, "entry", "entries")} from VTOP" } ?: "Check your punch-ins", style = mq(12.5.sp, color = Mq.soft))
            Text("View records", style = mq(13.sp, FontWeight.SemiBold), modifier = Modifier.padding(top = 10.dp).drawBehind {
                val y = size.height + 2.dp.toPx(); drawLine(Color.White, Offset(0f, y), Offset(size.width, y), 1.5.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(4f, 5f)))
            })
        }
        Icon(HubIcons.Fingerprint, null, tint = Mq.lilac, modifier = Modifier.size(52.dp))
    }
    MqNote("Percentages are attended ÷ total and may differ slightly from VTOP's rounding. The white marker is your target.")
    course?.let { CourseSheet(s, it, ui.target) { course = null } }
    if (bio) BiometricSheet(vm, s.biometric, { bio = false }) { bio = false; onBiometricSync() }
}

@Composable private fun AttendanceCard(s: CollegeSnapshot, a: AttendanceRecord, target: Int, i: Int, onClick: () -> Unit) {
    val pct = a.percent; val below = pct != null && pct < target; val c = hue(s, a.courseCode)
    Row(Modifier.enter(i).press("About ${a.name(s)}", depth = 0.97f, onClick = onClick).fillMaxWidth().mqCard(22.dp).padding(11.dp), horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(96.dp).clip(RoundedCornerShape(15.dp)).drawBehind { drawPoster(c, a.courseCode.hashCode(), Color.Transparent) }) {
            MqBadge(pct?.let { "%.0f%%".format(Math.floor(it)) } ?: "—", if (pct == null) Mq.raised else if (below) Mq.bad else Mq.good, Modifier.padding(6.dp))
            Text(number(a.courseCode), style = display(23), modifier = Modifier.align(Alignment.BottomStart).padding(start = 8.dp, bottom = 6.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(a.name(s), style = mq(15.sp, FontWeight.SemiBold), maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(dots("${a.attended} of ${a.total}", if (a.part == "LAB") "Lab" else "Theory", a.portalPercent?.let { "VTOP $it%" }), style = mq(12.sp, color = Mq.dim), modifier = Modifier.padding(top = 2.dp), maxLines = 1)
            MqProgress(((pct ?: 0.0) / 100).toFloat(), target / 100f, if (below) Color(0xFFE5534B) else Color(0xFF3FB950), Modifier.padding(top = 7.dp))
            Text(need(a, target), style = mq(12.5.sp, FontWeight.Medium, if (below) Mq.badText else Mq.lilac), modifier = Modifier.padding(top = 4.dp))
        }
    }
}

@Composable private fun BiometricSheet(vm: CollegeViewModel, log: BiometricLog?, onClose: () -> Unit, onSync: () -> Unit) {
    MqSheet("Biometric records", log?.let { "Updated ${it.syncedAt.atZone(vm.time.zone).format(syncFmt)}" } ?: "Not synced yet", onClose, footer = { MqCta("Sync biometric records", Modifier.fillMaxWidth(), big = true, onClick = onSync) }) {
        if (log == null || log.rows.isEmpty()) Text(log?.note ?: "Syncing opens only the Biometric Info page, so it's quick.", style = mq(14.sp, color = Mq.soft))
        // The portal's columns vary, so the first one (usually the date) is the heading.
        log?.rows?.forEach { row ->
            Column(Modifier.padding(bottom = 10.dp).fillMaxWidth().mqCard(18.dp, Mq.raised).padding(horizontal = 14.dp, vertical = 10.dp)) {
                Text(row.firstOrNull().orEmpty().ifBlank { "—" }, style = mq(14.5.sp, FontWeight.SemiBold), modifier = Modifier.padding(bottom = 4.dp))
                row.drop(1).forEachIndexed { i, v -> if (v.isNotBlank()) Row(Modifier.padding(vertical = 3.dp)) {
                    Text(log.headers.getOrNull(i + 1).orEmpty(), style = mq(12.5.sp, color = Mq.soft), modifier = Modifier.weight(1f))
                    Text(v, style = mq(12.5.sp, FontWeight.Medium), textAlign = TextAlign.End, modifier = Modifier.weight(1.3f))
                } }
            }
        }
    }
}

// ---------------------------------------------------------------- Calendar (REF-04)
private enum class Tone(val label: String, val color: Color) { STUDY("Classes", Color(0xFFBBA8FF)), HOLIDAY("Holiday", Color(0xFFFF8C82)), EXAM("Exam", Color(0xFFF2C14E)), EVENT("Event", Color(0xFF6FD6CB)), NONE("Free", Color(0xFF77777E)) }
private fun tone(s: CollegeSnapshot, d: LocalDate): Tone {
    val kinds = s.relevantCalendarOn(d).map { it.kind }
    return when {
        s.examsOn(d).isNotEmpty() || CalendarKind.EXAM in kinds -> Tone.EXAM
        CalendarKind.HOLIDAY in kinds -> Tone.HOLIDAY
        CalendarKind.INSTRUCTIONAL in kinds -> Tone.STUDY
        kinds.isNotEmpty() -> Tone.EVENT
        s.calendar.isEmpty() && s.meetingsOn(d.dayOfWeek).isNotEmpty() -> Tone.STUDY
        else -> Tone.NONE
    }
}

@Composable internal fun AcademicCalendar(s: CollegeSnapshot, vm: CollegeViewModel) {
    val today = vm.time.today()
    var month by rememberSaveable { mutableStateOf(YearMonth.from(today).toString()) }
    var selected by rememberSaveable { mutableStateOf(today.toString()) }
    val ym = YearMonth.parse(month); val sel = LocalDate.parse(selected)
    BarSpace()
    Row(Modifier.padding(horizontal = Edge), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("${ym.month.getDisplayName(NameStyle.FULL, Locale.getDefault())} ${ym.year}", style = mq(21.sp, FontWeight.Bold), maxLines = 1, modifier = Modifier.weight(1f))
        if (sel != today || ym != YearMonth.from(today)) MqChip("Today", false) { month = YearMonth.from(today).toString(); selected = today.toString() }
        MqRound(MqGlyphs.Left, "Previous month", 36.dp, Mq.raised) { month = ym.minusMonths(1).toString() }
        MqRound(MqGlyphs.Right, "Next month", 36.dp, Mq.raised) { month = ym.plusMonths(1).toString() }
    }
    AnimatedContent(ym, transitionSpec = { slide(targetState > initialState) }, label = "month") { m ->
        Column(Modifier.padding(start = Edge, end = Edge, top = 16.dp).fillMaxWidth().mqCard(24.dp).padding(horizontal = 8.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row { DayOfWeek.entries.forEach { Text(it.short().take(1), style = mq(12.sp, FontWeight.Medium, Mq.dim), textAlign = TextAlign.Center, modifier = Modifier.weight(1f).padding(bottom = 4.dp)) } }
            (List(m.atDay(1).dayOfWeek.value - 1) { null } + (1..m.lengthOfMonth()).map { m.atDay(it) }).chunked(7).forEach { week ->
                Row { (0 until 7).forEach { i ->
                    val d = week.getOrNull(i)
                    if (d == null) Spacer(Modifier.weight(1f)) else DayCell(d, tone(s, d), d == sel, d == today, Modifier.weight(1f)) { selected = d.toString() }
                } }
            }
        }
    }
    Row(Modifier.padding(horizontal = Edge + 4.dp, vertical = 14.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        Tone.entries.filter { it != Tone.NONE }.forEach { Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) { Box(Modifier.size(7.dp).clip(CircleShape).background(it.color)); Text(it.label, style = mq(12.sp, color = Mq.soft)) } }
    }
    val labels = s.relevantCalendarOn(sel); val exams = s.examsOn(sel)
    val classes = if (s.noClassesOn(sel) || exams.isNotEmpty()) emptyList() else s.meetingsOn(sel.dayOfWeek)
    Column(Modifier.padding(horizontal = Edge).padding(top = 12.dp).animateContentSize(spring(0.9f, 420f)), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Column(Modifier.padding(bottom = 4.dp)) {
            Text(sel.format(DateTimeFormatter.ofPattern("EEEE, d MMMM")), style = mq(19.sp, FontWeight.SemiBold))
            Text(if (exams.isNotEmpty()) plural(exams.size, "exam") else if (classes.isEmpty()) "No classes" else plural(classes.size, "class", "classes"), style = mq(13.sp, color = Mq.dim), modifier = Modifier.padding(top = 2.dp))
        }
        labels.forEach { l ->
            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min).mqCard(18.dp)) {
                Box(Modifier.width(5.dp).fillMaxHeight().background(tone(s, sel).color))
                Column(Modifier.padding(14.dp)) { Text(l.label, style = mq(14.sp, FontWeight.SemiBold, line = 20.sp), maxLines = 4, overflow = TextOverflow.Ellipsis); Text("VTOP academic calendar", style = mq(12.sp, color = Mq.dim), modifier = Modifier.padding(top = 3.dp)) }
            }
        }
        exams.forEach { e -> Ticket(s, e, sel.isBefore(today)) }
        classes.forEach { m ->
            Row(Modifier.fillMaxWidth().mqCard(18.dp).padding(12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                CourseLogo(number(m.courseCode), hue(s, m.courseCode), 42.dp)
                Column(Modifier.weight(1f)) {
                    Text(clean(s.course(m.courseCode, m.component)?.title ?: m.courseCode), style = mq(14.5.sp, FontWeight.SemiBold), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(dots(m.start.format(timeFmt), m.venue, componentLabel(m.component)), style = mq(12.5.sp, color = Mq.dim), maxLines = 1)
                }
            }
        }
    }
    MqNote(if (s.calendar.isEmpty()) "The academic calendar hasn't been synced yet, so classes come from your weekly timetable." else "Day labels come from VTOP's academic calendar and classes from your weekly timetable, so the two can differ.")
}

@Composable private fun DayCell(d: LocalDate, t: Tone, on: Boolean, today: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val fill by quickColor(if (on) Color.White else if (t == Tone.HOLIDAY || t == Tone.EXAM || t == Tone.EVENT) t.color.copy(alpha = 0.14f) else Color.Transparent)
    Box(modifier.press("${d.format(examDateFmt)}, ${t.label}", depth = 0.82f, onClick = onClick).semantics { selected = on }.padding(horizontal = 2.dp).height(46.dp).clip(RoundedCornerShape(14.dp)).background(fill)
        .then(if (today && !on) Modifier.border(1.5.dp, Color.White, RoundedCornerShape(14.dp)) else Modifier), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text("${d.dayOfMonth}", style = mq(15.sp, if (on) FontWeight.Bold else FontWeight.Medium, if (on) Mq.ink else if (t == Tone.NONE) Mq.dim else Mq.fg, 19.sp))
            Box(Modifier.padding(top = 2.dp).size(5.dp).clip(CircleShape).background(if (t == Tone.NONE) Color.Transparent else if (on) mix(t.color, Color.Black, 0.35f) else t.color))
        }
    }
}

// ---------------------------------------------------------------- Exams
@Composable internal fun Exams(s: CollegeSnapshot, now: LocalDateTime) {
    BarSpace()
    StaleNote(s, Dataset.EXAMS)
    if (s.exams.isEmpty()) { MqEmpty(Art.EXAMS, "No exam dates yet", "Your tickets will show up here with date, room and seat once VTOP publishes the schedule and you sync."); return }
    s.exams.groupBy { it.examType.ifBlank { "Exams" } }.forEach { (type, rows) ->
        val left = rows.count { e -> examEnd(e)?.isAfter(now) != false }
        MqSection(type, if (left == 0) "All ${rows.size} done" else "$left of ${plural(rows.size, "paper")} to go")
        Column(Modifier.padding(horizontal = Edge), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            rows.sortedWith(compareBy(nullsLast()) { it.date }).forEachIndexed { i, e -> Box(Modifier.enter(i)) { Ticket(s, e, examEnd(e)?.isBefore(now) == true) } }
        }
    }
    MqNote("Seat number and position come from VTOP's exam schedule.")
}

/** Admit-one style ticket: coloured date stub, perforation with punched notches, then seat details. */
@Composable private fun Ticket(s: CollegeSnapshot, e: ExamSlot, done: Boolean) {
    val c = if (done) Color(0xFF55555B) else hue(s, e.courseCode); val stub = 86.dp
    Row(Modifier.fillMaxWidth().alpha(if (done) 0.6f else 1f).height(IntrinsicSize.Min).clip(RoundedCornerShape(20.dp)).background(Mq.card).drawBehind {
        val w = stub.toPx(); val r = 9.dp.toPx()
        drawContext.canvas.save(); drawContext.canvas.clipRect(0f, 0f, w, size.height); drawPoster(c, e.courseCode.hashCode(), Color.Transparent); drawContext.canvas.restore()
        drawLine(Mq.bg, Offset(w, r * 1.7f), Offset(w, size.height - r), 3.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(5.dp.toPx(), 5.dp.toPx())))
        drawCircle(Mq.bg, r, Offset(w, 0f)); drawCircle(Mq.bg, r, Offset(w, size.height))
    }) {
        Column(Modifier.width(stub).fillMaxHeight(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            Text(e.date?.dayOfWeek?.short()?.uppercase() ?: "DATE", style = mq(12.sp, FontWeight.SemiBold))
            Text(e.date?.dayOfMonth?.toString() ?: "TBA", style = display(if (e.date == null) 20 else 31))
            e.date?.let { Text(it.month.getDisplayName(NameStyle.SHORT, Locale.getDefault()).uppercase(), style = mq(12.sp, FontWeight.SemiBold)) }
        }
        Column(Modifier.weight(1f).padding(start = 18.dp, end = 14.dp, top = 14.dp, bottom = 14.dp)) {
            Text(clean(s.course(e.courseCode)?.title ?: e.courseTitle ?: e.courseCode), style = mq(15.sp, FontWeight.SemiBold), maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(dots(e.courseCode, e.examTime ?: e.session), style = mq(12.5.sp, color = Mq.soft), modifier = Modifier.padding(top = 3.dp))
            e.reportingTime?.let { Text("Report by $it", style = mq(12.5.sp, FontWeight.Medium, Mq.amber), modifier = Modifier.padding(top = 2.dp)) }
            Row(Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                listOf("Room" to e.venue, "Seat" to e.seatNumber, "Position" to e.seatLocation).forEach { (k, v) -> if (!v.isNullOrBlank()) Column { Text(k, style = mq(11.sp, color = Mq.dim)); Text(v, style = mq(14.sp, FontWeight.Bold), maxLines = 1) } }
            }
        }
    }
}

// ---------------------------------------------------------------- Marks
@Composable internal fun Marks(s: CollegeSnapshot, vm: CollegeViewModel, onSyncMarks: (String) -> Unit) {
    // Own semester choice, independent of the app's semester: e.g. check last semester's marks the moment they are out.
    var semId by rememberSaveable { mutableStateOf(s.semester?.id) }
    val sems = s.semesters.ifEmpty { listOfNotNull(s.semester) }
    val chosen = sems.firstOrNull { it.id == semId } ?: s.semester
    val current = chosen?.id == s.semester?.id
    BarSpace()
    MqChips { sems.forEach { sem -> MqChip(shortSemester(sem.name), sem.id == chosen?.id) { semId = sem.id } } }
    if (current) StaleNote(s, Dataset.MARKS)
    val marks = s.marksFor(chosen?.id)
    val synced = s.marksSyncedAt[chosen?.id]?.let { "Updated ${it.atZone(vm.time.zone).format(syncFmt)}" }
    if (marks.isEmpty()) {
        MqEmpty(Art.MARKS, if (synced == null) "Not downloaded yet" else "No marks out yet", if (current) "Scores appear here as soon as they're published on VTOP." + (synced?.let { "\n$it" } ?: "") else "Syncing opens only the Marks page, so it's quick.", "Sync marks") { chosen?.let { onSyncMarks(it.id) } }
        return
    }
    // Subject names: from the marks page itself, else this semester's results, grade history or timetable.
    val titles = s.grades.associate { it.courseCode to it.title } + s.results.flatMap { r -> r.courses.map { it.code to it.title } } + s.courses.associate { it.code to it.title }
    val groups = marks.groupBy { it.courseCode to it.courseType }.toList()
    Row(Modifier.padding(start = Edge, end = Edge, top = 22.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Row { Text("Showing ", style = mq(15.5.sp, color = Mq.soft)); Text(plural(groups.size, "course"), style = mq(15.5.sp, FontWeight.Bold)) }
            synced?.let { Text(it, style = mq(12.5.sp, color = Mq.dim)) }
        }
        MqCta("Sync marks") { chosen?.let { onSyncMarks(it.id) } }
    }
    groups.forEachIndexed { i, (id, rows) ->
        key(chosen?.id, id) {
            val title = (if (current) s.course(id.first, id.second) else null)?.title ?: rows.firstNotNullOfOrNull { it.courseTitle } ?: titles[id.first] ?: id.first
            MarksCourse(s, i, id.first, id.second, clean(title), rows)
            if (i < groups.lastIndex) MqRule()
        }
    }
    MqNote("Points are what each score adds to the course total. Pending marks aren't counted as zero.")
}

@Composable private fun MarksCourse(s: CollegeSnapshot, i: Int, code: String, type: String?, title: String, rows: List<MarkComponent>) {
    var all by rememberSaveable { mutableStateOf(false) }
    val known = rows.filter { it.weighted != null }
    val got = known.sumOf { it.weighted!! }; val max = known.sumOf { it.weightage ?: 0.0 }
    Column(Modifier.enter(i).animateContentSize(spring(0.85f, 420f)).padding(horizontal = Edge, vertical = 18.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            CourseLogo(number(code), hue(s, code))
            Column(Modifier.weight(1f)) {
                Text(title, style = mq(15.5.sp, FontWeight.SemiBold), maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(dots(code, type?.let(::componentLabel), (rows.size - known.size).takeIf { it > 0 }?.let { "$it pending" }), style = mq(12.5.sp, color = Mq.dim), maxLines = 1)
            }
            if (max > 0) MqBadge("${trim(got)} / ${trim(max)}", if (got / max < 0.5) Mq.bad else if (got / max < 0.7) Color(0xFF9A6B00) else Mq.good)
        }
        Column(Modifier.padding(top = 14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) { (if (all) rows else rows.take(6)).chunked(3).forEach { ScoreLine(it) } }
        if (rows.size > 6) Text(if (all) "Show less" else "See all ${rows.size} marks", style = mq(14.sp, FontWeight.Medium), textAlign = TextAlign.Center, modifier = Modifier.press { all = !all }.fillMaxWidth().padding(top = 14.dp))
    }
}

@Composable private fun ScoreLine(line: List<MarkComponent>) {
    Row(horizontalArrangement = Arrangement.spacedBy(9.dp)) {
        line.forEach { m ->
            MqSlot(m.scored?.let { "${trim(it)} / ${m.maxMark?.let(::trim) ?: "?"}" } ?: m.weighted?.let(::trim) ?: "Pending",
                if (m.scored != null && m.weighted != null) "${trim(m.weighted!!)} of ${m.weightage?.let(::trim) ?: "?"} pts" else m.weightage?.let { "${trim(it)} pts" },
                Modifier.weight(1f), caption = m.title, color = if (m.scored == null && m.weighted == null) Mq.dim else Mq.fg)
        }
        repeat(3 - line.size) { Spacer(Modifier.weight(1f)) }
    }
}

// ---------------------------------------------------------------- GPA and CGPA predictor (REF-05)
/** Predicts the GPA of the semester before the selected one, and the CGPA once it is added to every earlier grade. */
@Composable internal fun Planner(vm: CollegeViewModel, ui: CollegeUi) {
    val s = ui.snapshot; val sem = predictionSemester(s); val name = sem?.let { shortSemester(it.name) } ?: "Semester"
    val courses = remember(s) { sem?.let { predictionCourses(s, it.id) }.orEmpty() }
    val (passFail, graded) = courses.partition { it.passFail }
    fun grade(c: PredictCourse) = ui.scenario[c.code] ?: c.actual?.takeIf { it in gradePoints }
    val chosen = graded.mapNotNull { c -> grade(c)?.let { c.credits to it } }
    val base = remember(s) { cgpaBase(s, graded.map { it.code }.toSet()) }
    val semGpa = gpa(chosen).gpa; val now = s.summary?.cgpa
    val after = if (chosen.isEmpty()) null else base?.let { predictedCgpa(it, chosen) }
    val gpaShown by animateFloatAsState((semGpa ?: 0.0).toFloat(), spring(0.8f, 120f), label = "gpa")
    val cgpaShown by animateFloatAsState((after ?: now ?: 0.0).toFloat(), spring(0.8f, 120f), label = "cgpa")
    val total = graded.sumOf { it.credits }
    Stage {
        Text("✦  $name  ✦", style = mq(13.sp, FontWeight.Medium), modifier = Modifier.padding(bottom = 12.dp))
        Row(Modifier.padding(horizontal = Edge).fillMaxWidth().height(IntrinsicSize.Min)) {
            Predicted("GPA", if (semGpa == null) "—" else "%.2f".format(gpaShown), semGpa != null, "${trim(chosen.sumOf { it.first })} of ${trim(total)} credits", Modifier.weight(1f))
            Box(Modifier.width(1.dp).fillMaxHeight().background(Color(0x33FFFFFF)))
            val delta = if (after != null && now != null) Math.round(after * 100) / 100.0 - now else null
            Predicted("CGPA", if (after == null && now == null) "—" else "%.2f".format(cgpaShown), after != null,
                when { delta == null -> "So far"; Math.abs(delta) < 0.005 -> "Same as now"; else -> "${if (delta > 0) "Up" else "Down"} %.2f from %.2f".format(Math.abs(delta), now) }, Modifier.weight(1f))
        }
    }
    if (graded.isEmpty()) { MqEmpty(Art.PLANNER, "No credits for $name", "HUB keeps each semester's credits once that semester has been synced. Open the semester menu at the top, switch to $name, then switch back."); return }
    MqChips(Modifier.padding(top = 16.dp)) {
        listOf("S", "A", "B").forEach { g -> MqChip("All $g", graded.all { grade(it) == g }) { graded.forEach { vm.setGrade(it.code, g) } } }
        if (ui.scenario.isNotEmpty()) MqChip("Clear", false, HubIcons.Undo) { vm.resetScenario() }
    }
    val marks = remember(s) { s.marksFor(sem?.id).groupBy { it.courseCode } }
    graded.forEachIndexed { i, c ->
        // Marks so far help with the guess; an embedded course has separate theory and lab totals, so it shows none.
        val rows = marks[c.code].orEmpty().filter { it.weighted != null }
        val soFar = if (rows.isEmpty() || rows.distinctBy { it.courseType }.size > 1) null else rows.sumOf { it.weightage ?: 0.0 }.let { out -> "${trim(rows.sumOf { it.weighted!! })} of ${trim(out)} ${if (out < 100) "so far" else "marks"}" }
        Column(Modifier.enter(i).padding(horizontal = Edge, vertical = 16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                CourseLogo(number(c.code), hue(s, c.code), 40.dp)
                Column(Modifier.weight(1f)) {
                    Text(clean(c.title), style = mq(15.sp, FontWeight.SemiBold), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(dots("${trim(c.credits)} ${if (c.credits == 1.0) "credit" else "credits"}", c.actual?.let { "VTOP grade $it" } ?: soFar), style = mq(12.5.sp, color = Mq.dim), maxLines = 1)
                }
            }
            Row(Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                scenarioGrades.forEach { g ->
                    val on = grade(c) == g; val shape = RoundedCornerShape(12.dp)
                    val fill by quickColor(if (on) Color.White else Mq.card)
                    Box(Modifier.weight(1f).press("Grade $g", Role.RadioButton, 0.84f) { vm.setGrade(c.code, g.takeUnless { on }) }.semantics { selected = on }.height(44.dp).clip(shape).background(fill).border(1.dp, if (on) Color.White else Mq.rim, shape), contentAlignment = Alignment.Center) {
                        Text(g, style = mq(15.sp, if (on) FontWeight.Bold else FontWeight.Medium, if (on) Mq.ink else Mq.fg))
                    }
                }
            }
        }
        if (i < graded.lastIndex) MqRule()
    }
    if (passFail.isNotEmpty()) MqNote("Pass or fail, so not in GPA or CGPA: " + passFail.joinToString { "${clean(it.title)} (${trim(it.credits)} cr)" } + ".")
    MqNote(when {
        base == null -> "Your CGPA or grade history hasn't synced, so only the GPA can be predicted. Run a full refresh to add it."
        base.exact -> "CGPA is worked out from your ${trim(base.credits)} graded credits so far, which match VTOP's %.2f. Pass/fail credits don't count.".format(now)
        else -> "Your grade history doesn't add up to VTOP's %.2f, so the predicted CGPA is approximate.".format(now)
    })
}

@Composable private fun Predicted(label: String, value: String, live: Boolean, sub: String, modifier: Modifier) {
    val pale = Color(0xFFD9CCFF)
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(label, style = mq(13.sp, FontWeight.Medium, pale))
        Text(value, style = display(38, if (live) Color(0xFFE6FF5C) else Color.White))
        Text(sub, style = mq(12.sp, color = pale), maxLines = 1)
    }
}

// ---------------------------------------------------------------- Grade history
private fun gradeColor(g: String?) = when (g) { "S", "A" -> Mq.good; "B", "C" -> Color(0xFF2F6FD6); "D", "E" -> Color(0xFF9A6B00); "F", "N" -> Mq.bad; else -> Color(0xFF55555B) }

@Composable internal fun GradeHistory(s: CollegeSnapshot) {
    val results = s.results.reversed(); val hasAll = s.grades.isNotEmpty()
    var index by rememberSaveable { mutableIntStateOf(0) }
    var open by remember { mutableStateOf<GradedCourse?>(null) }
    if (results.isEmpty() && !hasAll) { BarSpace(); StaleNote(s, Dataset.RESULTS); MqEmpty(Art.GRADES, "No results yet", "Semester results appear here after a full refresh, once they're published."); return }
    val i = index.coerceIn(0, results.size - if (hasAll) 0 else 1)
    val r = results.getOrNull(i); val cgpa = s.summary?.cgpa?.let { "%.2f".format(it) } ?: "—"
    Stage {
        if (r == null) Headline(cgpa, listOf("CGPA", "so", "far"))
        else Headline(r.portalGpa?.let { "%.2f".format(it) } ?: plural(r.courses.size, "course"), listOfNotNull("GPA".takeIf { r.portalGpa != null }) + shortSemester(r.semester.name).split(" "))
        Text(if (r == null) "✦  ${plural(s.grades.size, "attempt")}, all semesters  ✦" else "✦  ${trim(r.credits)} credits  ·  CGPA $cgpa  ✦", style = mq(13.sp, FontWeight.Medium), modifier = Modifier.padding(top = 16.dp))
    }
    MqChips(Modifier.padding(top = 16.dp)) {
        results.forEachIndexed { k, x -> MqChip(shortSemester(x.semester.name), k == i) { index = k } }
        if (hasAll) MqChip("All attempts", r == null) { index = results.size }
    }
    StaleNote(s, Dataset.RESULTS)
    MqSection(if (r == null) "All attempts" else "Course results", if (r != null) "Tap a course for its breakdown" else null)
    key(i) {
        Column(Modifier.padding(horizontal = Edge), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            r?.courses?.forEachIndexed { k, c -> ResultRow(s, k, c.code, c.title, dots(c.type?.let(::componentLabel), c.credits?.let { "${trim(it)} cr" }, c.grandTotal?.let { "${trim(it)} marks" }), c.grade) { open = c } }
            if (r == null) s.grades.forEachIndexed { k, g -> ResultRow(s, k, g.courseCode, g.title, dots(g.examMonth, g.credits?.let { "${trim(it)} cr" }), g.grade, null) }
        }
    }
    if (r != null && r.portalGpa == null) MqNote("VTOP's GPA for this semester isn't in yet. Run a full refresh from the sync sheet.") else Spacer(Modifier.height(14.dp))
    open?.let { ResultSheet(it) { open = null } }
}

@Composable private fun ResultRow(s: CollegeSnapshot, i: Int, code: String, title: String, sub: String, grade: String?, onClick: (() -> Unit)?) {
    Row(Modifier.enter(i).then(if (onClick != null) Modifier.press("Open $title", depth = 0.97f, onClick = onClick) else Modifier).fillMaxWidth().mqCard(20.dp).padding(12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(13.dp)) {
        CourseLogo(number(code), hue(s, code), 48.dp)
        Column(Modifier.weight(1f)) {
            Text(clean(title), style = mq(14.5.sp, FontWeight.SemiBold), maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(sub, style = mq(12.5.sp, color = Mq.dim), maxLines = 1, modifier = Modifier.padding(top = 2.dp))
        }
        MqBadge(grade ?: "—", gradeColor(grade), size = 17.sp)
    }
}

@Composable private fun ResultSheet(c: GradedCourse, onClose: () -> Unit) {
    MqSheet(clean(c.title), dots(c.code, c.type?.let(::componentLabel), c.credits?.let { "${trim(it)} ${if (it == 1.0) "credit" else "credits"}" }), onClose, trailing = { MqBadge(c.grade ?: "—", gradeColor(c.grade), size = 20.sp) }) {
        if (c.components.isEmpty()) Text("No mark breakdown was published for this course.", style = mq(14.sp, color = Mq.soft))
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) { c.components.chunked(3).forEach { ScoreLine(it) } }
        c.grandTotal?.let { Row(Modifier.padding(top = 18.dp).fillMaxWidth().mqCard(16.dp, Mq.raised).padding(14.dp)) { Text("Total", style = mq(15.sp, FontWeight.SemiBold), modifier = Modifier.weight(1f)); Text(trim(it), style = mq(15.sp, FontWeight.Bold)) } }
        if (c.ranges.isNotEmpty()) {
            Text("Grade ranges", style = mq(14.sp, FontWeight.SemiBold, Mq.soft), modifier = Modifier.padding(top = 20.dp, bottom = 8.dp))
            Column(Modifier.fillMaxWidth().mqCard(18.dp, Mq.raised)) { c.ranges.forEachIndexed { i, g -> MqFact(g.grade, g.range, if (g.grade == c.grade) Mq.goodText else Mq.fg, i < c.ranges.lastIndex) } }
        }
    }
}
