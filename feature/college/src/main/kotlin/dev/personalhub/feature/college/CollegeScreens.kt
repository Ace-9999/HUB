package dev.personalhub.feature.college

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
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
private val syncFmt = DateTimeFormatter.ofPattern("d MMM, h:mm a")
private val palette @Composable get() = listOf(Hub.colors.lime, Hub.colors.mint, Hub.colors.cyan, Hub.colors.peach, Hub.colors.apricot, Hub.colors.lavender)
@Composable private fun courseColor(s: CollegeSnapshot, code: String): Color {
    val codes = s.courses.map { it.code }.plus(s.meetings.map { it.courseCode }).distinct()
    return palette[(codes.indexOf(code).coerceAtLeast(0)) % palette.size]
}

/** College destination body. [onConnect] opens the owner-operated portal sync (optional semester). */
@Composable fun CollegeContent(vm: CollegeViewModel, page: CollegePage, onPage: (CollegePage) -> Unit, onConnect: (String?, Boolean) -> Unit,
    onPartial: (PartialSync, String?) -> Unit = { _, _ -> }) {
    val ui by vm.state.collectAsStateWithLifecycle()
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        if (page != CollegePage.OVERVIEW) ScreenTitle(page.title, onBack = { onPage(CollegePage.OVERVIEW) }, back = HubIcons.Back,
            subtitle = ui.snapshot.semester?.name)
        if (!ui.loaded) return@Column
        if (!ui.snapshot.connected && page != CollegePage.CALENDAR) { ConnectCard(onConnect); return@Column }
        when (page) {
            CollegePage.OVERVIEW -> Overview(vm, ui, onPage, onConnect)
            CollegePage.TIMETABLE -> Timetable(ui.snapshot)
            CollegePage.ATTENDANCE -> Attendance(vm, ui) { onPartial(PartialSync.BIOMETRIC, null) }
            CollegePage.CALENDAR -> AcademicCalendar(ui.snapshot, vm)
            CollegePage.MARKS -> Marks(ui.snapshot, vm) { onPartial(PartialSync.MARKS, it) }
            CollegePage.EXAMS -> Exams(ui.snapshot, vm)
            CollegePage.HISTORY -> GradeHistory(ui.snapshot)
            CollegePage.CGPA -> Cgpa(vm, ui)
        }
    }
}

@Composable private fun ConnectCard(onConnect: (String?, Boolean) -> Unit) {
    HubPanel(padding = 22.dp) {
        Pill("VTOP · CHENNAI", Hub.colors.lime)
        Text("Connect your college account", style = MaterialTheme.typography.displaySmall, color = Hub.colors.ink)
        Text("Sign in once with your VTOP username and password. HUB keeps them encrypted on this phone and uses them only to sign in to the official portal when you sync.",
            style = MaterialTheme.typography.bodyLarge, color = Hub.colors.inkSoft)
        HubButton("Connect VTOP", { onConnect(null, true) }, Modifier.fillMaxWidth(), trailingIcon = HubIcons.Arrow)
        Text("Timetable, attendance, marks and grade history are saved on this device for offline use.", style = MaterialTheme.typography.bodySmall,
            color = Hub.colors.inkSoft, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
    }
}

// ---------------------------------------------------------------- Overview
@Composable private fun Overview(vm: CollegeViewModel, ui: CollegeUi, onPage: (CollegePage) -> Unit, onConnect: (String?, Boolean) -> Unit) {
    val s = ui.snapshot
    val sum = s.summary
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
        BigStat("CGPA", sum?.cgpa?.let { "%.2f".format(it) } ?: "—")
        BigStat("Credits", sum?.creditsEarned?.let { trim(it) } ?: "—", caption = "earned")
        val low = s.attendance.count { (it.percent ?: 100.0) < ui.target }
        BigStat("Low att.", if (s.attendance.isEmpty()) "—" else low.toString(), caption = "below ${ui.target}%")
    }
    UpcomingClasses(vm, s) { onPage(CollegePage.TIMETABLE) }
    // Liquid-glass section: a faint blue/teal glow behind gives the translucent tiles something to show through.
    val dark = Hub.colors.dark
    Column(Modifier.fillMaxWidth().drawBehind {
        val b = Offset(size.width * 0.25f, size.height * 0.3f); val r1 = size.width * 0.75f
        drawCircle(Brush.radialGradient(listOf(GlassBlue.copy(alpha = if (dark) 0.30f else 0.16f), Color.Transparent), b, r1), r1, b)
        val g = Offset(size.width * 0.8f, size.height * 0.72f); val r2 = size.width * 0.65f
        drawCircle(Brush.radialGradient(listOf(Color(0xFF93E3EA).copy(alpha = if (dark) 0.18f else 0.38f), Color.Transparent), g, r2), r2, g)
    }, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Tile("Attendance", HubIcons.Check, Modifier.weight(1f)) { onPage(CollegePage.ATTENDANCE) }
            Tile("Calendar", HubIcons.Calendar, Modifier.weight(1f)) { onPage(CollegePage.CALENDAR) }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Tile("Marks", HubIcons.Chart, Modifier.weight(1f)) { onPage(CollegePage.MARKS) }
            Tile("Exams", HubIcons.Edit, Modifier.weight(1f)) { onPage(CollegePage.EXAMS) }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Tile("CGPA", HubIcons.Sparkle, Modifier.weight(1f)) { onPage(CollegePage.CGPA) }
            Tile("Grades", HubIcons.School, Modifier.weight(1f)) { onPage(CollegePage.HISTORY) }
        }
        SyncCard(vm, s, onConnect)
    }
}

private val GlassBlue = Color(0xFF5560FF)

