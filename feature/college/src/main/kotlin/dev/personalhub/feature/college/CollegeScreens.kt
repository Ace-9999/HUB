package dev.personalhub.feature.college

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.core.*
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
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
import kotlin.math.absoluteValue

/** Short portal syncs that read one page only. */
enum class PartialSync { MARKS, BIOMETRIC }

enum class CollegePage(val title: String) { OVERVIEW("College"), TIMETABLE("Schedule"), ATTENDANCE("Attendance"), CALENDAR("Calendar"), MARKS("Marks"), CGPA("GPA predictor"), EXAMS("Exams"), HISTORY("Grade history") }

internal val timeFmt = DateTimeFormatter.ofPattern("h:mm a")
internal val syncFmt = DateTimeFormatter.ofPattern("d MMM, h:mm a")
internal val examDateFmt = DateTimeFormatter.ofPattern("EEE d MMM")
internal fun DayOfWeek.short() = getDisplayName(NameStyle.SHORT, Locale.getDefault())
internal fun DayOfWeek.full() = getDisplayName(NameStyle.FULL, Locale.getDefault())

// Palette for the Today-page cards, which keep the app-wide style.
private val palette @Composable get() = listOf(Hub.colors.lime, Hub.colors.mint, Hub.colors.cyan, Hub.colors.peach, Hub.colors.apricot, Hub.colors.lavender)
@Composable private fun courseColor(s: CollegeSnapshot, code: String): Color {
    val codes = s.courses.map { it.code }.plus(s.meetings.map { it.courseCode }).distinct()
    return palette[(codes.indexOf(code).coerceAtLeast(0)) % palette.size]
}

/** Theory and lab of one subject (BCSE340L / BCSE340P) share a hue. */
internal fun hue(s: CollegeSnapshot, code: String): Color {
    val codes = (s.courses.map { it.code } + s.meetings.map { it.courseCode }).map { it.take(7) }.distinct()
    val i = codes.indexOf(code.take(7))
    return Mq.course[Math.floorMod(if (i >= 0) i else code.take(7).hashCode(), Mq.course.size)]
}
internal fun number(code: String) = code.drop(4).take(3).ifBlank { code.take(3) }
internal fun isLab(type: String) = componentOf(type) == "LAB"
private val titleTail = Regex("""\s*-\s*(Theory|Lab|Embedded|Project|Soft Skill)[\w ]*$""", RegexOption.IGNORE_CASE)
internal fun clean(title: String) = title.replace(titleTail, "").trim()
internal fun plural(n: Int, one: String, many: String = one + "s") = "$n ${if (n == 1) one else many}"
internal fun dots(vararg parts: String?) = parts.filterNot { it.isNullOrBlank() }.joinToString(" • ")
private val labSlot = Regex("""\bL\d{1,2}\b""")
/** Attendance rows often lack a usable course type, so fall back to the slot (L45) and the code's last letter (BCSE438P). */
internal val AttendanceRecord.part: String get() = componentOf(type).takeIf { it in setOf("THEORY", "LAB", "PROJECT") }
    ?: if (slot?.let(labSlot::containsMatchIn) == true || courseCode.endsWith("P")) "LAB" else "THEORY"
internal fun AttendanceRecord.name(s: CollegeSnapshot) = clean(s.course(courseCode, part)?.title ?: courseTitle ?: courseCode)
internal fun attendanceFor(s: CollegeSnapshot, code: String, component: String) =
    s.attendance.firstOrNull { it.courseCode == code && it.part == componentOf(component) } ?: s.attendance.firstOrNull { it.courseCode == code }
internal fun need(a: AttendanceRecord, target: Int): String {
    val plan = attendancePlan(a.attended, a.total, target)
    return when { a.total == 0 -> "No classes recorded yet"; plan.mustAttend > 0 -> "Attend the next ${plan.mustAttend}"; plan.canSkip > 0 -> "Can miss ${plan.canSkip}"; else -> "Don't miss the next one" }
}
internal fun shortSemester(name: String): String {
    val season = listOf("Fall", "Winter", "Summer", "Short").firstOrNull { name.contains(it, ignoreCase = true) } ?: return name.take(18)
    val year = Regex("""\d{4}-\d{2}""").find(name)?.value ?: return season
    return "$season $year"
}

