package dev.personalhub.college.api

import kotlinx.coroutines.flow.Flow
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalTime
import kotlin.math.ceil
import kotlin.math.floor

// Stable academic domain models. No Room, WebView, portal HTML or presentation styling.
data class Semester(val id: String, val name: String)

data class Course(val code: String, val title: String, val type: String, val credits: Double?, val slot: String?,
    val venue: String?, val faculty: String?, val classId: String?) {
    val key: String get() = courseKey(code, type)
}

data class ClassMeeting(val courseCode: String, val component: String, val day: DayOfWeek, val start: LocalTime, val end: LocalTime,
    val slot: String, val venue: String?) {
    init { require(end > start) { "Meeting must end after it starts." } }
}

data class AttendanceRecord(val courseCode: String, val courseTitle: String?, val type: String, val slot: String?,
    val attended: Int, val total: Int, val portalPercent: Int?) {
    init { require(attended in 0..total) { "Attended classes cannot exceed total." } }
    val key: String get() = courseKey(courseCode, type)
    /** Raw ratio from counts; the portal's own percentage (which may round up) is shown separately. */
    val percent: Double? get() = if (total == 0) null else attended * 100.0 / total
}

data class MarkComponent(val courseCode: String, val courseType: String?, val title: String, val maxMark: Double?, val weightage: Double?,
    val scored: Double?, val weighted: Double?, val status: String?, val courseTitle: String? = null)

data class GradeRecord(val courseCode: String, val title: String, val type: String?, val credits: Double?, val grade: String, val examMonth: String?)

/** One exam sitting from Examination → Exam Schedule. Unknown fields stay null. */
data class ExamSlot(val examType: String, val courseCode: String, val courseTitle: String?, val courseType: String?, val date: java.time.LocalDate?,
    val session: String?, val reportingTime: String?, val examTime: String?, val venue: String?, val seatLocation: String?, val seatNumber: String?)

enum class CalendarKind { INSTRUCTIONAL, HOLIDAY, EXAM, OTHER }
/** One labelled day from Academics → Academic Calendar (portal source; never inferred). */
data class CalendarDay(val date: java.time.LocalDate, val label: String, val kind: CalendarKind)

fun calendarKind(label: String): CalendarKind {
    val l = label.lowercase()
    return when {
        Regex("""holiday|vacation|break|leave""").containsMatchIn(l) -> CalendarKind.HOLIDAY
        Regex("""\b(cat|fat|exam|assessment|test)""").containsMatchIn(l) -> CalendarKind.EXAM
        l.contains("instructional") -> CalendarKind.INSTRUCTIONAL
        else -> CalendarKind.OTHER
    }
}

/** Grade range for one letter in one course, as published (e.g. "A" -> "65 - 72"). */
data class GradeRange(val grade: String, val range: String)
/** One graded course from Examination -> Grade View, with its assessment breakdown and ranges. */
data class GradedCourse(val code: String, val title: String, val type: String?, val credits: Double?, val gradingType: String?,
    val grandTotal: Double?, val grade: String?, val components: List<MarkComponent> = emptyList(), val ranges: List<GradeRange> = emptyList())
/** One semester's Grade View. [portalGpa] is the GPA exactly as VTOP prints it; the app never computes a semester GPA. */
data class SemesterResult(val semester: Semester, val courses: List<GradedCourse>, val portalGpa: Double? = null) {
    val credits: Double get() = courses.sumOf { it.credits ?: 0.0 }
}

/**
 * Academics -> Biometric Info, kept as the portal's own table (headers + text rows) because its columns vary.
 * [note] is a short structure-only explanation when no table was recognised (never portal text).
 */
data class BiometricLog(val headers: List<String>, val rows: List<List<String>>, val syncedAt: Instant, val note: String? = null)

data class CgpaSummary(val creditsRegistered: Double?, val creditsEarned: Double?, val cgpa: Double?)

enum class Dataset(val label: String) { TIMETABLE("Timetable"), ATTENDANCE("Attendance"), MARKS("Marks"), GRADES("Grade history"), EXAMS("Exam schedule"), CALENDAR("Academic calendar"), RESULTS("Semester results") }
enum class ImportState { OK, EMPTY, FAILED, SKIPPED }
data class DatasetStatus(val dataset: Dataset, val state: ImportState, val rows: Int, val detail: String)