/** Frosted translucent panel: white-tinted gradient, bright rim, soft top-left sheen and a drop shadow. */
@Composable private fun Modifier.glass(shape: Shape = RoundedCornerShape(22.dp)): Modifier {
    val dark = Hub.colors.dark
    val fill = if (dark) listOf(Color.White.copy(alpha = 0.16f), Color.White.copy(alpha = 0.05f), Color.White.copy(alpha = 0.09f))
        else listOf(Color.White.copy(alpha = 0.85f), Color.White.copy(alpha = 0.5f), Color.White.copy(alpha = 0.68f))
    // No elevation shadow: it would show through the translucent fill as a dark inner box.
    return this.clip(shape).background(Brush.linearGradient(fill))
        .drawBehind {
            drawRect(Brush.radialGradient(listOf(Color.White.copy(alpha = if (dark) 0.16f else 0.5f), Color.Transparent), Offset(size.width * 0.15f, 0f), size.width * 0.7f))
            drawLine(Color.White.copy(alpha = if (dark) 0.4f else 0.95f), Offset(size.width * 0.08f, 1.dp.toPx()), Offset(size.width * 0.92f, 1.dp.toPx()), 1.dp.toPx())
        }
        .border(1.dp, if (dark) Color.White.copy(alpha = 0.22f) else Color.Black.copy(alpha = 0.12f), shape)
}

@Composable private fun Tile(label: String, icon: ImageVector, modifier: Modifier, onClick: () -> Unit) {
    val c = Hub.colors
    val chip = RoundedCornerShape(13.dp)
    Column(modifier.glass().clickable(role = Role.Button, onClickLabel = "Open $label", onClick = onClick).padding(16.dp), verticalArrangement = Arrangement.spacedBy(20.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(42.dp).clip(chip).background(if (c.dark) Color.White.copy(alpha = 0.12f) else Color.Black.copy(alpha = 0.06f))
                .border(1.dp, if (c.dark) Color.White.copy(alpha = 0.25f) else Color.Black.copy(alpha = 0.12f), chip), contentAlignment = Alignment.Center) {
                Icon(icon, null, tint = c.ink, modifier = Modifier.size(22.dp))
            }
            Spacer(Modifier.weight(1f))
            Icon(HubIcons.Arrow, null, tint = c.inkSoft, modifier = Modifier.size(20.dp))
        }
        Text(label, style = MaterialTheme.typography.titleLarge, color = c.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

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

/** Compact sync card: last sync, semester and the two sync buttons. Everything else lives in the details popup (tap the card). */
@Composable private fun SyncCard(vm: CollegeViewModel, s: CollegeSnapshot, onConnect: (String?, Boolean) -> Unit) {
    var details by remember { mutableStateOf(false) }
    val c = Hub.colors
    Column(Modifier.fillMaxWidth().glass().clickable(onClickLabel = "Sync details") { details = true }.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Portal sync", style = MaterialTheme.typography.titleLarge, color = c.ink, modifier = Modifier.weight(1f))
            Text("Details", style = MaterialTheme.typography.labelLarge, color = c.ink, modifier = Modifier.clip(CircleShape)
                .background(if (c.dark) Color.White.copy(alpha = 0.08f) else Color.White.copy(alpha = 0.6f))
                .border(1.dp, if (c.dark) Color.White.copy(alpha = 0.3f) else Color.Black.copy(alpha = 0.2f), CircleShape).padding(horizontal = 12.dp, vertical = 5.dp))
        }
        Text(s.syncedAt?.let { "Last sync ${it.atZone(vm.time.zone).format(syncFmt)}" } ?: "Never synced", style = MaterialTheme.typography.bodyMedium, color = c.ink)
        s.semester?.let { Text(it.name, style = MaterialTheme.typography.bodyMedium, color = c.inkSoft) }
        Row(Modifier.padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            GlassButton("Sync now", true, Modifier.weight(1f)) { onConnect(s.semester?.id, false) }
            GlassButton("Full refresh", false, Modifier.weight(1f)) { onConnect(s.semester?.id, true) }
        }
    }
    if (details) SyncDetailsDialog(vm, s, onConnect) { details = false }
}

@Composable private fun GlassButton(label: String, primary: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val c = Hub.colors
    val shape = RoundedCornerShape(14.dp)
    Box(modifier.height(46.dp).clip(shape).background(if (primary) (if (c.dark) GlassBlue else Color(0xFF2E2BFF)).copy(alpha = 0.9f) else if (c.dark) Color.White.copy(alpha = 0.08f) else Color.White.copy(alpha = 0.6f))
        .border(1.dp, if (primary || c.dark) Color.White.copy(alpha = 0.32f) else Color.Black.copy(alpha = 0.18f), shape)
        .clickable(role = Role.Button, onClick = onClick), contentAlignment = Alignment.Center) {
        Text(label, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = if (primary) Color.White else c.ink, maxLines = 1)
    }
}

@Composable private fun SyncDetailsDialog(vm: CollegeViewModel, s: CollegeSnapshot, onConnect: (String?, Boolean) -> Unit, onClose: () -> Unit) {
    var confirm by remember { mutableStateOf(false) }
    androidx.compose.ui.window.Dialog(onDismissRequest = onClose) {
        HubPanel(padding = 18.dp) {
            Column(Modifier.heightIn(max = 640.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Portal sync", style = MaterialTheme.typography.titleLarge, color = Hub.colors.ink, modifier = Modifier.weight(1f))
                    Pill(s.syncedAt?.let { "Synced" } ?: "Never", Hub.colors.mint)
                }
                s.syncedAt?.let { Text("Last sync ${it.atZone(vm.time.zone).format(syncFmt)}", style = MaterialTheme.typography.bodyMedium, color = Hub.colors.inkSoft) }
                s.statuses.sortedBy { it.dataset.ordinal }.forEach { st ->
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Pill(st.state.name.lowercase().replaceFirstChar(Char::uppercase), when (st.state) { ImportState.OK -> Hub.colors.mint; ImportState.EMPTY -> Hub.colors.raised; ImportState.FAILED -> Hub.colors.peach; ImportState.SKIPPED -> Hub.colors.lavender })
                        Text("${st.dataset.label} · ${st.detail}", style = MaterialTheme.typography.bodySmall, color = Hub.colors.ink, modifier = Modifier.weight(1f))
                    }
                }
                Text("Imported values are unverified until you compare them with the portal once.", style = MaterialTheme.typography.bodySmall, color = Hub.colors.inkSoft)
                if (s.semesters.size > 1) {
                    Text("SEMESTER", style = MaterialTheme.typography.labelLarge, color = Hub.colors.ink)
                    PillTabs(s.semesters.map { it.name }, s.semesters.indexOfFirst { it.id == s.semester?.id }, { onClose(); onConnect(s.semesters[it].id, true) }, color = Hub.colors.cyan)
                }
                Text("Sync now refreshes timetable, attendance, marks (this and last semester), Biometric Info and exams. Grade history and the academic calendar refresh on semester change or Full refresh.",
                    style = MaterialTheme.typography.bodySmall, color = Hub.colors.inkSoft)
                HubButton(if (confirm) "Confirm disconnect" else "Disconnect", { if (confirm) { onClose(); vm.disconnect { dev.personalhub.feature.college.SessionHooks.clear() } } else confirm = true },
                    Modifier.fillMaxWidth(), tone = ButtonTone.Danger)
                if (confirm) Text("Disconnect deletes saved academic data from this device, signs the portal session out and forgets your saved VTOP login.", style = MaterialTheme.typography.bodySmall, color = Hub.colors.danger)
            }
        }
    }
}
/** App-provided hook so the feature can clear the portal session without depending on the WebView module. */
object SessionHooks { var clear: () -> Unit = {} }