// ---------------------------------------------------------------- Shell
/**
 * The College tab: a pinned top bar over a scrolling page. The page steps back while a sheet is open.
 * [onAddWidget] offers the home screen widget; null once one is placed.
 * [actions] fill the overview's top bar (bell, settings). [scroll] is the tab's own scroll state.
 */
@Composable fun CollegeScreen(vm: CollegeViewModel, page: CollegePage, onPage: (CollegePage) -> Unit, onConnect: (String?, Boolean) -> Unit,
    onPartial: (PartialSync, String?) -> Unit, scroll: ScrollState, onAddWidget: (() -> Unit)? = null, actions: @Composable RowScope.() -> Unit = {}) {
    val ui by vm.state.collectAsStateWithLifecycle()
    var last by rememberSaveable { mutableStateOf(page) }
    LaunchedEffect(page) { if (page != last) { scroll.scrollTo(0); last = page } }
    var now by remember { mutableStateOf(LocalDateTime.now(vm.time.clock.withZone(vm.time.zone))) }
    LaunchedEffect(Unit) { while (true) { kotlinx.coroutines.delay(30_000); now = LocalDateTime.now(vm.time.clock.withZone(vm.time.zone)) } }
    var account by remember { mutableStateOf(false) }
    val sheets = remember { mutableIntStateOf(0) }
    val back by animateFloatAsState(if (sheets.intValue > 0) 1f else 0f, spring(0.9f, 380f), label = "stepBack")
    CompositionLocalProvider(LocalSheets provides sheets) {
        Box(Modifier.fillMaxSize().background(Color.Black)) {
            Box(Modifier.fillMaxSize().graphicsLayer {
                val k = 1f - 0.07f * back; scaleX = k; scaleY = k; translationY = 10.dp.toPx() * back
                shape = RoundedCornerShape((34f * back).coerceAtLeast(0f).dp); clip = back > 0.01f
            }.background(Mq.bg)) {
                Column(Modifier.fillMaxSize().verticalScroll(scroll).navigationBarsPadding().padding(bottom = 118.dp)) {
                    AnimatedContent(page, transitionSpec = { pageTransition(initialState == CollegePage.OVERVIEW) }, label = "college") { p ->
                        Column(Modifier.fillMaxWidth()) {
                            val s = ui.snapshot
                            when {
                                !ui.loaded -> {}
                                !s.connected && p != CollegePage.CALENDAR -> Connect(onConnect)
                                else -> when (p) {
                                    CollegePage.OVERVIEW -> Overview(vm, ui, now, scroll, onAddWidget, onPage) { account = true }
                                    CollegePage.TIMETABLE -> Schedule(ui, now)
                                    CollegePage.ATTENDANCE -> Attendance(vm, ui) { onPartial(PartialSync.BIOMETRIC, null) }
                                    CollegePage.CALENDAR -> AcademicCalendar(s, vm)
                                    CollegePage.MARKS -> Marks(s, vm) { onPartial(PartialSync.MARKS, it) }
                                    CollegePage.EXAMS -> Exams(s, now)
                                    CollegePage.HISTORY -> GradeHistory(s)
                                    CollegePage.CGPA -> Planner(vm, ui)
                                }
                            }
                        }
                    }
                }
                TopBar(page, ui.snapshot, scroll, onPage, { account = true }, actions)
            }
        }
        if (account) AccountSheet(vm, ui.snapshot, onConnect) { account = false }
    }
}

private fun pageTransition(forward: Boolean): ContentTransform = if (forward)
    (slideInHorizontally(spring(0.9f, 420f)) { it / 3 } + fadeIn(tween(160))) togetherWith (scaleOut(tween(220), 0.94f) + fadeOut(tween(160)))
else (scaleIn(spring(0.85f, 420f), 0.94f) + fadeIn(tween(160))) togetherWith (slideOutHorizontally(tween(220)) { it / 3 } + fadeOut(tween(160)))

private val BarHeight = 62.dp

