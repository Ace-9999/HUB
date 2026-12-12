package dev.personalhub.feature.college

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/*
 * "Dusk" visual language for the College tab: deep navy page, a sunset-and-hills sky behind the header,
 * frosted glass panels, thin rules instead of outlined cards and a pale cyan accent. Always dark.
 */
object Dusk {
    val bg = Color(0xFF101E30)
    val fg = Color(0xFFF4F8FF)
    val muted = Color(0xFFAFC1D4)
    val fine = Color(0xFFB4C7DC)
    val accent = Color(0xFF9BECF0)
    val accentFill = Color(0xFF9BE6ED)
    val onAccent = Color(0xFF0A2232)
    val rule = Color(0x20FFFFFF)
    val warn = Color(0xFFFFB6A1)
    val good = Color(0xFF95E8D9)
    val amber = Color(0xFFF7D7AB)
    val lilac = Color(0xFFD2BAFB)
    val sheet = Color(0xFF17283A)
    val courseColors = listOf(Color(0xFFA7E9EF), Color(0xFFD2BAFB), Color(0xFFFFC0AA), Color(0xFF9BE6C5), Color(0xFFF4D399))
    /** Bottom bar colours while College is showing. */
    val navBar = Color(0xFF263A50)
    val navOn = Color(0xFF9BECF0)
    val navOff = Color(0xFFC9D6E6)
    val skyTop = Color(0xFF283560)
}

private val Sans = FontFamily.SansSerif
internal fun duskText(size: TextUnit, weight: FontWeight = FontWeight.Normal, color: Color = Dusk.fg, spacing: TextUnit = 0.sp, lineHeight: TextUnit = TextUnit.Unspecified) =
    TextStyle(fontFamily = Sans, fontSize = size, fontWeight = weight, color = color, letterSpacing = spacing, lineHeight = lineHeight)

// ---------------------------------------------------------------- Sky
private val hills = listOf(
    Color(0xFFA37588) to "M0 250L80 223L118 237L194 207L220 213L241 207L290 231L370 192V350H0Z",
    Color(0xFF655781) to "M0 210L42 230L66 226L145 252L202 241L248 250L370 206V350H0Z",
    Color(0xFF384365) to "M0 236L70 251L144 277L200 267L251 271L370 236V350H0Z",
    Color(0xFF1F334E) to "M0 253L91 293L169 301L288 277L370 257V350H0Z",
    Color(0xFF101E30) to "M0 286Q110 323 204 312Q298 301 370 267V355H0Z",
).map { (c, d) -> c to PathParser().parsePathString(d).toPath() }

/** Draws the 370x355 sunset scene stretched to [width] x [height] (the sun stays round). */
internal fun DrawScope.drawSky(width: Float, height: Float) {
    val sx = width / 370f; val sy = height / 355f
    drawRect(Brush.verticalGradient(0f to Color(0xFF283560), 175f / 355 to Color(0xFF9B809E), 250f / 355 to Color(0xFFFFC09F), 350f / 355 to Dusk.bg, endY = height), size = Size(width, height))
    drawCircle(Color(0xFFFFF6CE), 29f * sx, Offset(293f * sx, 199f * sy))
    withTransform({ scale(sx, sy, Offset.Zero) }) { hills.forEach { (c, p) -> drawPath(p, c) } }
    drawRect(Brush.linearGradient(listOf(Color(0x5517223F), Color.Transparent), Offset.Zero, Offset(width * 0.88f, height * 0.15f)), size = Size(width, height))
}

// ---------------------------------------------------------------- Surfaces
/** Frosted panel: faint white gradient, bright top rim and a hairline edge. */
internal fun Modifier.duskGlass(radius: Dp = 18.dp, base: Color = Color.Transparent): Modifier {
    val shape = RoundedCornerShape(radius)
    return clip(shape).background(base).background(Brush.linearGradient(listOf(Color(0x24FFFFFF), Color(0x08FFFFFF))))
        .drawBehind { drawLine(Color(0x55FFFFFF), Offset(radius.toPx() * 0.6f, 0.6.dp.toPx()), Offset(size.width - radius.toPx() * 0.6f, 0.6.dp.toPx()), 1.dp.toPx()) }
        .border(1.dp, Color(0x17FFFFFF), shape)
}