// ---------------------------------------------------------------- Timetable (REF-03)
private val weekDays = listOf(DayOfWeek.MONDAY, DayOfWeek.TUESDAY, DayOfWeek.WEDNESDAY, DayOfWeek.THURSDAY, DayOfWeek.FRIDAY, DayOfWeek.SATURDAY)

@Composable private fun Timetable(s: CollegeSnapshot) {
    if (s.meetings.isEmpty()) { EmptyState("No timetable", "The last sync found no timetable grid for this semester."); return }
    val days = weekDays.filter { d -> d != DayOfWeek.SATURDAY || s.meetingsOn(d).isNotEmpty() }
    val first = s.meetings.minOf { it.start }.hour
    val last = (s.meetings.maxOf { it.end }.let { if (it.minute > 0) it.hour + 1 else it.hour }).coerceAtLeast(first + 1)
    // Fixed hour width so every block is wide enough for its course code; the grid scrolls sideways.
    val hourWidth = 72.dp
    val rowHeight = 68.dp
    val gridWidth = hourWidth * (last - first)
    val scroll = rememberScrollState()
    HubPanel(padding = 0.dp) {
        Row {
            Column(Modifier.width(34.dp)) {
                Spacer(Modifier.height(30.dp))
                days.forEach { d ->
                    HubDivider()
                    Box(Modifier.fillMaxWidth().height(rowHeight), contentAlignment = Alignment.Center) {
                        Text(d.getDisplayName(NameStyle.SHORT, Locale.getDefault()).take(2), style = MaterialTheme.typography.titleSmall, color = Hub.colors.ink)
                    }
                }
            }
            Box(Modifier.width(Hub.Stroke).height(30.dp + (rowHeight + Hub.Stroke) * days.size).background(Hub.colors.outline))
            Column(Modifier.weight(1f).horizontalScroll(scroll)) {
                Row(Modifier.width(gridWidth + 8.dp).height(30.dp), verticalAlignment = Alignment.CenterVertically) {
                    (first until last).forEach { h ->
                        Text(java.time.LocalTime.of(h, 0).format(DateTimeFormatter.ofPattern("h a")), style = MaterialTheme.typography.labelSmall,
                            color = Hub.colors.inkSoft, modifier = Modifier.width(hourWidth).padding(start = 4.dp))
                    }
                }
                days.forEach { d ->
                    Box(Modifier.width(gridWidth + 8.dp).height(Hub.Stroke).background(Hub.colors.outline))
                    Box(Modifier.width(gridWidth + 8.dp).height(rowHeight)) {
                        // faint hour guides
                        (1 until last - first).forEach { i -> Box(Modifier.offset(x = hourWidth * i).width(1.dp).fillMaxHeight().background(Hub.colors.dot)) }
                        s.meetingsOn(d).forEach { m ->
                            val startMin = m.start.toSecondOfDay() / 60f - first * 60
                            val lenMin = Duration.between(m.start, m.end).toMinutes().toFloat()
                            val lab = componentOf(m.component) == "LAB"
                            val shape = RoundedCornerShape(7.dp)
                            Box(Modifier.offset(x = hourWidth * (startMin / 60f) + 2.dp, y = if (lab) 36.dp else 6.dp)
                                .width(hourWidth * (lenMin / 60f) - 4.dp).height(26.dp)
                                .clip(shape).background(courseColor(s, m.courseCode)).border(1.5.dp, Hub.colors.outline, shape)
                                .semantics { contentDescription = "${m.courseCode} ${componentLabel(m.component)} ${m.start.format(timeFmt)}" },
                                contentAlignment = Alignment.Center) {
                                Text(m.courseCode, style = MaterialTheme.typography.labelSmall, color = Hub.colors.onAccent, maxLines = 1, softWrap = false,
                                    overflow = TextOverflow.Clip, modifier = Modifier.padding(horizontal = 3.dp))
                            }
                        }
                    }
                }
            }
        }
    }
    Text("Upper row: theory · lower row: lab. Swipe the grid sideways for later hours.", style = MaterialTheme.typography.bodySmall, color = Hub.colors.inkSoft)
    var dayIndex by rememberSaveable { mutableIntStateOf(days.indexOf(LocalDate.now().dayOfWeek).coerceAtLeast(0)) }
    SectionHeader("Day view")
    PillTabs(days.map { it.getDisplayName(NameStyle.SHORT, Locale.getDefault()) }, dayIndex, { dayIndex = it }, color = Hub.colors.lime)
    val list = s.meetingsOn(days[dayIndex.coerceIn(0, days.lastIndex)])
    if (list.isEmpty()) EmptyState("Free day", "No classes in the weekly timetable.")
    list.forEach { m -> MeetingRow(s, m) }
}