@Composable private fun TopBar(page: CollegePage, s: CollegeSnapshot, scroll: ScrollState, onPage: (CollegePage) -> Unit, onAccount: () -> Unit, actions: @Composable RowScope.() -> Unit) {
    Row(Modifier.fillMaxWidth().drawBehind { drawRect(Mq.bar.copy(alpha = (scroll.value / 90.dp.toPx()).coerceIn(0f, 1f))) }.statusBarsPadding().height(BarHeight).padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        if (page != CollegePage.OVERVIEW) MqRound(MqGlyphs.Back, "Back to College", fill = Color(0x1AFFFFFF)) { onPage(CollegePage.OVERVIEW) }
        else Icon(HubIcons.School, null, tint = Mq.soft, modifier = Modifier.padding(start = 4.dp).size(26.dp))
        Column(Modifier.weight(1f).press("Semester and sync", depth = 0.97f, onClick = onAccount)) {
            Text(page.title, style = mq(16.sp, FontWeight.SemiBold), maxLines = 1)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                Text(s.semester?.name ?: "VTOP · Chennai", style = mq(13.sp, color = Mq.soft), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                Icon(MqGlyphs.Down, null, tint = Mq.soft, modifier = Modifier.size(14.dp))
            }
        }
        if (page == CollegePage.OVERVIEW) actions()
    }
}
/** Clears the pinned bar on pages that don't open with a banner. */
@Composable internal fun BarSpace() = Spacer(Modifier.statusBarsPadding().height(BarHeight + 8.dp))

/** Violet stage that runs under the status bar and ends in rounded corners. */
@Composable internal fun Stage(content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(bottomStart = 22.dp, bottomEnd = 22.dp)).drawBehind { drawStage() }.statusBarsPadding().padding(top = BarHeight + 6.dp, bottom = 20.dp),
        horizontalAlignment = Alignment.CenterHorizontally, content = content)
}

/** Loud headline with the rest of the phrase in outlined capsules; the words pop in one after another. */
@Composable internal fun Headline(title: String, words: List<String>) {
    val beat = wordBeat(1 + words.size, title + words)
    Column(Modifier.fillMaxWidth().clearAndSetSemantics { contentDescription = (listOf(title) + words).joinToString(" ") }, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(title.uppercase(), style = TextStyle(fontFamily = HubDisplayFont, fontSize = if (title.length > 11) 31.sp else 39.sp, lineHeight = 42.sp, color = Color.White), maxLines = 1, softWrap = false,
            modifier = Modifier.graphicsLayer { val b = beat[0]; alpha = (b * 1.6f).coerceIn(0f, 1f); scaleY = 0.2f + 0.8f * b; scaleX = 0.8f + 0.2f * b })
        Row(Modifier.padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy((-2).dp)) {
            words.forEachIndexed { i, w ->
                Text(w.uppercase(), style = TextStyle(fontFamily = HubDisplayFont, fontSize = 17.sp, lineHeight = 22.sp, color = Color.White), maxLines = 1, softWrap = false,
                    modifier = Modifier.graphicsLayer { val b = beat[i + 1]; alpha = (b * 1.6f).coerceIn(0f, 1f); scaleX = b; scaleY = b }.clip(CircleShape).background(Color(0xFF22094F))
                        .border(2.dp, Color(0xFFC26BFF), CircleShape).padding(horizontal = 13.dp, vertical = 5.dp))
            }
        }
    }
}

@Composable private fun Connect(onConnect: (String?, Boolean) -> Unit) {
    Stage {
        Headline("Your campus", listOf("in", "one", "place"))
        Text("Timetable, attendance, marks and grades", style = mq(13.5.sp, FontWeight.Medium), modifier = Modifier.padding(top = 18.dp, bottom = 14.dp))
        MqCta("Connect VTOP  ›") { onConnect(null, true) }
    }
    MqEmpty(Art.GRADES, "Sign in once", "HUB keeps your VTOP login encrypted on this phone and uses it only to sign in to the official portal when you sync. Everything is saved here for offline use.")
}

