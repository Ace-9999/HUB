package dev.personalhub.app.signals

import java.time.LocalDate

/**
 * Today's steps from the phone's step-counter chip, which reports a running total since boot.
 * [base] is the counter value where today started, [last] the newest reading and [carried]
 * steps already counted today before a reboot reset the counter. Pure so it can be unit tested.
 */
data class StepLog(val day: LocalDate, val base: Long, val last: Long, val carried: Long = 0) {
    val steps: Long get() = carried + (last - base).coerceAtLeast(0)

    /** Folds a new counter [reading] taken on [today] into the log. */
    fun record(reading: Long, today: LocalDate): StepLog = when {
        // New day: count from the last reading we saw (samples run every ~15 min, so the error near midnight is small).
        today != day -> StepLog(today, if (reading < last) 0 else last, reading)
        // Counter went backwards: the phone rebooted. Keep what was counted and restart from zero.
        reading < last -> StepLog(day, 0, reading, steps)
        else -> copy(last = reading)
    }

    companion object {
        /** First reading ever: today starts counting from here. */
        fun start(reading: Long, today: LocalDate) = StepLog(today, reading, reading)
        fun of(log: StepLog?, reading: Long, today: LocalDate) = log?.record(reading, today) ?: start(reading, today)
    }
}

/** Daily step totals ("2026-12-08=6121;2026-12-09=5872"), kept for the last [StepHistory.KEEP_DAYS] days. */
object StepHistory {
    const val KEEP_DAYS = 14L

    fun decode(text: String?): Map<LocalDate, Long> = text.orEmpty().split(';').mapNotNull { part ->
        val (d, n) = part.split('=').takeIf { it.size == 2 } ?: return@mapNotNull null
        runCatching { LocalDate.parse(d) to n.toLong() }.getOrNull()
    }.toMap()

    fun encode(days: Map<LocalDate, Long>): String = days.entries.sortedBy { it.key }.joinToString(";") { "${it.key}=${it.value}" }

    /** Stores [log]'s total for its day and drops days older than two weeks. */
    fun with(days: Map<LocalDate, Long>, log: StepLog): Map<LocalDate, Long> =
        (days + (log.day to log.steps)).filterKeys { !it.isBefore(log.day.minusDays(KEEP_DAYS)) }

    /** Monday-to-Sunday totals for the week holding [today]; [todaySteps] overrides the stored value for today. */
    fun week(days: Map<LocalDate, Long>, today: LocalDate, todaySteps: Long): List<Pair<LocalDate, Long>> {
        val monday = today.minusDays(today.dayOfWeek.value - 1L)
        return (0L..6L).map { monday.plusDays(it) }.map { d -> d to if (d == today) todaySteps else if (d.isAfter(today)) 0L else days[d] ?: 0L }
    }

    /** Share of the goal met on average over the days of this week so far (0..100). */
    fun weekPercent(week: List<Pair<LocalDate, Long>>, today: LocalDate, goal: Int): Int {
        val sofar = week.filter { !it.first.isAfter(today) }
        if (goal <= 0 || sofar.isEmpty()) return 0
        return (sofar.sumOf { minOf(it.second, goal.toLong()) } * 100 / (goal.toLong() * sofar.size)).toInt()
    }
}

/** "640 m" under a kilometre, otherwise "3.2 km". */
fun formatDistance(steps: Long, strideCm: Int): String {
    val metres = steps * strideCm / 100.0
    return if (metres < 1000) "${metres.toInt()} m" else "%.1f km".format(java.util.Locale.US, metres / 1000)
}