@Composable private fun MeetingRow(s: CollegeSnapshot, m: ClassMeeting) {
    val course = s.course(m.courseCode, m.component)
    HubSurface(Modifier.fillMaxWidth(), shadow = 3.dp) {
      Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        // Each card is as tall as its content; the colour bar follows the card's height.
        Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.Top) {
            Column(Modifier.width(66.dp)) {
                Text(m.start.format(timeFmt), style = MaterialTheme.typography.titleSmall, color = Hub.colors.ink)
                Text(m.end.format(timeFmt), style = MaterialTheme.typography.bodySmall, color = Hub.colors.inkSoft)
            }
            Box(Modifier.width(6.dp).fillMaxHeight().clip(RoundedCornerShape(3.dp)).background(courseColor(s, m.courseCode)).border(1.dp, Hub.colors.outline, RoundedCornerShape(3.dp)))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(course?.title ?: m.courseCode, style = MaterialTheme.typography.titleMedium, color = Hub.colors.ink, modifier = Modifier.weight(1f))
                    // Book = theory, computer = lab (replaces the "Theory"/"Lab" bubble).
                    val lab = componentOf(m.component) == "LAB"
                    Icon(if (lab) HubIcons.Computer else HubIcons.Book, componentLabel(m.component), tint = Hub.colors.ink, modifier = Modifier.padding(top = 2.dp).size(18.dp))
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Pill(m.courseCode, courseColor(s, m.courseCode), small = true)
                    m.venue?.let { Pill(it, Hub.colors.surface, small = true) }
                }
            }
        }
        // Slot · faculty · credits across the full width of the card (under the time too).
        listOfNotNull((course?.slot ?: m.slot).takeIf { it.isNotBlank() }?.let { "Slot $it" }, course?.faculty?.takeIf { it.isNotBlank() },
            course?.credits?.let { "${trim(it)} ${if (it == 1.0) "credit" else "credits"}" }).takeIf { it.isNotEmpty() }?.let {
            HubDivider()
            Text(it.joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = Hub.colors.inkSoft)
        }
      }
    }
}

// ---------------------------------------------------------------- Attendance
@Composable private fun Attendance(vm: CollegeViewModel, ui: CollegeUi, onBiometricSync: () -> Unit) {
    val s = ui.snapshot
    var bio by rememberSaveable { mutableStateOf(false) }
    HubSurface(Modifier.fillMaxWidth(), color = Hub.colors.lavender, shadow = 3.dp, onClick = { bio = true }, onClickLabel = "Open biometric info") {
        Row(Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Icon(HubIcons.Fingerprint, null, tint = Hub.colors.onAccent, modifier = Modifier.size(26.dp))
            Column(Modifier.weight(1f)) {
                Text("Biometric info", style = MaterialTheme.typography.titleMedium, color = Hub.colors.onAccent)
                Text(s.biometric?.let { b -> if (b.rows.isEmpty()) "Not found yet" else "${b.rows.size} entries · synced ${b.syncedAt.atZone(vm.time.zone).format(syncFmt)}" } ?: "Tap to view or sync",
                    style = MaterialTheme.typography.bodySmall, color = Hub.colors.onAccent)
            }
            Icon(HubIcons.Arrow, null, tint = Hub.colors.onAccent, modifier = Modifier.size(20.dp))
        }
    }
    if (bio) BiometricDialog(s.biometric, vm, onBiometricSync) { bio = false }
    Text("TARGET", style = MaterialTheme.typography.labelLarge, color = Hub.colors.ink)
    val targets = listOf(75, 80, 85, 90)
    ChoiceCells(targets.map { "$it%" }, targets.indexOf(ui.target).takeIf { it >= 0 }, { vm.setTarget(targets[it]) }, description = "Attendance target")
    staleNote(s, Dataset.ATTENDANCE)
    if (s.attendance.isEmpty()) { EmptyState("No attendance yet", "The portal returned no attendance rows for this semester."); return }
    s.attendance.sortedBy { it.percent ?: 101.0 }.forEach { a ->
        val pct = a.percent
        val plan = attendancePlan(a.attended, a.total, ui.target)
        val color = when { pct == null -> Hub.colors.raised; pct < ui.target -> Hub.colors.peach; pct < ui.target + 5 -> Hub.colors.apricot; else -> Hub.colors.mint }
        HubPanel {
            Row(verticalAlignment = Alignment.Top) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(a.courseTitle ?: s.course(a.courseCode, a.type)?.title ?: a.courseCode, style = MaterialTheme.typography.titleLarge, color = Hub.colors.ink)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) { Pill(a.courseCode, Hub.colors.cyan); if (a.type.isNotBlank()) Pill(componentLabel(a.type), Hub.colors.mint) }
                }
                Column(horizontalAlignment = Alignment.End) {
                    Text(pct?.let { "%.0f%%".format(Math.floor(it)) } ?: "—", style = MaterialTheme.typography.displaySmall, color = Hub.colors.ink)
                    a.portalPercent?.let { Text("portal $it%", style = MaterialTheme.typography.labelSmall, color = Hub.colors.inkSoft) }
                }
            }
            HubBar(((pct ?: 0.0) / 100).toFloat(), color = color)
            Text("${a.attended} of ${a.total} attended · " + when {
                a.total == 0 -> "no classes recorded yet"
                plan.mustAttend > 0 -> "attend the next ${plan.mustAttend} to reach ${ui.target}%"
                plan.canSkip > 0 -> "can miss ${plan.canSkip} and stay at ${ui.target}%"
                else -> "on the edge — don't miss the next class"
            }, style = MaterialTheme.typography.bodyMedium, color = Hub.colors.ink)
        }
    }
    Text("Percentages here are floor(attended ÷ total); the portal may round differently and its value is shown as “portal”.", style = MaterialTheme.typography.bodySmall, color = Hub.colors.inkSoft)
}

