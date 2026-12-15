package dev.personalhub.feature.college

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import dev.personalhub.college.api.CollegeSnapshot
import java.time.LocalDateTime
import dev.personalhub.design.R as DesignR

/** A drawn widget: the picture, what it says, and when it stops being true. */
class NextClassTicket(val image: Bitmap, val description: String, val changesAt: LocalDateTime)

/**
 * Draws the next class as a ticket: details on the left, a tear-off stub in the course colour with its attendance on the right.
 * It is a bitmap because home screen widgets can't use the app's fonts or poster art. [w] and [h] are in dp.
 */
fun nextClassTicket(context: Context, s: CollegeSnapshot, now: LocalDateTime, w: Float, h: Float): NextClassTicket {
    val d = context.resources.displayMetrics.density
    val image = Bitmap.createBitmap((w * d).toInt().coerceIn(1, 1600), (h * d).toInt().coerceIn(1, 1600), Bitmap.Config.ARGB_8888)
    val c = android.graphics.Canvas(image).apply { scale(d, d) }
    fun font(id: Int): Typeface = context.resources.getFont(id)
    val bold = font(DesignR.font.be_vietnam_bold); val semi = font(DesignR.font.be_vietnam_semibold); val medium = font(DesignR.font.be_vietnam_medium)
    val display = font(DesignR.font.archivo_black)
    fun paint(size: Float, face: Typeface, color: Color) = TextPaint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply { textSize = size; typeface = face; this.color = color.toArgb() }
    fun fill(color: Color) = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color.toArgb() }
    /** Draws text at [x], [y] (top) and returns its height. */
    fun text(t: String, p: TextPaint, x: Float, y: Float, width: Float, lines: Int = 1, align: Layout.Alignment = Layout.Alignment.ALIGN_NORMAL): Float {
        val l = StaticLayout.Builder.obtain(t, 0, t.length, p, width.toInt().coerceAtLeast(1)).setAlignment(align).setIncludePad(false).setMaxLines(lines).setEllipsize(TextUtils.TruncateAt.END).build()
        c.save(); c.translate(x, y); l.draw(c); c.restore()
        return l.height.toFloat()
    }

    val radius = 28f; val pad = 18f; val short = h < 130f
    val clip = android.graphics.Path().apply { addRoundRect(0f, 0f, w, h, radius, radius, android.graphics.Path.Direction.CW) }
    c.drawPath(clip, fill(Mq.card))
    val ahead = classesAhead(s, now, 2)
    val next = ahead.firstOrNull()
    val midnight = now.toLocalDate().plusDays(1).atStartOfDay()

    if (next == null) {
        val title = if (s.connected) "No classes coming up" else "Connect VTOP"
        val body = if (s.connected) "Nothing on your timetable for the next week." else "Open HUB to bring in your timetable."
        val top = (h - 60f) / 2
        text(title, paint(20f, bold, Mq.fg), pad, top, w - 2 * pad)
        text(body, paint(13.5f, medium, Mq.soft), pad, top + 32f, w - 2 * pad, 2)
        return NextClassTicket(image, "$title. $body", midnight)
    }

    val m = next.meeting; val day = next.at.toLocalDate(); val today = now.toLocalDate()
    val live = !next.at.isAfter(now)
    val title = clean(next.course?.title ?: m.courseCode)
    val kind = componentLabel(m.component)
    val a = attendanceFor(s, m.courseCode, m.component)
    val pct = a?.percent?.let { "%.0f%%".format(Math.floor(it)) }

    // Stub: the course's poster, cut out to the ticket shape.
    val stub = (w * 0.31f).coerceIn(84f, 130f); val cut = w - stub
    c.save(); c.clipRect(cut, 0f, w, h); c.translate(cut, 0f)
    // The corner is rounded with a mask so its edge stays smooth.
    val layer = c.saveLayer(0f, 0f, stub, h, null)
    c.drawRoundRect(-radius * 2, 0f, stub, h, radius, radius, fill(Color.White))
    val keep = c.saveLayer(0f, 0f, stub, h, Paint().apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC_IN) })
    CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, Canvas(c), Size(stub, h)) { drawPoster(hue(s, m.courseCode), m.courseCode.hashCode(), Color.Transparent); drawRect(Color.Black.copy(alpha = 0.16f)) }
    c.restoreToCount(keep); c.restoreToCount(layer); c.restore()
    val center = Layout.Alignment.ALIGN_CENTER
    val big = paint(if (pct == "100%") 31f else 35f, display, Color.White).apply { while (measureText(pct ?: "–") > stub - 18f) textSize -= 1f }
    val small = paint(12.5f, semi, Color.White)
    if (short) { text(pct ?: "–", big, cut, h / 2 - 25f, stub, 1, center); text("attended", small, cut, h / 2 + 11f, stub, 1, center) }
    else {
        val mid = h / 2
        text("Attendance", small, cut, mid - 50f, stub, 1, center)
        text(pct ?: "–", big, cut, mid - 29f, stub, 1, center)
        text(a?.let { "${it.attended} of ${it.total}" } ?: "No record", small, cut, mid + 12f, stub, 1, center)
        a?.let { r ->
            // Advice for the app's default 75% target.
            val advice = need(r, 75).replace("Attend the next", "Attend next").replace("Don't miss the next one", "Don't miss next")
            val low = (r.percent ?: 100.0) < 75
            val p = paint(11f, bold, if (low) Color.White else Mq.ink); while (p.measureText(advice) > stub - 26f) p.textSize -= 0.5f
            val half = p.measureText(advice) / 2 + 8f; val cx = cut + stub / 2
            c.drawRoundRect(cx - half, mid + 35f, cx + half, mid + 56f, 10.5f, 10.5f, fill(if (low) Mq.bad else Color.White))
            text(advice, p, cut, mid + 45.5f - (p.descent() - p.ascent()) / 2, stub, 1, center)
        }
    }

    // Left side.
    val width = cut - pad - 14f
    val whenText = if (live) "On now, till ${m.end.format(timeFmt)}" else "${when (day) { today -> "Today"; today.plusDays(1) -> "Tomorrow"; else -> day.dayOfWeek.full() }}, ${m.start.format(timeFmt)}"
    var y = if (short) 13f else pad
    y += text(whenText, paint(14f, semi, if (live) Mq.goodText else Mq.lilac), pad, y, width) + if (short) 1f else 5f
    y += text(title, paint(if (short) 16.5f else 20f, bold, Mq.fg), pad, y, width, if (short) 1 else 2)
    val then = ahead.getOrNull(1)
    val sub = if (live && then != null && then.at.toLocalDate() == today) "Then ${then.meeting.start.format(timeFmt)}, ${clean(then.course?.title ?: then.meeting.courseCode)}" else if (live) "Last class today" else "Till ${m.end.format(timeFmt)}"
    val pillH = if (short) 23f else 28f; val pillY = h - pillH - if (short) 12f else pad
    if (!short && y + 22f < pillY) text(sub, paint(13f, medium, Mq.soft), pad, y + 4f, width)
    // Theory is an outlined pill, a lab is filled, so the two differ at a glance.
    var x = pad
    fun pill(t: String, filled: Boolean) {
        val p = paint(13f, semi, if (filled) Mq.ink else Mq.fg); val pw = p.measureText(t) + 24f
        if (x + pw > cut - 10f) return
        if (filled) c.drawRoundRect(x, pillY, x + pw, pillY + pillH, pillH / 2, pillH / 2, fill(Color.White))
        else c.drawRoundRect(x + .5f, pillY + .5f, x + pw - .5f, pillY + pillH - .5f, pillH / 2, pillH / 2, fill(Color(0xFF6A6A70)).apply { style = Paint.Style.STROKE; strokeWidth = 1f })
        c.drawText(t, x + 12f, pillY + pillH / 2 - (p.ascent() + p.descent()) / 2, p); x += pw + 7f
    }
    pill(kind, kind == "Lab"); m.venue?.takeIf { it.isNotBlank() }?.let { pill(it, false) }

    // Perforation: notches and dashes are punched right through to the wallpaper.
    val punch = Paint(Paint.ANTI_ALIAS_FLAG).apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.CLEAR) }
    c.drawCircle(cut, 0f, 9f, punch); c.drawCircle(cut, h, 9f, punch)
    var dash = 16f; while (dash < h - 16f) { c.drawRoundRect(cut - 1.25f, dash, cut + 1.25f, minOf(dash + 5f, h - 13f), 1.25f, 1.25f, punch); dash += 10f }

    val end = day.atTime(m.end)
    val description = "Next class: $title, $kind, $whenText" + (m.venue?.let { ", room $it" } ?: "") + (a?.let { ". Attendance ${pct ?: "not recorded"}, ${it.attended} of ${it.total}" } ?: "")
    return NextClassTicket(image, description, listOf(if (live) end else next.at, midnight).min())
}