// ---------------------------------------------------------------- Overview
private class Billing(val title: String, val words: List<String>, val line: String, val cta: String, val to: CollegePage)
private fun billing(s: CollegeSnapshot, now: LocalDateTime, next: NextClass?): Billing {
    val coming = next?.let { "Next: ${it.at.dayOfWeek.short()} ${it.meeting.start.format(timeFmt)} · ${clean(it.course?.title ?: it.meeting.courseCode)}" } ?: "Nothing on the timetable this week"
    return when (val st = dayStatus(s, now)) {
        is DayStatus.Next -> st.next.let { n ->
            val live = !st.tomorrow && !n.meeting.start.isAfter(now.toLocalTime())
            Billing(if (live) "On now" else if (st.tomorrow) "Tomorrow" else "Next up", listOfNotNull(if (live) "till ${n.meeting.end.format(timeFmt)}" else n.meeting.start.format(timeFmt), n.meeting.venue),
                clean(n.course?.title ?: n.meeting.courseCode), "View schedule", CollegePage.TIMETABLE)
        }
        is DayStatus.Holiday -> Billing("Holiday", listOf("enjoy", "the", "day"), coming, "See calendar", CollegePage.CALENDAR)
        is DayStatus.ExamDay -> Billing("Exam day", listOf("all", "the", "best"), st.label ?: "No regular classes today", "See exams", CollegePage.EXAMS)
        is DayStatus.NoClasses -> Billing("No classes", listOf("for", "today"), coming, "View schedule", CollegePage.TIMETABLE)
        is DayStatus.DoneToday -> Billing("All done", listOf("for", "today"), coming, "View schedule", CollegePage.TIMETABLE)
        is DayStatus.TomorrowOff -> if (st.exam) Billing("Exam day", listOf("is", "tomorrow"), st.label ?: coming, "See exams", CollegePage.EXAMS)
            else Billing(if (st.holiday) "Holiday" else "No classes", listOf("tomorrow"), coming, "See calendar", CollegePage.CALENDAR)
    }
}