/** Academics -> Biometric Info as a pop-up table with its own short sync. */
@Composable private fun BiometricDialog(log: BiometricLog?, vm: CollegeViewModel, onSync: () -> Unit, onClose: () -> Unit) {
    androidx.compose.ui.window.Dialog(onDismissRequest = onClose) {
        HubPanel(padding = 18.dp) {
            Column(Modifier.heightIn(max = 620.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Icon(HubIcons.Fingerprint, null, tint = Hub.colors.ink, modifier = Modifier.size(24.dp))
                    Text("Biometric info", style = MaterialTheme.typography.titleLarge, color = Hub.colors.ink, modifier = Modifier.weight(1f))
                }
                Text(log?.let { "Synced ${it.syncedAt.atZone(vm.time.zone).format(syncFmt)} · from VTOP Academics → Biometric Info" } ?: "Not synced yet. The sync opens only Biometric Info, so it's quick.",
                    style = MaterialTheme.typography.bodySmall, color = Hub.colors.inkSoft)
                when {
                    log == null -> {}
                    log.rows.isEmpty() -> Text(log.note ?: "No biometric entries were found.", style = MaterialTheme.typography.bodyMedium, color = Hub.colors.ink)
                    else -> Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        log.rows.forEach { row ->
                            HubSurface(Modifier.fillMaxWidth(), shadow = 2.dp) {
                                Column(Modifier.fillMaxWidth().padding(10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    // First column (usually the date) as the heading, the rest as label: value lines.
                                    Text(row.firstOrNull().orEmpty().ifBlank { "—" }, style = MaterialTheme.typography.titleSmall, color = Hub.colors.ink)
                                    row.drop(1).forEachIndexed { i, v -> if (v.isNotBlank()) Row {
                                        Text(log.headers.getOrNull(i + 1).orEmpty(), style = MaterialTheme.typography.labelMedium, color = Hub.colors.inkSoft, modifier = Modifier.weight(1f))
                                        Text(v, style = MaterialTheme.typography.bodyMedium, color = Hub.colors.ink, textAlign = TextAlign.End, modifier = Modifier.weight(1.4f))
                                    } }
                                }
                            }
                        }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    HubButton("Sync biometric", { onClose(); onSync() }, Modifier.weight(1f), icon = HubIcons.Sync, compact = true)
                    HubButton("Close", onClose, tone = ButtonTone.Plain, compact = true)
                }
            }
        }
    }
}

@Composable private fun staleNote(s: CollegeSnapshot, d: Dataset) {
    val st = s.statuses.firstOrNull { it.dataset == d } ?: return
    if (st.state == ImportState.FAILED) HubPanel(color = Hub.colors.apricot, padding = 12.dp) {
        Text("Last ${d.label.lowercase()} sync failed (${st.detail}). Showing the previously saved copy.", style = MaterialTheme.typography.bodyMedium, color = Hub.colors.onAccent)
    }
}

// ---------------------------------------------------------------- Calendar (REF-04)
@Composable private fun AcademicCalendar(s: CollegeSnapshot, vm: CollegeViewModel) {
    val today = vm.time.today()
    var month by rememberSaveable { mutableStateOf(YearMonth.from(today).toString()) }
    var selected by rememberSaveable { mutableStateOf(today.toString()) }
    val ym = YearMonth.parse(month)
    val sel = LocalDate.parse(selected)
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally), verticalAlignment = Alignment.CenterVertically) {
        HubIconButton(HubIcons.Back, "Previous month", { month = ym.minusMonths(1).toString() })
        HubSurface(color = Hub.colors.lime, radius = 50.dp, shadow = 3.dp) {
            Text("${ym.month.getDisplayName(NameStyle.FULL, Locale.getDefault())} ${ym.year}", style = MaterialTheme.typography.titleLarge, color = Hub.colors.onAccent, modifier = Modifier.padding(horizontal = 18.dp, vertical = 8.dp))
        }
        HubIconButton(HubIcons.Arrow, "Next month", { month = ym.plusMonths(1).toString() })
    }
    HubPanel(padding = 0.dp) {
        Row(Modifier.fillMaxWidth().background(Hub.colors.lavender)) {
            DayOfWeek.entries.forEach { d -> Text(d.getDisplayName(NameStyle.SHORT, Locale.getDefault()), style = MaterialTheme.typography.labelMedium, color = Hub.colors.onAccent, textAlign = TextAlign.Center, modifier = Modifier.weight(1f).padding(vertical = 8.dp)) }
        }
        val start = ym.atDay(1).minusDays((ym.atDay(1).dayOfWeek.value - 1).toLong())
        (0 until 6).forEach { week ->
            val rowStart = start.plusDays(week * 7L)
            if (week == 5 && rowStart.month != ym.month) return@forEach
            HubDivider()
            Row(Modifier.fillMaxWidth().height(52.dp)) {
                (0 until 7).forEach { i ->
                    val date = rowStart.plusDays(i.toLong())
                    val inMonth = date.month == ym.month
                    val weekend = date.dayOfWeek == DayOfWeek.SATURDAY || date.dayOfWeek == DayOfWeek.SUNDAY
                    val portal = s.relevantCalendarOn(date)
                    val kinds = portal.map { it.kind }.toSet()
                    val hasExam = s.examsOn(date).isNotEmpty()
                    val fill = when {
                        !inMonth -> Hub.colors.surface
                        hasExam || CalendarKind.EXAM in kinds -> Hub.colors.lime
                        CalendarKind.HOLIDAY in kinds -> Hub.colors.peach
                        CalendarKind.INSTRUCTIONAL in kinds -> Hub.colors.cyan
                        portal.isNotEmpty() -> Hub.colors.lavender
                        s.calendar.isEmpty() && !weekend && s.meetingsOn(date.dayOfWeek).isNotEmpty() -> Hub.colors.cyan
                        weekend -> Hub.colors.apricot
                        else -> Hub.colors.surface
                    }
                    Box(Modifier.weight(1f).fillMaxHeight().background(fill).clickable(role = Role.Button, onClickLabel = date.toString()) { selected = date.toString() }, contentAlignment = Alignment.Center) {
                        val mark = when { date == sel -> Hub.colors.ink; date == today -> Hub.colors.danger; else -> null }
                        Box(Modifier.size(36.dp).then(if (mark != null) Modifier.border(2.dp, mark, CircleShape) else Modifier), contentAlignment = Alignment.Center) {
                            Text(date.dayOfMonth.toString(), style = MaterialTheme.typography.titleSmall, color = if (inMonth) Hub.colors.onAccent.takeIf { fill != Hub.colors.surface } ?: Hub.colors.ink else Hub.colors.inkSoft)
                        }
                    }
                    if (i < 6) Box(Modifier.width(1.dp).fillMaxHeight().background(Hub.colors.outline.copy(alpha = 0.4f)))
                }
            }
        }
    }
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
        listOf(Hub.colors.cyan to "Instructional", Hub.colors.peach to "Holiday", Hub.colors.lime to "Exam", Hub.colors.lavender to "Other", Hub.colors.apricot to "Weekend").forEach { (c, l) ->
            Dot(c, 12.dp); Text(l, style = MaterialTheme.typography.bodySmall, color = Hub.colors.ink)
        }
    }
    val labels = s.relevantCalendarOn(sel)
    val exams = s.examsOn(sel)
    val holiday = labels.any { it.kind == CalendarKind.HOLIDAY }
    val classes = if (s.noClassesOn(sel) || exams.isNotEmpty()) emptyList() else s.meetingsOn(sel.dayOfWeek)
    HubCard(sel.format(DateTimeFormatter.ofPattern("EEEE, MMMM d")), trailing = {
        val first = labels.firstOrNull()
        if (first != null) Pill(kindLabel(first.kind), kindColor(first.kind))
        else Pill(if (classes.isEmpty()) "No classes" else "${classes.size} classes", if (classes.isEmpty()) Hub.colors.raised else Hub.colors.cyan)
    }) {
        labels.forEach { Text(it.label, style = MaterialTheme.typography.titleMedium, color = Hub.colors.ink) }
        exams.forEach { e -> Text("${e.examType} · ${s.course(e.courseCode)?.title ?: e.courseTitle ?: e.courseCode}${e.examTime?.let { " · $it" } ?: ""}", style = MaterialTheme.typography.bodyMedium, color = Hub.colors.ink) }
        if (classes.isEmpty() && (exams.isNotEmpty() || labels.any { it.kind == CalendarKind.EXAM })) Text("Exam day — no regular classes.", style = MaterialTheme.typography.bodyMedium, color = Hub.colors.ink)
        classes.forEach { m -> Text("${m.start.format(timeFmt)}  ${s.course(m.courseCode, m.component)?.title ?: m.courseCode} · ${componentLabel(m.component)}", style = MaterialTheme.typography.bodyMedium, color = Hub.colors.ink) }
        Text(when {
            s.calendar.isEmpty() -> "Academic calendar not synced yet; classes come from the weekly timetable."
            holiday -> "Holiday per the academic calendar - weekly classes hidden."
            labels.any { it.kind == CalendarKind.EXAM } -> "Exam day per the academic calendar - weekly classes hidden."
            else -> "Labels: VTOP academic calendar. Classes: weekly timetable."
        }, style = MaterialTheme.typography.bodySmall, color = Hub.colors.inkSoft)
    }
}