/** One validated acquisition. Datasets that failed keep their previously saved rows (see CollegeRepository.save). */
data class CollegeImport(
    val semester: Semester, val semesters: List<Semester>, val syncedAt: Instant,
    val courses: List<Course> = emptyList(), val meetings: List<ClassMeeting> = emptyList(),
    val attendance: List<AttendanceRecord> = emptyList(), val marks: List<MarkComponent> = emptyList(),
    val grades: List<GradeRecord> = emptyList(), val summary: CgpaSummary? = null,
    val statuses: List<DatasetStatus> = emptyList(),
    val exams: List<ExamSlot> = emptyList(), val calendar: List<CalendarDay> = emptyList(),
    val results: List<SemesterResult> = emptyList(),
) {
    fun ok(dataset: Dataset) = statuses.any { it.dataset == dataset && it.state in setOf(ImportState.OK, ImportState.EMPTY) }
}

data class CollegeSnapshot(
    val semester: Semester? = null, val semesters: List<Semester> = emptyList(), val syncedAt: Instant? = null,
    val courses: List<Course> = emptyList(), val meetings: List<ClassMeeting> = emptyList(),
    val attendance: List<AttendanceRecord> = emptyList(), val marks: List<MarkComponent> = emptyList(),
    val grades: List<GradeRecord> = emptyList(), val summary: CgpaSummary? = null, val statuses: List<DatasetStatus> = emptyList(),
    val exams: List<ExamSlot> = emptyList(), val calendar: List<CalendarDay> = emptyList(),
    val results: List<SemesterResult> = emptyList(),
    /** Marks of every synced semester (including the current one), from the main sync or a marks-only sync. */
    val marksBySemester: Map<String, List<MarkComponent>> = emptyMap(),
    /** When each semester's marks were last downloaded. */
    val marksSyncedAt: Map<String, Instant> = emptyMap(),
    val biometric: BiometricLog? = null,
    /** Registered courses (with credits) of every semester that has been synced, including the current one. */
    val coursesBySemester: Map<String, List<Course>> = emptyMap(),
) {
    /** Marks for [semesterId]; the current semester falls back to [marks]. */
    fun marksFor(semesterId: String?): List<MarkComponent> = if (semesterId == null || semesterId == semester?.id) marks else marksBySemester[semesterId].orEmpty()
    fun calendarOn(day: java.time.LocalDate) = calendar.filter { it.date == day }
    fun examsOn(day: java.time.LocalDate) = exams.filter { it.date == day }
    val connected: Boolean get() = syncedAt != null
    fun meetingsOn(day: DayOfWeek) = meetings.filter { it.day == day }.sortedBy { it.start }
    fun course(code: String, component: String? = null): Course? =
        courses.firstOrNull { it.code == code && (component == null || componentOf(it.type) == componentOf(component)) } ?: courses.firstOrNull { it.code == code }
}

interface CollegeRepository {
    val snapshots: Flow<CollegeSnapshot>
    /** Atomically replaces each successfully imported dataset; failed datasets keep their cached rows. */
    suspend fun save(import: CollegeImport)
    suspend fun clear()
    /** Marks-only sync: replaces the marks of [semester] only; nothing else changes. */
    suspend fun saveMarks(semester: Semester, marks: List<MarkComponent>, at: Instant) {}
    /** Registered courses of a semester other than the current one; used when restoring a backup. */
    suspend fun saveCourses(semesterId: String, courses: List<Course>) {}
    /** Biometric-only sync: replaces the saved biometric log. */
    suspend fun saveBiometric(log: BiometricLog) {}
    /** Restores a full snapshot (clear + import with the original sync time and statuses). */
    suspend fun replaceAll(s: CollegeSnapshot) {
        clear()
        val sem = s.semester ?: return
        save(CollegeImport(sem, s.semesters, s.syncedAt ?: java.time.Instant.EPOCH, s.courses, s.meetings, s.attendance, s.marks, s.grades, s.summary,
            Dataset.entries.map { d -> s.statuses.firstOrNull { it.dataset == d }?.takeIf { it.state == ImportState.OK || it.state == ImportState.EMPTY }
                ?: DatasetStatus(d, ImportState.OK, 0, "restored from backup") }, s.exams, s.calendar, s.results))
        s.marksBySemester.filterKeys { it != sem.id }.forEach { (id, rows) ->
            saveMarks(s.semesters.firstOrNull { it.id == id } ?: Semester(id, id), rows, s.marksSyncedAt[id] ?: s.syncedAt ?: java.time.Instant.EPOCH)
        }
        s.coursesBySemester.filterKeys { it != sem.id }.forEach { (id, rows) -> saveCourses(id, rows) }
        s.biometric?.let { saveBiometric(it) }
    }
}