/** Dashboard widget fill: tinted radial glow from the top-left over a translucent navy base. */
internal fun Modifier.duskWidget(tint: Color, base: Color = Color(0xCA18283D)): Modifier {
    val shape = RoundedCornerShape(22.dp)
    return clip(shape).background(base).drawBehind {
        drawRect(Brush.radialGradient(listOf(tint, Color.Transparent), Offset.Zero, size.maxDimension * 0.92f))
        drawRect(Brush.linearGradient(listOf(Color(0x0BFFFFFF), Color.Transparent), Offset.Zero, Offset(size.width, size.height)))
        drawLine(Color(0x35FFFFFF), Offset(22.dp.toPx() * 0.6f, 0.6.dp.toPx()), Offset(size.width - 22.dp.toPx() * 0.6f, 0.6.dp.toPx()), 1.dp.toPx())
    }.border(1.dp, Color(0x0FFFFFFF), shape)
}

private val shadowed = Shadow(Color(0x88111C37), Offset(0f, 2f), 14f)

enum class SkyMode(val scale: Float) { HOME(1f), COMPACT(0.72f), SHORT(0.56f) }

/** Header block over the sky: small label, large title and an optional glass chip at the bottom. */
@Composable internal fun DuskHero(label: String, title: String, chip: String? = null, mode: SkyMode = SkyMode.COMPACT, onChip: (() -> Unit)? = null) {
    val h = when (mode) { SkyMode.HOME -> 200.dp; SkyMode.COMPACT -> 155.dp; SkyMode.SHORT -> 101.dp }
    val size = when (mode) { SkyMode.HOME -> 32.sp; SkyMode.COMPACT -> 30.sp; SkyMode.SHORT -> 24.sp }
    Box(Modifier.fillMaxWidth().height(h)) {
        Column(Modifier.padding(top = if (mode == SkyMode.HOME) 13.dp else 9.dp, end = 70.dp)) {
            Text(label, style = duskText(14.sp, FontWeight.Medium).copy(shadow = shadowed), maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(title, style = duskText(size, FontWeight.SemiBold, spacing = (-1.2).sp, lineHeight = size * 1.08).copy(shadow = shadowed),
                modifier = Modifier.padding(top = if (mode == SkyMode.HOME) 10.dp else 5.dp), maxLines = 3, overflow = TextOverflow.Ellipsis)
        }
        if (chip != null && mode != SkyMode.SHORT) {
            val shape = RoundedCornerShape(25.dp)
            Text(chip, style = duskText(if (mode == SkyMode.HOME) 14.sp else 13.sp, FontWeight.SemiBold), maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.align(Alignment.BottomStart).padding(bottom = 9.dp).clip(shape)
                    .background(Brush.linearGradient(listOf(Color(0x80233348), Color(0x55102138))))
                    .border(1.dp, Color(0x30FFFFFF), shape)
                    .then(if (onChip != null) Modifier.clickable(role = Role.Button, onClick = onChip) else Modifier)
                    .padding(horizontal = if (mode == SkyMode.HOME) 16.dp else 13.dp, vertical = if (mode == SkyMode.HOME) 10.dp else 8.dp))
        }
    }
}

@Composable internal fun DuskSection(title: String, modifier: Modifier = Modifier, trailing: (@Composable () -> Unit)? = null) {
    Row(modifier.fillMaxWidth().padding(top = 21.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, style = duskText(19.sp, FontWeight.SemiBold, spacing = (-0.6).sp), modifier = Modifier.weight(1f), maxLines = 2, overflow = TextOverflow.Ellipsis)
        trailing?.invoke()
    }
}

@Composable internal fun DuskMuted(text: String, modifier: Modifier = Modifier, color: Color = Dusk.muted) =
    Text(text, style = duskText(13.sp, color = color), modifier = modifier, maxLines = 1)

/** One list row with a hairline rule under it. */
@Composable internal fun DuskLine(title: String, sub: String? = null, modifier: Modifier = Modifier, onClick: (() -> Unit)? = null,
    below: (@Composable () -> Unit)? = null, trailing: (@Composable () -> Unit)? = null) {
    Row(modifier.fillMaxWidth().then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
        .drawBehind { drawLine(Dusk.rule, Offset(0f, size.height), Offset(size.width, size.height), 1.dp.toPx()) }
        .padding(vertical = 11.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Column(Modifier.weight(1f)) {
            Text(title, style = duskText(15.sp, FontWeight.SemiBold, spacing = (-0.25).sp, lineHeight = 19.sp))
            sub?.let { Text(it, style = duskText(13.sp, color = Dusk.muted, lineHeight = 18.sp), modifier = Modifier.padding(top = 4.dp)) }
            below?.invoke()
        }
        trailing?.invoke()
    }
}

@Composable internal fun DuskValue(text: String, color: Color = Dusk.accent, size: TextUnit = 14.sp, bold: Boolean = false) =
    Text(text, style = duskText(size, if (bold) FontWeight.Bold else FontWeight.Medium, color), maxLines = 1, softWrap = false)

/** Segmented control; long option lists scroll sideways instead of squashing. */
@Composable internal fun DuskTabs(options: List<String>, selected: Int, onSelect: (Int) -> Unit, modifier: Modifier = Modifier) {
    val scroll = options.size > 6 || options.sumOf { it.length } > 40
    Row(modifier.fillMaxWidth().padding(vertical = 10.dp).clip(RoundedCornerShape(24.dp)).background(Color(0x90081627)).padding(4.dp)
        .then(if (scroll) Modifier.horizontalScroll(rememberScrollState()) else Modifier), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        options.forEachIndexed { i, label ->
            val on = i == selected
            val fill by animateColorAsState(if (on) Dusk.accentFill else Color.Transparent, tween(200), label = "tab")
            Box(Modifier.then(if (scroll) Modifier else Modifier.weight(1f)).clip(RoundedCornerShape(20.dp)).background(fill)
                .clickable(role = Role.Tab, onClickLabel = label) { onSelect(i) }.padding(vertical = 10.dp, horizontal = if (scroll) 14.dp else 2.dp),
                contentAlignment = Alignment.Center) {
                Text(label, style = duskText(13.sp, if (on) FontWeight.Bold else FontWeight.Normal, if (on) Dusk.onAccent else Color(0xFFC7D7EA)), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

/** Timeline row: time column, colour-ruled title and a trailing tag. */
@Composable internal fun DuskLesson(time: String, timeSub: String?, title: String, sub: String?, tag: String?, color: Color, modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null, bigTime: Boolean = false) {
    Row(modifier.fillMaxWidth().then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
        .drawBehind { drawLine(Dusk.rule, Offset(0f, size.height), Offset(size.width, size.height), 1.dp.toPx()) }
        .padding(vertical = 14.dp).height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(Modifier.width(65.dp)) {
            Text(time, style = duskText(if (bigTime) 20.sp else 15.sp, if (bigTime) FontWeight.Bold else FontWeight.Normal))
            timeSub?.let { Text(it, style = duskText(13.sp, color = Dusk.muted), modifier = Modifier.padding(top = 4.dp)) }
        }
        Row(Modifier.weight(1f).fillMaxHeight()) {
            Box(Modifier.width(3.dp).fillMaxHeight().background(color))
            Column(Modifier.padding(start = 13.dp)) {
                Text(title, style = duskText(15.sp, FontWeight.Bold, lineHeight = 19.sp))
                sub?.let { Text(it, style = duskText(13.sp, color = Dusk.muted, lineHeight = 18.sp), modifier = Modifier.padding(top = 4.dp)) }
            }
        }
        tag?.let { Text(it, style = duskText(13.sp, FontWeight.Bold, color), maxLines = 1, softWrap = false) }
    }
}

/** Thin progress track with a white target marker. */
@Composable internal fun DuskMini(fraction: Float, target: Float, color: Color) {
    Canvas(Modifier.fillMaxWidth().padding(top = 10.dp).height(11.dp)) {
        val y = size.height / 2; val h = 5.dp.toPx(); val r = CornerRadius(h, h)
        drawRoundRect(Color(0xFF304056), Offset(0f, y - h / 2), Size(size.width, h), r)
        drawRoundRect(color, Offset(0f, y - h / 2), Size(size.width * fraction.coerceIn(0f, 1f), h), r)
        val x = size.width * target.coerceIn(0f, 1f)
        drawLine(Color.White, Offset(x, 0f), Offset(x, size.height), 2.dp.toPx())
    }
}

@Composable internal fun DuskFine(text: String, modifier: Modifier = Modifier, center: Boolean = false) =
    Text(text, style = duskText(13.sp, color = Dusk.fine, lineHeight = 20.sp), textAlign = if (center) TextAlign.Center else TextAlign.Start,
        modifier = modifier.fillMaxWidth().padding(vertical = 13.dp))

/** Full-width pill call to action. */
@Composable internal fun DuskCall(text: String, modifier: Modifier = Modifier, ghost: Boolean = false, danger: Boolean = false, onClick: () -> Unit) {
    val shape = RoundedCornerShape(26.dp)
    val fill = when { danger -> Dusk.warn; ghost -> Color(0x14FFFFFF); else -> Color(0xFF9CE6EC) }
    Box(modifier.fillMaxWidth().clip(shape).background(fill).then(if (ghost) Modifier.border(1.dp, Color(0x30FFFFFF), shape) else Modifier)
        .clickable(role = Role.Button, onClick = onClick).padding(14.dp), contentAlignment = Alignment.Center) {
        Text(text, style = duskText(14.sp, FontWeight.Bold, if (ghost) Dusk.fg else Color(0xFF112539)), maxLines = 1)
    }
}

@Composable internal fun DuskPair(a: String, aSub: String, b: String, bSub: String) {
    Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        listOf(a to aSub, b to bSub).forEach { (v, s) ->
            Column(Modifier.weight(1f).duskGlass().padding(15.dp)) {
                Text(v, style = duskText(25.sp, FontWeight.Bold, spacing = (-1).sp))
                Text(s, style = duskText(12.sp, color = Dusk.muted), modifier = Modifier.padding(top = 4.dp))
            }
        }
    }
}

/** Empty-state illustration: a soft calendar with sparkles, title and body. */
@Composable internal fun DuskBlank(title: String, body: String) {
    Column(Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 44.dp, bottom = 30.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Canvas(Modifier.size(78.dp, 68.dp)) {
            val u = size.width / 78f; val st = Stroke(2 * u, cap = StrokeCap.Round)
            drawRoundRect(Color(0xFF264059), Offset(13 * u, 10 * u), Size(52 * u, 49 * u), CornerRadius(12 * u))
            drawRoundRect(Color(0xFFA1E2ED), Offset(13 * u, 10 * u), Size(52 * u, 49 * u), CornerRadius(12 * u), style = st)
            listOf(Offset(14f, 25f) to Offset(64f, 25f), Offset(26f, 5f) to Offset(26f, 15f), Offset(52f, 5f) to Offset(52f, 15f), Offset(29f, 40f) to Offset(49f, 40f))
                .forEach { (a, b) -> drawLine(Color(0xFFA1E2ED), a * u, b * u, 2 * u, StrokeCap.Round) }
            listOf(Offset(69f, 3f) to Offset(69f, 13f), Offset(64f, 8f) to Offset(74f, 8f), Offset(4f, 47f) to Offset(4f, 53f), Offset(1f, 50f) to Offset(7f, 50f))
                .forEach { (a, b) -> drawLine(Color(0xFFFFCEAD), a * u, b * u, 2 * u, StrokeCap.Round) }
        }
        Text(title, style = duskText(20.sp, FontWeight.SemiBold, spacing = (-0.6).sp), modifier = Modifier.padding(top = 20.dp), textAlign = TextAlign.Center)
        Text(body, style = duskText(14.sp, color = Dusk.fine, lineHeight = 22.sp), textAlign = TextAlign.Center, modifier = Modifier.padding(top = 11.dp))
    }
}

/** Round translucent icon button for the Dusk top bar; [badge] shows an unread count. */
@Composable fun DuskIconButton(icon: ImageVector, description: String, badge: Int = 0, onClick: () -> Unit) {
    Box {
        Box(Modifier.size(40.dp).clip(CircleShape).background(Color(0x1FFFFFFF)).border(1.dp, Color(0x2EFFFFFF), CircleShape)
            .clickable(role = Role.Button, onClickLabel = description, onClick = onClick), contentAlignment = Alignment.Center) {
            Icon(icon, description, tint = Dusk.fg, modifier = Modifier.size(20.dp))
        }
        if (badge > 0) Box(Modifier.align(Alignment.TopEnd).offset(x = 3.dp, y = (-3).dp).size(18.dp).clip(CircleShape).background(Dusk.warn), contentAlignment = Alignment.Center) {
            Text(if (badge > 9) "9+" else "$badge", style = duskText(10.sp, FontWeight.Bold, Color(0xFF2A1410)))
        }
    }
}

/** Dialog body in the Dusk style. */
@Composable internal fun DuskSheet(content: @Composable ColumnScope.() -> Unit) {
    val shape = RoundedCornerShape(24.dp)
    Column(Modifier.fillMaxWidth().clip(shape).background(Dusk.sheet).border(1.dp, Color(0x24FFFFFF), shape).padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp), content = content)
}

/** Stroke glyphs from the Dusk mockup (24-unit grid). */
internal object DuskGlyphs {
    private fun stroke(name: String, d: String) = ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f).apply {
        addPath(PathParser().parsePathString(d).toNodes(), fill = null, stroke = SolidColor(Color.Black), strokeLineWidth = 1.85f,
            strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round)
    }.build()
    val Schedule by lazy { stroke("schedule", "M4 5h16v16H4zM4 10h16M8 3v4m8-4v4M8 14h3m-3 3h7") }
    val Attendance by lazy { stroke("attendance", "M3 12a9 9 0 1 0 18 0 9 9 0 1 0-18 0M8 12l3 3 5-6") }
    val Calendar by lazy { stroke("calendar", "M4 5h16v16H4zM4 10h16M8 3v4m8-4v4M9 14h1m4 0h1m-6 3h1m4 0h1") }
    val Marks by lazy { stroke("marks", "M5 3h11l3 3v15H5zM9 9h6m-6 4h6m-6 4h3") }
    val Exams by lazy { stroke("exams", "M12 5a8 8 0 1 0 .1 0M12 9v5l3 1M3 6l3-3m12 0 3 3") }
    val Cgpa by lazy { stroke("cgpa", "M4 20V12m6 8V4m6 16V9m5 11H2") }
    val History by lazy { stroke("history", "M4 10a8 8 0 1 1 1 7M3 5v6h6m3-3v5l3 2") }
    val Back by lazy { stroke("back", "M15 5l-7 7 7 7") }
    val Home by lazy { stroke("home", "M3 10L12 3L21 10V21H15V14H9V21H3Z") }
    val Chevron by lazy { stroke("chevron", "M9 6l6 6-6 6") }
    val Sync by lazy { stroke("sync", "M20 11a8 8 0 0 0-14.6-4.5M4 4v4h4M4 13a8 8 0 0 0 14.6 4.5M20 20v-4h-4") }
}
