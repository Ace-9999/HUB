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

/** "640 m" under a kilometre, otherwise "3.2 km". */
fun formatDistance(steps: Long, strideCm: Int): String {
    val metres = steps * strideCm / 100.0
    return if (metres < 1000) "${metres.toInt()} m" else "%.1f km".format(java.util.Locale.US, metres / 1000)
}