fun courseKey(code: String, type: String) = "$code|${componentOf(type)}"
/** Normalises portal type labels (TH, ETH, Embedded Theory, LO, ELA, Lab Only…) to theory/lab/project/other. */
fun componentOf(type: String): String {
    val t = type.uppercase().replace(" ", "")
    return when {
        t.contains("LAB") || t == "LO" || t == "ELA" || t == "LA" -> "LAB"
        t.contains("PROJECT") || t == "EPJ" || t == "PJT" || t == "PJ" -> "PROJECT"
        t.contains("THEORY") || t == "TH" || t == "ETH" || t == "SS" || t.contains("SOFTSKILL") -> "THEORY"
        else -> t.ifEmpty { "OTHER" }
    }
}

// ---------------------------------------------------------------- attendance
data class AttendancePlan(val target: Int, val canSkip: Int, val mustAttend: Int)
/** Classes that can be missed while staying at/above target, or consecutive classes needed to reach it. */
fun attendancePlan(attended: Int, total: Int, targetPercent: Int = 75): AttendancePlan {
    require(targetPercent in 1..99)
    val t = targetPercent / 100.0
    if (total == 0) return AttendancePlan(targetPercent, 0, 0)
    val mustAttend = if (attended >= t * total) 0 else ceil((t * total - attended) / (1 - t) - 1e-9).toInt()
    val canSkip = if (attended < t * total) 0 else floor(attended / t - total + 1e-9).toInt()
    return AttendancePlan(targetPercent, canSkip, mustAttend)
}

// ---------------------------------------------------------------- grades
/** VIT 10-point letter scale. N/W/U-type outcomes are not grade points and are excluded. */
val gradePoints: Map<String, Int> = linkedMapOf("S" to 10, "A" to 9, "B" to 8, "C" to 7, "D" to 6, "E" to 5, "F" to 0)
val scenarioGrades: List<String> = listOf("F", "E", "D", "C", "B", "A", "S")

data class GpaResult(val gpa: Double?, val credits: Double)
/** Credit-weighted GPA over courses with a known letter and positive credits. */
fun gpa(items: List<Pair<Double, String>>): GpaResult {
    val valid = items.filter { it.first > 0 && it.second in gradePoints }
    val credits = valid.sumOf { it.first }
    return GpaResult(if (credits == 0.0) null else valid.sumOf { it.first * gradePoints.getValue(it.second) } / credits, credits)
}

/** One subject to predict a grade for. [passFail] courses carry credits but no grade points; [actual] is a published grade. */
data class PredictCourse(val code: String, val title: String, val credits: Double, val passFail: Boolean, val actual: String? = null)

/** Grades are predicted for the semester before the selected one, whose results are the next to come out. */
fun predictionSemester(s: CollegeSnapshot): Semester? = s.semester?.let { previousSemester(s.semesters, it) ?: it }

/**
 * The courses of [semesterId] as VTOP grades them: one grade per course code, so an embedded course's theory and lab credits
 * are added up. Published results win over the timetable. Codes ending in N (e.g. BSSC102N) are pass/fail.
 */
fun predictionCourses(s: CollegeSnapshot, semesterId: String): List<PredictCourse> {
    fun passFail(code: String, grade: String?) = if (grade == null) code.endsWith("N") else grade == "P"
    s.results.firstOrNull { it.semester.id == semesterId }?.courses?.takeIf { it.isNotEmpty() }?.let { list ->
        return list.filter { (it.credits ?: 0.0) > 0 }.distinctBy { it.code }.map { PredictCourse(it.code, it.title, it.credits!!, passFail(it.code, it.grade), it.grade) }
    }
    val registered = s.coursesBySemester[semesterId] ?: if (semesterId == s.semester?.id) s.courses else emptyList()
    return registered.filter { (it.credits ?: 0.0) > 0 }.groupBy { it.code }.map { (code, parts) ->
        PredictCourse(code, parts.first().title, parts.distinctBy { componentOf(it.type) }.sumOf { it.credits!! }, passFail(code, null))
    }
}

/** Grade points already earned. [exact] = recomputed from every graded course and equal to the CGPA VTOP prints. */
data class CgpaBase(val points: Double, val credits: Double, val exact: Boolean)

/**
 * The base a predicted semester is added to. Pass/fail credits never count. Courses in [replacing] are left out, so a repeated
 * or already published course isn't counted twice. Falls back to the printed CGPA if the grade history doesn't add up to it.
 */
