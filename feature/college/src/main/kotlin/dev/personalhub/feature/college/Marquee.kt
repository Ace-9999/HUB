package dev.personalhub.feature.college

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.personalhub.design.BeVietnam
import dev.personalhub.design.HubDisplayFont
import dev.personalhub.design.HubIcons

/*
 * "Marquee": the College tab's visual language, shaped like a city-guide / ticketing app. Near-black page, violet
 * banner, charcoal cards with hairline rims, poster art generated per course, rating-style badges and white pill CTAs.
 * Always dark. All artwork is drawn here; nothing is bundled from another app.
 */
object Mq {
    val bg = Color(0xFF121214)
    val bar = Color(0xFF1C1C1F)
    val card = Color(0xFF1E1E21)
    val raised = Color(0xFF2B2B2E)
    val rim = Color(0xFF38383C)
    val fg = Color(0xFFFAFAFA)
    val soft = Color(0xFFB4B4BA)
    val dim = Color(0xFF8C8C94)
    val violet = Color(0xFF6C47FF)
    val lilac = Color(0xFFBBA8FF)
    val good = Color(0xFF248A0E)
    val goodText = Color(0xFF7BD968)
    val bad = Color(0xFFC93434)
    val badText = Color(0xFFFF8C82)
    val amber = Color(0xFFF2C14E)
    val ink = Color(0xFF121214)
    /** One hue per course; posters, logos and grid cells all share it. */
    val course = listOf(Color(0xFF7C5CFF), Color(0xFF16A697), Color(0xFFF07A2B), Color(0xFFE0498D), Color(0xFF3B82F0), Color(0xFFC99A12), Color(0xFF37A556), Color(0xFFE2534B))
    val navOff = Color(0xFFB4B4BA)
}

internal val Edge = 16.dp
internal fun mq(size: TextUnit, weight: FontWeight = FontWeight.Normal, color: Color = Mq.fg, line: TextUnit = size * 1.32f) =
    TextStyle(fontFamily = BeVietnam, fontSize = size, fontWeight = weight, color = color, lineHeight = line)
internal fun mix(a: Color, b: Color, t: Float) = lerp(a, b, t)

// ---------------------------------------------------------------- Banner and poster art
/** Violet stage with a halftone dot texture that thins out towards the top. */
internal fun DrawScope.drawStage() {
    drawRect(Brush.verticalGradient(0f to Color(0xFF17082F), 0.28f to Color(0xFF35177C), 0.72f to Color(0xFF6C39DC), 1f to Color(0xFF40198C)))
    val step = 9.dp.toPx(); val h = minOf(size.height, 300.dp.toPx())
    var y = 0f; var row = 0
    while (y < h) {
        val t = y / h; val r = 2.6.dp.toPx() * kotlin.math.sin(t * Math.PI.toFloat())
        var x = if (row % 2 == 0) 0f else step / 2
        while (x < size.width) { drawCircle(Color(0x1FB48CFF), r, Offset(x, y)); x += step }
        y += step * 0.8f; row++
    }
}

/** Abstract poster for a course: the hue and one of four motifs both come from its [seed]. */
internal fun DrawScope.drawPoster(color: Color, seed: Int, fade: Color = Color(0xFF0C0C0E)) {
    val w = size.width; val h = size.height
    drawRect(Brush.linearGradient(listOf(mix(color, Color.White, 0.16f), color, mix(color, Color.Black, 0.6f)), Offset.Zero, Offset(w, h)))
    val light = Color.White.copy(alpha = 0.13f); val dark = Color.Black.copy(alpha = 0.16f)
    when (Math.floorMod(seed, 4)) {
        0 -> { val c = Offset(w * 0.76f, h * 0.26f); (6 downTo 1).forEach { drawCircle(if (it % 2 == 0) light else dark, w * 0.13f * it, c) } }
        1 -> rotate(-28f, Offset(w / 2, h / 2)) { (-3..9).forEach { i -> drawRect(if (i % 2 == 0) light else dark, Offset(w * 0.15f * i, -h), Size(w * 0.085f, h * 3)) } }
        2 -> { val s = w / 9f; for (r in 0..(h / s).toInt()) for (c in 0..9) drawCircle(light, s * (0.09f + 0.035f * ((r + c) % 7)), Offset(c * s + if (r % 2 == 0) 0f else s / 2, r * s)) }
        else -> (0..4).forEach { i ->
            val y = h * (0.16f + 0.15f * i)
            drawPath(Path().apply { moveTo(0f, y); cubicTo(w * 0.3f, y - h * 0.2f, w * 0.62f, y + h * 0.2f, w, y - h * 0.06f); lineTo(w, h); lineTo(0f, h); close() }, if (i % 2 == 0) light else dark)
        }
    }
    if (fade != Color.Transparent) drawRect(Brush.verticalGradient(0.3f to Color.Transparent, 1f to fade.copy(alpha = 0.95f)))
}