@Composable private fun kindColor(k: CalendarKind) = when (k) { CalendarKind.HOLIDAY -> Hub.colors.peach; CalendarKind.EXAM -> Hub.colors.lime; CalendarKind.INSTRUCTIONAL -> Hub.colors.cyan; CalendarKind.OTHER -> Hub.colors.lavender }
private fun kindLabel(k: CalendarKind) = when (k) { CalendarKind.HOLIDAY -> "Holiday"; CalendarKind.EXAM -> "Exam"; CalendarKind.INSTRUCTIONAL -> "Instructional"; CalendarKind.OTHER -> "Event" }

// ---------------------------------------------------------------- Exams
private val examDateFmt = DateTimeFormatter.ofPattern("EEE d MMM")
@Composable private fun Exams(s: CollegeSnapshot, vm: CollegeViewModel) {
    staleNote(s, Dataset.EXAMS)
    if (s.exams.isEmpty()) { EmptyState("No exams scheduled", "The portal hasn't published an exam schedule for this semester yet."); return }
    val today = vm.time.today()
    s.exams.groupBy { it.examType.ifBlank { "Exams" } }.forEach { (type, rows) ->
        SectionHeader(type)
        rows.sortedWith(compareBy(nullsLast()) { it.date }).forEach { e -> ExamCard(s, e, today) }
    }
}

@Composable private fun ExamCard(s: CollegeSnapshot, e: ExamSlot, today: LocalDate) {
    val date = e.date
    val past = date != null && date.isBefore(today)
    HubPanel(color = if (past) Hub.colors.raised else Hub.colors.surface) {
        Row(verticalAlignment = Alignment.Top) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(s.course(e.courseCode)?.title ?: e.courseTitle ?: e.courseCode, style = MaterialTheme.typography.titleLarge, color = Hub.colors.ink)
                // Seat number and seat position (e.g. R1C4) are what a student needs at the hall, so they get bubbles like the course code.
                // Everything visible at a glance: compact bubbles that wrap to a second line rather than scrolling sideways.
                FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Pill(e.courseCode, Hub.colors.cyan, small = true)
                    e.seatNumber?.let { Pill("Seat $it", Hub.colors.lime, small = true) }
                    e.seatLocation?.let { Pill(it, Hub.colors.lime, small = true) }
                }
            }
            HubSurface(color = if (past) Hub.colors.surface else Hub.colors.lime, radius = 12.dp, shadow = 3.dp) {
                Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(date?.dayOfMonth?.toString() ?: "?", style = MaterialTheme.typography.headlineMedium, color = Hub.colors.onAccent)
                    Text(date?.format(DateTimeFormatter.ofPattern("MMM")) ?: "TBA", style = MaterialTheme.typography.labelMedium, color = Hub.colors.onAccent)
                }
            }
        }
        listOfNotNull(e.examTime, e.reportingTime?.let { "report by $it" }).takeIf { it.isNotEmpty() }?.let {
            Text(it.joinToString(" · "), style = MaterialTheme.typography.bodyMedium, color = Hub.colors.ink)
        }
        listOfNotNull(e.venue, e.session).takeIf { it.isNotEmpty() }?.let {
            Text(it.joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = Hub.colors.inkSoft)
        }
    }
}

