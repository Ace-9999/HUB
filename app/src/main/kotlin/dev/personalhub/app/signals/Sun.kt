package dev.personalhub.app.signals

import java.time.Instant
import java.time.LocalDate
import java.time.ZonedDateTime
import kotlin.math.*

/** Offline sunrise/sunset (the standard "sunrise equation", accurate to about a minute). */
object Sun {
    data class Event(val sunrise: Boolean, val at: Instant)

    /** Sunrise and sunset on [date] at the place, or null during polar day/night. */
    fun times(date: LocalDate, lat: Double, lon: Double): Pair<Instant, Instant>? {
        val n = date.toEpochDay() - 10957.0 // days since 2000-01-01 (J2000)
        val jStar = n - lon / 360.0
        val m = (357.5291 + 0.98560028 * jStar).mod(360.0)
        val mr = Math.toRadians(m)
        val c = 1.9148 * sin(mr) + 0.0200 * sin(2 * mr) + 0.0003 * sin(3 * mr)
        val lambda = Math.toRadians((m + c + 180 + 102.9372).mod(360.0))
        val transit = 2451545.0 + jStar + 0.0053 * sin(mr) - 0.0069 * sin(2 * lambda)
        val decl = asin(sin(lambda) * sin(Math.toRadians(23.4397)))
        val phi = Math.toRadians(lat)
        val cosW = (sin(Math.toRadians(-0.833)) - sin(phi) * sin(decl)) / (cos(phi) * cos(decl))
        if (cosW < -1 || cosW > 1) return null
        val w = Math.toDegrees(acos(cosW)) / 360.0
        fun instant(j: Double) = Instant.ofEpochMilli(((j - 2440587.5) * 86_400_000).roundToLong())
        return instant(transit - w) to instant(transit + w)
    }

    /** Whichever of sunrise or sunset comes next after [now] (tomorrow's sunrise once the sun has set). */
    fun next(now: ZonedDateTime, lat: Double, lon: Double): Event? {
        val today = times(now.toLocalDate(), lat, lon) ?: return null
        val t = now.toInstant()
        return when {
            t < today.first -> Event(true, today.first)
            t < today.second -> Event(false, today.second)
            else -> times(now.toLocalDate().plusDays(1), lat, lon)?.let { Event(true, it.first) }
        }
    }
}