/** Small poster thumbnail carrying the course's three-digit number, used like a venue logo. */
@Composable internal fun CourseLogo(code: String, color: Color, size: Dp = 46.dp, round: Boolean = false) {
    Box(Modifier.size(size).clip(if (round) CircleShape else RoundedCornerShape(size / 5)).drawBehind { drawPoster(color, code.hashCode(), Color.Transparent) }, contentAlignment = Alignment.Center) {
        Text(code, style = TextStyle(fontFamily = HubDisplayFont, fontSize = (size.value * 0.31f).sp, color = Color.White), maxLines = 1)
    }
}

// ---------------------------------------------------------------- Controls
@Composable internal fun MqRound(icon: ImageVector, label: String, size: Dp = 40.dp, fill: Color = Color(0x26FFFFFF), badge: Int = 0, onClick: () -> Unit) {
    Box {
        Box(Modifier.press(label, depth = 0.88f, onClick = onClick).size(size).clip(CircleShape).background(fill).border(1.dp, Color(0x1FFFFFFF), CircleShape), contentAlignment = Alignment.Center) {
            Icon(icon, label, tint = Mq.fg, modifier = Modifier.size(size * 0.52f))
        }
        if (badge > 0) Box(Modifier.align(Alignment.TopEnd).size(17.dp).clip(CircleShape).background(Mq.bad), contentAlignment = Alignment.Center) {
            Text(if (badge > 9) "9+" else "$badge", style = mq(9.sp, FontWeight.Bold))
        }
    }
}
/** Top-bar button the app module can place (bell, settings). */
@Composable fun MarqueeIconButton(icon: ImageVector, description: String, badge: Int = 0, onClick: () -> Unit) = MqRound(icon, description, badge = badge, onClick = onClick)

@Composable internal fun MqSection(title: String, sub: String? = null, modifier: Modifier = Modifier, trailing: (@Composable () -> Unit)? = null) {
    Row(modifier.fillMaxWidth().padding(start = Edge, end = Edge, top = 34.dp, bottom = 14.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = mq(19.sp, FontWeight.SemiBold))
            sub?.let { Text(it, style = mq(13.sp, color = Mq.dim), modifier = Modifier.padding(top = 2.dp)) }
        }
        trailing?.invoke()
    }
}

/** Primary action: white capsule, black label. */
@Composable internal fun MqCta(text: String, modifier: Modifier = Modifier, big: Boolean = false, tone: Color = Color.White, onClick: () -> Unit) {
    Box(modifier.press(onClick = onClick).clip(CircleShape).background(tone).heightIn(min = if (big) 50.dp else 36.dp).padding(horizontal = if (big) 22.dp else 18.dp), contentAlignment = Alignment.Center) {
        Text(text, style = mq(if (big) 15.sp else 13.5.sp, FontWeight.SemiBold, if (tone == Color.White) Mq.ink else Mq.fg), maxLines = 1)
    }
}

@Composable internal fun MqChip(text: String, on: Boolean, icon: ImageVector? = null, onClick: () -> Unit) {
    val rim by animateColorAsState(if (on) Color.White else Mq.rim, tween(180), label = "chip")
    val fill by animateColorAsState(if (on) Mq.raised else Mq.card, tween(180), label = "chipFill")
    Row(Modifier.press(role = Role.Tab, onClick = onClick).clip(CircleShape).background(fill).border(1.dp, rim, CircleShape).semantics { selected = on }
        .heightIn(min = 38.dp).padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        icon?.let { Icon(it, null, tint = if (on) Mq.lilac else Mq.soft, modifier = Modifier.size(16.dp)) }
        Text(text, style = mq(13.5.sp, FontWeight.Medium), maxLines = 1, softWrap = false)
    }
}
@Composable internal fun MqChips(modifier: Modifier = Modifier, content: @Composable RowScope.() -> Unit) =
    Row(modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = Edge), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically, content = content)

/** Rating-style badge. */
@Composable internal fun MqBadge(text: String, color: Color, modifier: Modifier = Modifier, size: TextUnit = 13.sp) =
    Text(text, style = mq(size, FontWeight.Bold), maxLines = 1, softWrap = false, modifier = modifier.clip(RoundedCornerShape(9.dp)).background(color).padding(horizontal = 7.dp, vertical = 2.dp))