// ---------------------------------------------------------------- Marks
@Composable private fun Marks(s: CollegeSnapshot, vm: CollegeViewModel, onSyncMarks: (String) -> Unit) {
    // Own semester choice, independent of the app's semester: e.g. check last semester's marks the moment they are out.
    var semId by rememberSaveable { mutableStateOf(s.semester?.id) }
    val sems = s.semesters.ifEmpty { listOfNotNull(s.semester) }
    val current = semId == null || semId == s.semester?.id
    if (sems.size > 1) PillTabs(sems.map { shortSemester(it.name) }, sems.indexOfFirst { it.id == (semId ?: s.semester?.id) }.coerceAtLeast(0),
        { semId = sems[it].id }, color = Hub.colors.cyan)
    val chosen = sems.firstOrNull { it.id == semId } ?: s.semester
    HubSurface(Modifier.fillMaxWidth(), shadow = 3.dp) {
        Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Column(Modifier.weight(1f)) {
                Text(chosen?.name ?: "Semester", style = MaterialTheme.typography.titleSmall, color = Hub.colors.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(s.marksSyncedAt[chosen?.id]?.let { "Marks synced ${it.atZone(vm.time.zone).format(syncFmt)}" } ?: "Marks not downloaded yet",
                    style = MaterialTheme.typography.bodySmall, color = Hub.colors.inkSoft)
            }
            HubButton("Sync marks", { chosen?.let { onSyncMarks(it.id) } }, icon = HubIcons.Sync, compact = true)
        }
    }
    if (current) staleNote(s, Dataset.MARKS)
    val marks = s.marksFor(chosen?.id)
    if (marks.isEmpty()) { EmptyState("No marks yet", if (current) "No assessment rows were found for this semester." else "Tap Sync marks to download this semester's marks — it only opens the Marks page."); return }
    // Subject names: from the marks page itself, else this semester's results, grade history or timetable.
    val titles = s.grades.associate { it.courseCode to it.title } + s.results.flatMap { r -> r.courses.map { it.code to it.title } } + s.courses.associate { it.code to it.title }
    marks.groupBy { it.courseCode to it.courseType }.forEach { (key, rows) ->
        val course = if (current) s.course(key.first, key.second) else null
        val known = rows.filter { it.weighted != null }
        HubPanel {
            Text(course?.title ?: rows.firstNotNullOfOrNull { it.courseTitle } ?: titles[key.first] ?: key.first, style = MaterialTheme.typography.titleLarge, color = Hub.colors.ink)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Pill(key.first, Hub.colors.cyan); key.second?.let { Pill(componentLabel(it), Hub.colors.mint) }
                Pill("${trim(known.sumOf { it.weighted!! })} / ${trim(known.sumOf { it.weightage ?: 0.0 })}", Hub.colors.lime)
            }
            rows.forEach { m ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(m.title, style = MaterialTheme.typography.bodyMedium, color = Hub.colors.ink, modifier = Modifier.weight(1f))
                    Text(m.scored?.let { sc -> "${trim(sc)}/${m.maxMark?.let(::trim) ?: "?"}" } ?: "pending", style = MaterialTheme.typography.titleSmall, color = if (m.scored == null) Hub.colors.inkSoft else Hub.colors.ink)
                    Text(m.weighted?.let { " → ${trim(it)}" } ?: "", style = MaterialTheme.typography.labelMedium, color = Hub.colors.inkSoft, modifier = Modifier.widthIn(min = 52.dp), textAlign = TextAlign.End)
                }
            }
            if (rows.size > known.size) Text("${rows.size - known.size} component(s) pending — not counted as zero.", style = MaterialTheme.typography.bodySmall, color = Hub.colors.inkSoft)
        }
    }
}

// ---------------------------------------------------------------- CGPA (REF-05)
@Composable private fun Cgpa(vm: CollegeViewModel, ui: CollegeUi) {
    val s = ui.snapshot
    val courses = scenarioCourses(s)
    val chosen = courses.mapNotNull { c -> ui.scenario[c.key]?.let { c.credits!! to it } }
    val base = s.summary?.creditsEarned
    val expected = scenarioCgpa(s.summary?.cgpa, base, chosen)
    val semGpa = gpa(chosen).gpa
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
        BigStat("Current", s.summary?.cgpa?.let { "%.2f".format(it) } ?: "—", caption = "official")
        BigStat("Expected", if (chosen.isEmpty()) "—" else expected?.let { "%.2f".format(it) } ?: "?", caption = "scenario")
    }
    Text(when {
        chosen.isEmpty() -> "Pick a grade for each course to see a scenario."
        expected == null -> "Official CGPA or earned credits weren't found, so only the semester GPA (${semGpa?.let { "%.2f".format(it) } ?: "—"}) can be estimated."
        else -> "Semester GPA %.2f over ${trim(chosen.sumOf { it.first })} credits, combined with ${trim(base!!)} earned credits. Estimate only — repeat and regulation rules aren't applied.".format(semGpa)
    }, style = MaterialTheme.typography.bodySmall, color = Hub.colors.inkSoft, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
    if (courses.isEmpty()) { EmptyState("No credit data", "Course credits come from the timetable sync. Sync again once registration shows credits."); return }
    courses.forEach { c ->
        HubPanel(padding = 14.dp) {
            Text(c.title, style = MaterialTheme.typography.titleLarge, color = Hub.colors.ink)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Pill(c.code, Hub.colors.cyan); if (c.type.isNotBlank()) Pill(componentLabel(c.type), Hub.colors.mint)
                Spacer(Modifier.weight(1f)); Pill("${trim(c.credits!!)} Credits", Hub.colors.apricot)
            }
            val sel = ui.scenario[c.key]?.let { scenarioGrades.indexOf(it) }
            ChoiceCells(scenarioGrades, sel, { i -> vm.setGrade(c.key, scenarioGrades[i].takeUnless { sel == i }) }, description = "${c.title} grade")
        }
    }
    if (ui.scenario.isNotEmpty()) HubButton("Reset scenario", vm::resetScenario, tone = ButtonTone.Plain, icon = HubIcons.Undo)
}