fun cgpaBase(s: CollegeSnapshot, replacing: Set<String>): CgpaBase? {
    val official = s.summary?.cgpa
    val graded = latestAttempts(s.grades).filter { (it.credits ?: 0.0) > 0 && it.grade in gradePoints }
    fun points(l: List<GradeRecord>) = l.sumOf { it.credits!! * gradePoints.getValue(it.grade) }
    fun credits(l: List<GradeRecord>) = l.sumOf { it.credits!! }
    for (l in listOf(graded, graded.filter { it.grade != "F" })) {
        if (official == null || l.isEmpty() || kotlin.math.abs(points(l) / credits(l) - official) > 0.0101) continue
        return l.filter { it.courseCode !in replacing }.let { CgpaBase(points(it), credits(it), true) }
    }
    val base = credits(graded).takeIf { it > 0 } ?: s.summary?.creditsEarned ?: return null
    if (official == null) return null
    val out = graded.filter { it.courseCode in replacing }
    return CgpaBase(official * base - points(out), base - credits(out), false)
}

/** CGPA after adding [scenario] (credits to letter) to [base]; null when nothing is graded. */
fun predictedCgpa(base: CgpaBase, scenario: List<Pair<Double, String>>): Double? {
    val g = gpa(scenario); val credits = base.credits + g.credits
    return if (credits <= 0) null else (base.points + (g.gpa ?: 0.0) * g.credits) / credits
}

/** Latest attempt per course code in portal order (later rows supersede earlier attempts). */
fun latestAttempts(grades: List<GradeRecord>): List<GradeRecord> = grades.groupBy { it.courseCode }.map { it.value.last() }

/**
 * Marks that appeared (or changed score) in [after] compared with what was saved before, for the same semester only.
 * The first sync of a semester returns nothing, so connecting never floods the inbox with old marks.
 */
/**
 * Calendar entries worth showing for [date]: instructional-day entries for other programmes are dropped when the calendar
 * has "General Semester" entries (only those matter to the owner); duplicates are removed. Holidays, exams and events stay.
 */
fun CollegeSnapshot.relevantCalendarOn(date: java.time.LocalDate): List<CalendarDay> {
    val general = calendar.any { it.kind == CalendarKind.INSTRUCTIONAL && it.label.contains("general", ignoreCase = true) }
    return calendarOn(date).filter { d -> d.kind != CalendarKind.INSTRUCTIONAL || !general || d.label.contains("general", ignoreCase = true) }.distinctBy { it.label.lowercase() }
}

/** Holidays and exam days (calendar CAT/FAT label, or any paper in the exam schedule) have no regular classes. */
fun CollegeSnapshot.noClassesOn(date: java.time.LocalDate): Boolean =
    calendarOn(date).any { it.kind == CalendarKind.HOLIDAY || it.kind == CalendarKind.EXAM } || exams.any { it.date == date }

/** Marks-only sync: new or changed scores for [semesterId]; nothing on the first download of that semester. */
fun newMarks(before: CollegeSnapshot, semesterId: String, after: List<MarkComponent>): List<MarkComponent> {
    val previous = before.marksFor(semesterId)
    if (before.syncedAt == null || previous.isEmpty()) return emptyList()
    val old = previous.associateBy { Triple(it.courseCode, it.courseType, it.title) }
    return after.filter { m -> m.scored != null && old[Triple(m.courseCode, m.courseType, m.title)]?.scored != m.scored }
}

fun newMarks(before: CollegeSnapshot, after: CollegeImport): List<MarkComponent> {
    if (before.syncedAt == null || before.semester?.id != after.semester.id || before.marks.isEmpty()) return emptyList()
    val old = before.marks.associateBy { Triple(it.courseCode, it.courseType, it.title) }
    return after.marks.filter { m -> m.scored != null && old[Triple(m.courseCode, m.courseType, m.title)]?.scored != m.scored }
}

/**
 * The semester before [current]. VTOP ids sort by date ("CH20252605" Winter 2025-26 < "CH20262701" Fall 2026-27), so it is
 * the largest id below the current one; ids of any other shape fall back to the portal's newest-first list order.
 */
fun previousSemester(semesters: List<Semester>, current: Semester): Semester? {
    val dated = Regex("[A-Za-z]*\\d{6,}")
    if (semesters.all { it.id.matches(dated) } && current.id.matches(dated))
        return semesters.filter { it.id.length == current.id.length && it.id < current.id }.maxByOrNull { it.id }
    val i = semesters.indexOfFirst { it.id == current.id }
    return if (i >= 0) semesters.getOrNull(i + 1) else null
}