internal fun Modifier.mqCard(radius: Dp = 20.dp, fill: Color = Mq.card): Modifier {
    val shape = RoundedCornerShape(radius)
    return clip(shape).background(fill).border(1.dp, Mq.rim, shape)
}

/** Showtime-style box: a strong value over a small note, with an optional caption underneath. */
@Composable internal fun MqSlot(value: String, note: String?, modifier: Modifier = Modifier, caption: String? = null, color: Color = Mq.fg, rim: Color = Mq.rim) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(13.dp)).background(Mq.card).border(1.dp, rim, RoundedCornerShape(13.dp)).heightIn(min = 54.dp).padding(horizontal = 4.dp, vertical = 7.dp),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            Text(value, style = mq(14.5.sp, FontWeight.Medium, color), maxLines = 1, overflow = TextOverflow.Ellipsis)
            note?.let { Text(it, style = mq(11.sp, FontWeight.Medium, Mq.dim), maxLines = 1, overflow = TextOverflow.Ellipsis) }
        }
        caption?.let { Text(it, style = mq(10.5.sp, FontWeight.Medium, Mq.soft), textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 5.dp, start = 2.dp, end = 2.dp)) }
    }
}

@Composable internal fun MqNote(text: String, modifier: Modifier = Modifier) =
    Text(text, style = mq(12.sp, color = Mq.dim, line = 18.sp), modifier = modifier.fillMaxWidth().padding(horizontal = Edge, vertical = 14.dp))
@Composable internal fun MqRule(thick: Boolean = false) = Box(Modifier.fillMaxWidth().height(if (thick) 2.dp else 1.dp).background(Color(0xFF26262A)))

@Composable internal fun MqProgress(fraction: Float, target: Float, color: Color, modifier: Modifier = Modifier) {
    val grow = rise(fraction)
    Canvas(modifier.fillMaxWidth().height(10.dp)) {
        val h = 4.dp.toPx(); val y = (size.height - h) / 2; val r = CornerRadius(h, h)
        drawRoundRect(Color(0xFF3A3A3E), Offset(0f, y), Size(size.width, h), r)
        if (fraction > 0) drawRoundRect(color, Offset(0f, y), Size(size.width * fraction.coerceIn(0f, 1f) * grow, h), r)
        val x = size.width * target; drawLine(Color.White, Offset(x, 0f), Offset(x, size.height), 2.dp.toPx(), StrokeCap.Round)
    }
}

@Composable internal fun MqEmpty(art: Art, title: String, body: String, action: String? = null, onAction: () -> Unit = {}) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 32.dp, vertical = 52.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        ArtIcon(art, 92.dp)
        Text(title, style = mq(19.sp, FontWeight.SemiBold), textAlign = TextAlign.Center, modifier = Modifier.padding(top = 18.dp))
        Text(body, style = mq(13.5.sp, color = Mq.dim, line = 20.sp), textAlign = TextAlign.Center, modifier = Modifier.padding(top = 6.dp))
        action?.let { MqCta(it, Modifier.padding(top = 20.dp), big = true, onClick = onAction) }
    }
}

/** Bottom sheet with a title, a close cross, scrolling content and optional pinned [footer]. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable internal fun MqSheet(title: String, sub: String?, onClose: () -> Unit, trailing: (@Composable () -> Unit)? = null, footer: (@Composable () -> Unit)? = null, content: @Composable ColumnScope.() -> Unit) {
    val open = LocalSheets.current
    DisposableEffect(Unit) { open.intValue++; onDispose { open.intValue-- } }
    ModalBottomSheet(onDismissRequest = onClose, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = Mq.bar, contentColor = Mq.fg,
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp), dragHandle = null, scrimColor = Color(0xB3000000)) {
        Column(Modifier.fillMaxWidth().padding(horizontal = Edge).padding(top = 22.dp, bottom = 12.dp)) {
            Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Column(Modifier.weight(1f)) {
                    Text(title, style = mq(19.sp, FontWeight.SemiBold))
                    sub?.let { Text(it, style = mq(13.sp, color = Mq.dim), modifier = Modifier.padding(top = 3.dp)) }
                }
                trailing?.invoke()
                Icon(HubIcons.Close, "Close", tint = Mq.fg, modifier = Modifier.press(depth = 0.85f, onClick = onClose).size(36.dp).padding(6.dp))
            }
            Column(Modifier.weight(1f, fill = false).padding(top = 16.dp).verticalScroll(rememberScrollState()), content = content)
            footer?.let { Box(Modifier.padding(top = 14.dp)) { it() } }
        }
    }
}
/** Label/value row inside a sheet's grouped card. */
@Composable internal fun MqFact(label: String, value: String, color: Color = Mq.fg, rule: Boolean = true) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        Text(label, style = mq(13.5.sp, color = Mq.soft), modifier = Modifier.weight(1f))
        Text(value, style = mq(13.5.sp, FontWeight.Medium, color), textAlign = TextAlign.End, modifier = Modifier.weight(1.3f))
    }
    if (rule) Box(Modifier.fillMaxWidth().padding(horizontal = 14.dp).height(1.dp).background(Color(0xFF3A3A3E)))
}