// ---------------------------------------------------------------- Grade History
@Composable private fun GradeHistory(s: CollegeSnapshot) {
    staleNote(s, Dataset.RESULTS)
    val results = s.results.reversed()
    var index by rememberSaveable { mutableIntStateOf(0) }
    if (results.isEmpty()) {
        EmptyState("No semester results yet", "Sync again to import Grade View for semesters with published grades.")
    } else {
        val r = results[index.coerceIn(0, results.lastIndex)]
        PillTabs(results.map { shortSemester(it.semester.name) }, index.coerceIn(0, results.lastIndex), { index = it }, color = Hub.colors.cyan)
        Text(r.semester.name, style = MaterialTheme.typography.titleMedium, color = Hub.colors.ink)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
            BigStat("GPA", r.portalGpa?.let { "%.2f".format(it) } ?: "—", caption = "from VTOP")
            BigStat("Credits", trim(r.credits), caption = "this semester")
            BigStat("CGPA", s.summary?.cgpa?.let { "%.2f".format(it) } ?: "—", caption = "from VTOP")
        }
        if (r.portalGpa == null) Text("VTOP's GPA for this semester hasn't been imported yet — use Full refresh in College → Portal sync.",
            style = MaterialTheme.typography.bodySmall, color = Hub.colors.inkSoft, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
        r.courses.forEach { c -> ResultCard(c) }
    }
    if (s.grades.isNotEmpty()) {
        SectionHeader("All attempts · ${s.grades.size}")
        HubPanel(padding = 12.dp) {
            s.grades.forEach { g ->
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(g.courseCode, style = MaterialTheme.typography.labelMedium, color = Hub.colors.inkSoft, modifier = Modifier.width(86.dp))
                    Text(g.title, style = MaterialTheme.typography.bodyMedium, color = Hub.colors.ink, modifier = Modifier.weight(1f))
                    g.credits?.let { Text(trim(it), style = MaterialTheme.typography.labelMedium, color = Hub.colors.inkSoft) }
                    Pill(g.grade, if (g.grade == "S" || g.grade == "A") Hub.colors.lime else if (g.grade == "F") Hub.colors.peach else Hub.colors.mint)
                }
            }
        }
    }
}

private fun shortSemester(name: String): String {
    val season = listOf("Fall", "Winter", "Summer", "Short").firstOrNull { name.contains(it, ignoreCase = true) } ?: return name.take(18)
    val year = Regex("""\d{4}-\d{2}""").find(name)?.value ?: return season
    return "$season $year"
}

/** Compact course result: title, code/type/credits and the grade. Tap for the full breakdown and grade ranges in a pop-up. */
@Composable private fun ResultCard(c: GradedCourse) {
    var open by remember { mutableStateOf(false) }
    HubSurface(Modifier.fillMaxWidth(), shadow = 3.dp, onClick = { open = true }, onClickLabel = "Show ${c.title} marks") {
        Row(Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(c.title, style = MaterialTheme.typography.titleMedium, color = Hub.colors.ink)
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    Pill(c.code, Hub.colors.cyan, small = true); c.type?.let { Pill(componentLabel(it), Hub.colors.mint, small = true) }
                    c.credits?.let { Pill("${trim(it)} ${if (it == 1.0) "Credit" else "Credits"}", Hub.colors.apricot, small = true) }
                }
            }
            GradeBadge(c)
        }
    }
    if (open) ResultDialog(c) { open = false }
}

@Composable private fun GradeBadge(c: GradedCourse) {
    HubSurface(color = if (c.grade == "F") Hub.colors.peach else Hub.colors.lime, radius = 12.dp, shadow = 3.dp) {
        Column(Modifier.widthIn(min = 56.dp).padding(horizontal = 10.dp, vertical = 6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(c.grade ?: "—", style = MaterialTheme.typography.headlineMedium, color = Hub.colors.onAccent)
            c.grandTotal?.let { Text(trim(it), style = MaterialTheme.typography.labelSmall, color = Hub.colors.onAccent) }
        }
    }
}

@Composable private fun ResultDialog(c: GradedCourse, onClose: () -> Unit) {
    androidx.compose.ui.window.Dialog(onDismissRequest = onClose) {
        HubPanel(padding = 18.dp) {
            Column(Modifier.heightIn(max = 600.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(c.title, style = MaterialTheme.typography.titleLarge, color = Hub.colors.ink)
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            Pill(c.code, Hub.colors.cyan, small = true); c.type?.let { Pill(componentLabel(it), Hub.colors.mint, small = true) }
                            c.credits?.let { Pill("${trim(it)} ${if (it == 1.0) "Credit" else "Credits"}", Hub.colors.apricot, small = true) }
                        }
                    }
                    GradeBadge(c)
                }
                if (c.components.isNotEmpty()) {
                    HubDivider()
                    Row { listOf("COMPONENT" to 1f, "SCORED" to 0.6f, "WEIGHTED" to 0.6f).forEach { (h, w) ->
                        Text(h, style = MaterialTheme.typography.labelSmall, color = Hub.colors.inkSoft, modifier = Modifier.weight(w), textAlign = if (w < 1f) TextAlign.End else TextAlign.Start) } }
                    c.components.forEach { m ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(m.title, style = MaterialTheme.typography.bodyMedium, color = Hub.colors.ink, modifier = Modifier.weight(1f))
                            Text(m.scored?.let { sc -> "${trim(sc)}/${m.maxMark?.let(::trim) ?: "?"}" } ?: "—", style = MaterialTheme.typography.titleSmall, color = Hub.colors.ink, modifier = Modifier.weight(0.6f), textAlign = TextAlign.End)
                            Text(m.weighted?.let { "${trim(it)}${m.weightage?.let { w -> "/${trim(w)}" } ?: ""}" } ?: "—", style = MaterialTheme.typography.labelMedium, color = Hub.colors.inkSoft, modifier = Modifier.weight(0.6f), textAlign = TextAlign.End)
                        }
                    }
                    c.grandTotal?.let {
                        HubDivider()
                        Row { Text("Total", style = MaterialTheme.typography.titleSmall, color = Hub.colors.ink, modifier = Modifier.weight(1f)); Text(trim(it), style = MaterialTheme.typography.titleSmall, color = Hub.colors.ink) }
                    }
                } else Text("No mark breakdown published for this course.", style = MaterialTheme.typography.bodySmall, color = Hub.colors.inkSoft)
                if (c.ranges.isNotEmpty()) {
                    Text("GRADE RANGES", style = MaterialTheme.typography.labelMedium, color = Hub.colors.inkSoft)
                    // Wrap onto rows of four so every range is visible without sideways scrolling.
                    c.ranges.chunked(4).forEach { row ->
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) { row.forEach { g -> Pill("${g.grade} ${g.range}", if (g.grade == c.grade) Hub.colors.lime else Hub.colors.surface, small = true) } }
                    }
                }
                HubButton("Close", onClose, Modifier.fillMaxWidth(), tone = ButtonTone.Plain, compact = true)
            }
        }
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