@Composable private fun Overview(vm: CollegeViewModel, ui: CollegeUi, now: LocalDateTime, scroll: ScrollState, onAddWidget: (() -> Unit)?, onPage: (CollegePage) -> Unit, onAccount: () -> Unit) {
    val s = ui.snapshot
    val today = now.toLocalDate()
    val upcoming = remember(s, now) { vm.upcoming(s, 8) }
    val b = billing(s, now, upcoming.firstOrNull())
    var course by remember { mutableStateOf<String?>(null) }
    Stage {
        // The headline sinks and fades as the page scrolls over it.
        Column(Modifier.graphicsLayer { alpha = (1f - scroll.value / 190.dp.toPx()).coerceIn(0f, 1f); translationY = scroll.value * 0.3f }, horizontalAlignment = Alignment.CenterHorizontally) {
            Headline(b.title, b.words)
            Text("✦  ${b.line}  ✦", style = mq(13.sp, FontWeight.Medium), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 15.dp, bottom = 13.dp))
            MqCta("${b.cta}  ›") { onPage(b.to) }
        }
        Spacer(Modifier.height(36.dp))
        val attended = s.attendance.sumOf { it.attended }; val total = s.attendance.sumOf { it.total }
        val day = upcoming.firstOrNull()?.at?.toLocalDate()
        val exam = nextExam(s, now, 120)
        val scored = s.marks.count { it.scored != null }
        val tiles = listOf(
            Triple(Art.SCHEDULE, CollegePage.TIMETABLE, day?.let { "${s.meetingsOn(it.dayOfWeek).size} ${if (it == today) "today" else "on ${it.dayOfWeek.short()}"}" } ?: "All clear"),
            Triple(Art.ATTENDANCE, CollegePage.ATTENDANCE, if (total == 0) "No records" else "%.1f%% overall".format(attended * 100.0 / total)),
            Triple(Art.CALENDAR, CollegePage.CALENDAR, today.format(examDateFmt)),
            Triple(Art.MARKS, CollegePage.MARKS, if (scored == 0) "Not out yet" else plural(scored, "score")),
            Triple(Art.EXAMS, CollegePage.EXAMS, exam?.date?.format(examDateFmt) ?: if (s.exams.isEmpty()) "No dates yet" else "All done"),
            Triple(Art.GRADES, CollegePage.HISTORY, s.summary?.creditsEarned?.let { "${trim(it)} credits" } ?: plural(s.results.size, "semester")))
        Column(Modifier.padding(horizontal = Edge), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            tiles.chunked(3).forEachIndexed { r, row ->
                Row(horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                    row.forEachIndexed { i, (art, to, sub) -> Category(art, if (to == CollegePage.HISTORY) "Grades" else to.title, sub, r * 3 + i, Modifier.weight(1f)) { onPage(to) } }
                }
            }
        }
        // Wide tile: CGPA and the predictor.
        Row(Modifier.padding(start = Edge, end = Edge, top = 14.dp).enter(6).press("Open GPA predictor", depth = 0.97f) { onPage(CollegePage.CGPA) }.fillMaxWidth().height(70.dp).clip(RoundedCornerShape(18.dp))
            .background(Brush.horizontalGradient(listOf(Mq.bg, Color(0xFF15111F), Color(0xFF2A1B52)))).border(1.dp, Color(0x29FFFFFF), RoundedCornerShape(18.dp)), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).padding(start = 14.dp)) {
                Text(s.summary?.cgpa?.let { "CGPA %.2f".format(it * rise(it)) } ?: "GPA predictor", style = mq(16.sp, FontWeight.SemiBold))
                Text(predictionSemester(s)?.let { "Predict ${shortSemester(it.name)} GPA and CGPA" } ?: "Predict your GPA and CGPA", style = mq(12.5.sp, color = Mq.soft))
            }
            Box(Modifier.padding(end = 14.dp).offset(y = 6.dp)) { ArtIcon(Art.PLANNER, 58.dp) }
        }
    }

    if (upcoming.isNotEmpty()) { MqSection("In the spotlight", "Swipe through what's coming up"); Posters(s, upcoming, today) { course = it } }

    val low = s.attendance.filter { (it.percent ?: 100.0) < ui.target }.sortedBy { it.percent }
    if (low.isNotEmpty()) {
        MqSection("Needs your presence", "Below your ${ui.target}% target") { MqRound(MqGlyphs.Right, "Open attendance", 34.dp, Mq.raised) { onPage(CollegePage.ATTENDANCE) } }
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = Edge), horizontalArrangement = Arrangement.spacedBy(14.dp)) { low.forEach { a -> LowCard(s, a, ui.target) { course = a.courseCode } } }
    }

    val subjects = s.courses.distinctBy { it.code.take(7) }
    if (subjects.isNotEmpty()) {
        MqSection("Your courses")
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = Edge), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            subjects.forEach { c ->
                Column(Modifier.width(90.dp).press("About ${c.title}", depth = 0.92f) { course = c.code }, horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(Modifier.border(1.dp, Color(0x33FFFFFF), CircleShape)) { CourseLogo(number(c.code), hue(s, c.code), 76.dp, round = true) }
                    Text(clean(c.title), style = mq(12.sp, FontWeight.Medium), textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 8.dp))
                    attendanceFor(s, c.code, c.type)?.percent?.let { Text("%.0f%% attended".format(Math.floor(it)), style = mq(11.sp, FontWeight.Medium, if (it < ui.target) Mq.badText else Mq.lilac), maxLines = 1, softWrap = false, modifier = Modifier.padding(top = 2.dp)) }
                }
            }
        }
    }

    Row(Modifier.padding(start = Edge, end = Edge, top = 34.dp).press("Semester and sync", depth = 0.97f, onClick = onAccount).fillMaxWidth().mqCard(36.dp).padding(start = 12.dp, end = 14.dp, top = 11.dp, bottom = 11.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Box(Modifier.size(44.dp).clip(CircleShape).background(Mq.violet), contentAlignment = Alignment.Center) { Icon(MqGlyphs.Sync, null, tint = Mq.fg, modifier = Modifier.size(21.dp)) }
        Column(Modifier.weight(1f)) {
            Text("VTOP sync", style = mq(15.sp, FontWeight.SemiBold))
            Text(s.syncedAt?.let { "Updated ${it.atZone(vm.time.zone).format(syncFmt)}" } ?: "Never synced", style = mq(12.5.sp, color = Mq.dim), maxLines = 1)
        }
        Text("Options", style = mq(13.sp, FontWeight.SemiBold), modifier = Modifier.clip(CircleShape).background(Mq.raised).border(1.dp, Color(0xFF515156), CircleShape).padding(horizontal = 15.dp, vertical = 7.dp))
    }
    onAddWidget?.let { add ->
        Row(Modifier.padding(start = Edge, end = Edge, top = 12.dp).press("Add next class widget", depth = 0.97f, onClick = add).fillMaxWidth().mqCard(36.dp).padding(start = 12.dp, end = 14.dp, top = 11.dp, bottom = 11.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(Modifier.size(44.dp), contentAlignment = Alignment.Center) { ArtIcon(Art.SCHEDULE, 44.dp) }
            Column(Modifier.weight(1f)) {
                Text("Next class widget", style = mq(15.sp, FontWeight.SemiBold))
                Text("For your home screen", style = mq(12.5.sp, color = Mq.dim), maxLines = 1)
            }
            Text("Add", style = mq(13.sp, FontWeight.SemiBold), modifier = Modifier.clip(CircleShape).background(Mq.raised).border(1.dp, Color(0xFF515156), CircleShape).padding(horizontal = 15.dp, vertical = 7.dp))
        }
    }
    course?.let { CourseSheet(s, it, ui.target) { course = null } }
}

@Composable private fun LowCard(s: CollegeSnapshot, a: AttendanceRecord, target: Int, onClick: () -> Unit) {
    val c = hue(s, a.courseCode)
    Column(Modifier.width(228.dp).press("About ${a.name(s)}", depth = 0.97f, onClick = onClick).mqCard(22.dp, mix(Mq.card, c, 0.1f))) {
        Box(Modifier.fillMaxWidth().height(104.dp)) {
            Box(Modifier.fillMaxWidth().height(94.dp).clipToBounds().drawBehind { drawPoster(c, a.courseCode.hashCode(), Color.Transparent) })
            Text("◆  ${need(a, target)}", style = mq(12.sp, FontWeight.Medium), modifier = Modifier.padding(11.dp).clip(RoundedCornerShape(8.dp)).background(Brush.horizontalGradient(listOf(Mq.violet, Color(0xD9100B20))))
                .border(1.dp, Color(0x99FFFFFF), RoundedCornerShape(8.dp)).padding(horizontal = 9.dp, vertical = 4.dp))
            MqBadge("%.0f%%".format(Math.floor(a.percent ?: 0.0)), Mq.bad, Modifier.align(Alignment.BottomEnd).padding(end = 11.dp).border(2.dp, Mq.bg, RoundedCornerShape(9.dp)), 14.sp)
        }
        Text(a.name(s), style = mq(16.sp, FontWeight.SemiBold), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = 14.dp, end = 14.dp, top = 4.dp))
        Text(dots("${a.attended} of ${a.total} attended", if (a.part == "LAB") "Lab" else "Theory"), style = mq(12.5.sp, color = Mq.soft), maxLines = 1, modifier = Modifier.padding(start = 14.dp, end = 14.dp, top = 2.dp, bottom = 14.dp))
    }
}