// ---------------------------------------------------------------- Tile art
internal enum class Art(val hue: Color) { SCHEDULE(Color(0xFFFF7A59)), ATTENDANCE(Color(0xFF45C46B)), CALENDAR(Color(0xFF6C7BFF)), MARKS(Color(0xFFF2B632)), EXAMS(Color(0xFFEE5FA7)), GRADES(Color(0xFF2CC4B4)), PLANNER(Color(0xFF9B6BFF)) }

/** Chunky, glossy little objects on a 100-unit grid; they sit half out of the category tiles. */
@Composable internal fun ArtIcon(art: Art, size: Dp) {
    Canvas(Modifier.size(size)) {
        val u = this.size.width / 100f; val c = art.hue
        val hi = mix(c, Color.White, 0.42f); val lo = mix(c, Color.Black, 0.45f)
        fun p(x: Float, y: Float) = Offset(x * u, y * u)
        fun gloss(a: Color = hi, b: Color = c) = Brush.linearGradient(listOf(a, b), p(20f, 10f), p(80f, 90f))
        fun box(x: Float, y: Float, w: Float, h: Float, r: Float, b: Brush) = drawRoundRect(b, p(x, y), Size(w * u, h * u), CornerRadius(r * u))
        fun line(x1: Float, y1: Float, x2: Float, y2: Float, w: Float, col: Color) = drawLine(col, p(x1, y1), p(x2, y2), w * u, StrokeCap.Round)
        fun poly(vararg v: Float) = Path().apply { moveTo(v[0] * u, v[1] * u); for (i in 2 until v.size step 2) lineTo(v[i] * u, v[i + 1] * u); close() }
        fun spark(x: Float, y: Float, r: Float, col: Color = hi) = drawPath(Path().apply {
            moveTo(x * u, (y - r) * u); quadraticTo(x * u, y * u, (x + r) * u, y * u); quadraticTo(x * u, y * u, x * u, (y + r) * u)
            quadraticTo(x * u, y * u, (x - r) * u, y * u); quadraticTo(x * u, y * u, x * u, (y - r) * u); close() }, col)
        val solidLo = SolidColor(lo); val white = Color.White
        when (art) {
            Art.SCHEDULE -> { // alarm clock
                line(34f, 80f, 28f, 90f, 7f, lo); line(66f, 80f, 72f, 90f, 7f, lo)
                drawCircle(gloss(), 12 * u, p(27f, 24f)); drawCircle(gloss(), 12 * u, p(73f, 24f))
                drawCircle(lo, 34 * u, p(52f, 55f)); drawCircle(gloss(), 34 * u, p(50f, 53f)); drawCircle(white, 24 * u, p(50f, 53f))
                line(50f, 53f, 50f, 37f, 5f, lo); line(50f, 53f, 61f, 59f, 5f, c)
            }
            Art.ATTENDANCE -> { // scalloped check badge
                fun scallop(o: Offset, b: Brush) { (0 until 10).forEach { i -> val a = i * 0.6283f; drawCircle(b, 11 * u, o + Offset(kotlin.math.cos(a), kotlin.math.sin(a)) * (27 * u)) }; drawCircle(b, 30 * u, o) }
                scallop(p(53f, 55f), solidLo); scallop(p(50f, 51f), gloss())
                drawPath(Path().apply { moveTo(36 * u, 52 * u); lineTo(46 * u, 62 * u); lineTo(65 * u, 40 * u) }, white, style = Stroke(8 * u, cap = StrokeCap.Round, join = StrokeJoin.Round))
            }
            Art.CALENDAR -> rotate(-7f) {
                box(20f, 22f, 64f, 64f, 11f, solidLo); box(16f, 18f, 64f, 64f, 11f, SolidColor(white)); box(16f, 18f, 64f, 24f, 11f, gloss()); drawRect(c, p(16f, 32f), Size(64 * u, 11 * u))
                line(33f, 11f, 33f, 24f, 6f, hi); line(63f, 11f, 63f, 24f, 6f, hi)
                for (r in 0..1) for (k in 0..3) box(23f + k * 13.5f, 50f + r * 14f, 9f, 9f, 2.5f, SolidColor(if (r == 1 && k == 2) Color(0xFFFF6B6B) else mix(c, white, 0.6f)))
            }
            Art.MARKS -> rotate(8f) { // marked paper and star
                box(26f, 14f, 52f, 70f, 8f, solidLo); box(21f, 11f, 52f, 70f, 8f, SolidColor(Color(0xFFFFF8E6)))
                line(31f, 27f, 62f, 27f, 5f, mix(c, white, 0.3f)); line(31f, 40f, 62f, 40f, 5f, mix(c, white, 0.5f)); line(31f, 53f, 48f, 53f, 5f, mix(c, white, 0.5f))
                val star = Path().apply { (0 until 10).forEach { i -> val r = if (i % 2 == 0) 22f else 10f; val a = -1.5708f + i * 0.6283f; val x = (66 + r * kotlin.math.cos(a)) * u; val y = (68 + r * kotlin.math.sin(a)) * u; if (i == 0) moveTo(x, y) else lineTo(x, y) }; close() }
                drawPath(star, lo, style = Stroke(9 * u, join = StrokeJoin.Round)); drawPath(star, gloss()); drawPath(star, c, style = Stroke(4 * u, join = StrokeJoin.Round))
            }
            Art.EXAMS -> rotate(40f) { // pencil
                box(40f, 6f, 26f, 14f, 6f, gloss(Color(0xFFFFC9DF), hi)); drawRect(Color(0xFFD9D9E3), p(40f, 17f), Size(26 * u, 9 * u))
                drawRect(hi, p(40f, 26f), Size(9 * u, 44 * u)); drawRect(c, p(49f, 26f), Size(9 * u, 44 * u)); drawRect(lo, p(58f, 26f), Size(8 * u, 44 * u))
                drawPath(poly(40f, 70f, 66f, 70f, 53f, 94f), Color(0xFFFFE3C2)); drawPath(poly(48.7f, 86f, 57.3f, 86f, 53f, 94f), Color(0xFF2B2B2E))
            }
            Art.GRADES -> { // mortarboard
                drawPath(poly(26f, 50f, 74f, 50f, 74f, 70f, 50f, 82f, 26f, 70f), lo)
                drawPath(poly(50f, 22f, 96f, 44f, 50f, 68f, 4f, 44f), lo); drawPath(poly(50f, 17f, 96f, 39f, 50f, 62f, 4f, 39f), gloss())
                line(50f, 39f, 82f, 50f, 3.5f, Color(0xFFFFD65C)); line(82f, 50f, 82f, 70f, 3.5f, Color(0xFFFFD65C)); drawCircle(Color(0xFFFFD65C), 6 * u, p(82f, 73f))
            }
            Art.PLANNER -> { // rising bars
                box(14f, 56f, 20f, 30f, 6f, gloss()); box(40f, 38f, 20f, 48f, 6f, gloss()); box(66f, 18f, 20f, 68f, 6f, gloss(Color(0xFFFFE08A), Color(0xFFF2B632)))
                drawPath(Path().apply { moveTo(16 * u, 40 * u); lineTo(44 * u, 20 * u); lineTo(58 * u, 8 * u) }, white, style = Stroke(5 * u, cap = StrokeCap.Round, join = StrokeJoin.Round))
            }
        }
        spark(91f, 20f, 8f); spark(8f, 66f, 6f)
    }
}

internal object MqGlyphs {
    private fun stroke(name: String, d: String) = ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f).apply {
        addPath(PathParser().parsePathString(d).toNodes(), fill = null, stroke = SolidColor(Color.Black), strokeLineWidth = 2f, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round)
    }.build()
    val Back by lazy { stroke("back", "M20 12H4M11 5l-7 7 7 7") }
    val Left by lazy { stroke("left", "M15 5l-7 7 7 7") }
    val Right by lazy { stroke("right", "M9 5l7 7-7 7") }
    val Down by lazy { stroke("down", "M6 9l6 6 6-6") }
    val Sync by lazy { stroke("sync", "M20 11a8 8 0 0 0-14.6-4.5M4 4v4h4M4 13a8 8 0 0 0 14.6 4.5M20 20v-4h-4") }
    val Grid by lazy { stroke("grid", "M4 4h7v7H4zM13 4h7v7h-7zM4 13h7v7H4zM13 13h7v7h-7z") }
    val Rows by lazy { stroke("rows", "M4 6h16M4 12h16M4 18h16") }
}