@Composable private fun Category(art: Art, title: String, sub: String, index: Int, modifier: Modifier, onClick: () -> Unit) {
    Box(modifier.enter(index).press("Open $title", depth = 0.93f, onClick = onClick)) {
        Column(Modifier.fillMaxWidth().padding(top = 18.dp).height(86.dp).clip(RoundedCornerShape(18.dp)).background(Brush.verticalGradient(listOf(mix(Mq.bg, art.hue, 0.15f), Mq.bg)))
            .border(1.dp, art.hue.copy(alpha = 0.24f), RoundedCornerShape(18.dp)).padding(bottom = 11.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Bottom) {
            Text(title, style = mq(15.sp, FontWeight.SemiBold), maxLines = 1)
            Text(sub, style = mq(11.5.sp, color = Mq.soft), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Box(Modifier.align(Alignment.TopCenter).enter(index + 3, pop = true)) { ArtIcon(art, 52.dp) }
    }
}

/** Poster carousel: the centred class is full size, its neighbours sit smaller, and each snap ticks. */
@Composable private fun Posters(s: CollegeSnapshot, list: List<NextClass>, today: LocalDate, onCourse: (String) -> Unit) {
    val pager = rememberPagerState { list.size }
    val view = LocalView.current
    LaunchedEffect(pager) { var first = true; snapshotFlow { pager.currentPage }.collect { if (!first) view.scrollTick(); first = false } }
    HorizontalPager(pager, contentPadding = PaddingValues(horizontal = 46.dp), pageSpacing = 4.dp, beyondViewportPageCount = 1) { i ->
        val n = list[i]; val m = n.meeting; val c = hue(s, m.courseCode); val shape = RoundedCornerShape(32.dp)
        fun away() = (pager.currentPage - i) + pager.currentPageOffsetFraction
        Box(Modifier.fillMaxWidth().height(328.dp).graphicsLayer { val d = away().absoluteValue.coerceIn(0f, 1f); val k = 1f - 0.16f * d; scaleX = k; scaleY = k; alpha = 1f - 0.35f * d }
            .press("About ${n.course?.title ?: m.courseCode}", depth = 0.97f) { onCourse(m.courseCode) }.clip(shape).border(1.dp, Color(0x55FFFFFF), shape)) {
            Box(Modifier.fillMaxSize().graphicsLayer { translationX = away() * size.width * 0.1f; scaleX = 1.22f; scaleY = 1.05f }.drawBehind { drawPoster(c, m.courseCode.hashCode()) })
            Text(number(m.courseCode), style = TextStyle(fontFamily = HubDisplayFont, fontSize = 82.sp, color = Color.White.copy(alpha = 0.2f)), modifier = Modifier.align(Alignment.TopStart).padding(start = 18.dp, top = 30.dp).graphicsLayer { translationX = -away() * 130f })
            Text(if (isLab(m.component)) "Lab" else "Theory", style = mq(13.sp, FontWeight.Medium), modifier = Modifier.align(Alignment.TopEnd).padding(16.dp).clip(CircleShape).background(Color(0x73000000)).border(1.dp, Color(0x40FFFFFF), CircleShape).padding(horizontal = 12.dp, vertical = 4.dp))
            Column(Modifier.align(Alignment.BottomCenter), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(clean(n.course?.title ?: m.courseCode), style = mq(22.sp, FontWeight.Bold, line = 28.sp), textAlign = TextAlign.Center, maxLines = 3, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(horizontal = 22.dp))
                Row(Modifier.padding(top = 10.dp, bottom = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOfNotNull(m.venue, "${Duration.between(m.start, m.end).toMinutes()} min").forEach { Text(it, style = mq(13.sp, FontWeight.Medium, Color(0xFFDADADF)), maxLines = 1, modifier = Modifier.clip(CircleShape).background(Color(0x33000000)).border(1.dp, Color(0x40FFFFFF), CircleShape).padding(horizontal = 13.dp, vertical = 5.dp)) }
                }
                val d = n.at.toLocalDate()
                Text("${when (d) { today -> "Today"; today.plusDays(1) -> "Tomorrow"; else -> d.format(examDateFmt) }}  ·  ${m.start.format(timeFmt)}", style = mq(13.5.sp, FontWeight.SemiBold), textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().background(Mq.violet).padding(vertical = 9.dp))
            }
        }
    }
    Row(Modifier.fillMaxWidth().padding(top = 14.dp), horizontalArrangement = Arrangement.spacedBy(7.dp, Alignment.CenterHorizontally)) {
        list.indices.forEach { i ->
            val w by animateDpAsState(if (i == pager.currentPage) 22.dp else 7.dp, spring(0.6f, 500f), label = "dot")
            Box(Modifier.size(w.coerceAtLeast(5.dp), 7.dp).clip(CircleShape).background(if (i == pager.currentPage) Color.White else Color(0xFF4A4A4E)))
        }
    }
}

/** Everything known about one subject: its components, teachers, weekly slots and attendance. */
@Composable internal fun CourseSheet(s: CollegeSnapshot, code: String, target: Int, onClose: () -> Unit) {
    val parts = s.courses.filter { it.code.take(7) == code.take(7) }
    MqSheet(clean(parts.firstOrNull()?.title ?: code), dots(code.take(7), parts.sumOf { it.credits ?: 0.0 }.takeIf { it > 0 }?.let { "${trim(it)} credits" }), onClose, trailing = { CourseLogo(number(code), hue(s, code), 42.dp) }) {
        parts.forEach { c ->
            val a = s.attendance.firstOrNull { it.courseCode == c.code && it.part == componentOf(c.type) }
            Text(componentLabel(c.type), style = mq(14.sp, FontWeight.SemiBold, Mq.soft), modifier = Modifier.padding(bottom = 8.dp))
            Column(Modifier.fillMaxWidth().mqCard(18.dp, Mq.raised)) {
                a?.let {
                    MqFact("Attendance", "${it.percent?.let { p -> "%.1f%%".format(p) } ?: "—"} · ${it.attended} of ${it.total}", if ((it.percent ?: 100.0) < target) Mq.badText else Mq.goodText)
                    MqFact("To stay at $target%", need(it, target))
                }
                c.faculty?.takeIf { it.isNotBlank() }?.let { MqFact("Faculty", it) }
                c.slot?.takeIf { it.isNotBlank() }?.let { MqFact("Slot", it) }
                val times = s.meetings.filter { it.courseCode == c.code && componentOf(it.component) == componentOf(c.type) }.sortedWith(compareBy({ it.day }, { it.start }))
                MqFact("Every week", times.joinToString("\n") { "${it.day.short()} ${it.start.format(timeFmt)}" }.ifBlank { "Not on the timetable" })
                MqFact("Room", times.mapNotNull { it.venue }.distinct().joinToString(", ").ifBlank { c.venue ?: "—" }, rule = false)
            }
            Spacer(Modifier.height(18.dp))
        }
    }
}

/** Semester picker, sync actions, per-dataset status and disconnect. */
@Composable private fun AccountSheet(vm: CollegeViewModel, s: CollegeSnapshot, onConnect: (String?, Boolean) -> Unit, onClose: () -> Unit) {
    var confirm by remember { mutableStateOf(false) }
    MqSheet("Semester and sync", s.syncedAt?.let { "Updated ${it.atZone(vm.time.zone).format(syncFmt)}" } ?: "Not connected yet", onClose, footer = {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (s.connected) MqCta("Full refresh", Modifier.weight(1f), big = true, tone = Mq.raised) { onClose(); onConnect(s.semester?.id, true) }
            MqCta(if (s.connected) "Sync now" else "Connect VTOP", Modifier.weight(1.3f), big = true) { onClose(); onConnect(s.semester?.id, !s.connected) }
        }
    }) {
        if (s.semesters.isNotEmpty()) Column(Modifier.fillMaxWidth().mqCard(18.dp, Mq.raised)) {
            s.semesters.forEach { sem ->
                val on = sem.id == s.semester?.id
                Row(Modifier.press("Switch to ${sem.name}", Role.RadioButton, 0.98f) { if (!on) { onClose(); onConnect(sem.id, true) } }.fillMaxWidth().semantics { selected = on }.padding(14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    Box(Modifier.size(20.dp).clip(CircleShape).background(if (on) Mq.violet else Color.Transparent).border(2.dp, if (on) Mq.violet else Mq.dim, CircleShape), contentAlignment = Alignment.Center) { if (on) Box(Modifier.size(8.dp).clip(CircleShape).background(Color.White)) }
                    Text(sem.name, style = mq(14.5.sp, FontWeight.Medium))
                }
            }
        }
        if (s.statuses.isNotEmpty()) {
            Text("What came in last time", style = mq(14.sp, FontWeight.SemiBold, Mq.soft), modifier = Modifier.padding(top = 20.dp, bottom = 8.dp))
            Column(Modifier.fillMaxWidth().mqCard(18.dp, Mq.raised)) {
                val l = s.statuses.sortedBy { it.dataset.ordinal }
                l.forEachIndexed { i, st -> MqFact(st.dataset.label, st.detail, when (st.state) { ImportState.OK -> Mq.goodText; ImportState.FAILED -> Mq.badText; else -> Mq.soft }, i < l.lastIndex) }
            }
        }
        Text("Sync now updates the timetable, attendance, marks, biometric records and exams. Full refresh also reloads grade history and the academic calendar. Imported values are unverified until you compare them with VTOP.",
            style = mq(12.sp, color = Mq.dim, line = 18.sp), modifier = Modifier.padding(top = 16.dp))
        if (s.connected) {
            if (confirm) Text("This deletes saved academic data from this phone, signs out of the portal and forgets your VTOP login.", style = mq(12.sp, color = Mq.badText, line = 18.sp), modifier = Modifier.padding(top = 14.dp))
            Text(if (confirm) "Confirm disconnect" else "Disconnect VTOP", style = mq(14.sp, FontWeight.SemiBold, Mq.badText),
                modifier = Modifier.press { if (confirm) { onClose(); vm.disconnect { SessionHooks.clear() } } else confirm = true }.padding(vertical = 14.dp))
        }
    }
}
/** App-provided hook so the feature can clear the portal session without depending on the WebView module. */
object SessionHooks { var clear: () -> Unit = {} }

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
