package dev.personalhub.feature.focus

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.personalhub.design.*
import dev.personalhub.focus.api.*
import kotlinx.coroutines.launch
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs

// Sticky-note paper stays light in both themes, with dark ink, like real paper.
private val papers = listOf(0xFFFBE58A, 0xFFBDEBA4, 0xFFF7B9B4, 0xFFB7E1F2, 0xFFF9C99B, 0xFFDCCBF6).map { Color(it) }
private val noteInk = Color(0xFF1D1B16)
private val noteSoft = Color(0xFF7A745C)
private val marker = Color(0xFFE2642B)
private val hand = FontFamily.Cursive
private val typewriter by lazy { FontFamily(android.graphics.Typeface.create("serif-monospace", android.graphics.Typeface.NORMAL)) }
private val noteTime = DateTimeFormatter.ofPattern("h:mma", Locale.ENGLISH)
private val noteDay = DateTimeFormatter.ofPattern("EEE d MMM", Locale.ENGLISH)

/** One pending task on paper: which section it sits in, for the label in the corner. */
internal data class PinnedTask(val kind: SectionKind, val item: AgendaItem)

/**
 * Pending tasks as a pinned stack of sticky notes. Flick the top note sideways (either way) to send it to the back,
 * or step with the arrows. The note's buttons tick the task off or open it for editing.
 */
@Composable internal fun StickyStack(tasks: List<PinnedTask>, today: LocalDate, onDone: (AgendaItem) -> Unit, onEdit: (Task) -> Unit) {
    if (tasks.isEmpty()) return
    val n = tasks.size
    var index by rememberSaveable { mutableIntStateOf(0) }
    val top = index.mod(n)
    val scope = rememberCoroutineScope()
    val dx = remember { Animatable(0f) }
    val dy = remember { Animatable(0f) }
    var width by remember { mutableFloatStateOf(1000f) }
    var busy by remember { mutableStateOf(false) }

    fun next() = scope.launch {
        if (busy) return@launch; busy = true
        dx.animateTo(if (dx.value > 0) width * 1.4f else -width * 1.4f, tween(220))
        index = (top + 1).mod(n); dx.snapTo(0f); busy = false
    }
    fun previous() = scope.launch {
        if (busy) return@launch; busy = true
        index = (top - 1).mod(n); dx.snapTo(-width * 1.4f)
        dx.animateTo(0f, spring(dampingRatio = Spring.DampingRatioLowBouncy, stiffness = Spring.StiffnessMediumLow)); busy = false
    }
    fun done(item: AgendaItem) = scope.launch {
        if (busy) return@launch; busy = true
        dy.animateTo(-width, tween(260))
        onDone(item); dx.snapTo(0f); dy.snapTo(0f); busy = false
    }

    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("$n pinned ", style = MaterialTheme.typography.titleMedium, color = Hub.colors.ink)
        Text("up next", style = MaterialTheme.typography.titleMedium, color = Hub.colors.inkSoft, modifier = Modifier.weight(1f))
        Text("${top + 1}/$n", style = MaterialTheme.typography.labelLarge, color = Hub.colors.inkSoft)
        Spacer(Modifier.width(10.dp))
        HubIconButton(HubIcons.Back, "Previous note", { previous() })
        Spacer(Modifier.width(6.dp))
        HubIconButton(HubIcons.Arrow, "Next note", { next() })
    }
    Box(Modifier.fillMaxWidth().height(316.dp).onSizeChanged { width = it.width.toFloat() }, contentAlignment = Alignment.Center) {
        // Papers underneath peek out at their own tilt; the top one follows the finger.
        val behind = minOf(2, n - 1)
        for (k in behind downTo 1) {
            val tilt = if (k == 1) -5f else 6f
            Paper(papers[(top + k) % papers.size], Modifier.graphicsLayer {
                rotationZ = tilt; translationX = (if (k == 1) -8 else 10).dp.toPx(); translationY = (k * 7).dp.toPx()
            }) { NoteFace(tasks[(top + k) % n], today, enabled = false, onDone = {}, onEdit = {}) }
        }
        val item = tasks[top]
        Paper(papers[top % papers.size], Modifier
            .graphicsLayer { translationX = dx.value; translationY = dy.value; rotationZ = -1.5f + dx.value / 45f; alpha = 1f - (abs(dy.value) / width).coerceIn(0f, 1f) }
            .pointerInput(top, n) {
                detectHorizontalDragGestures(
                    onDragEnd = {
                        if (abs(dx.value) > width * 0.28f) next()
                        else scope.launch { dx.animateTo(0f, spring(dampingRatio = Spring.DampingRatioMediumBouncy)) }
                    },
                    onDragCancel = { scope.launch { dx.animateTo(0f, spring()) } },
                ) { change, drag -> change.consume(); scope.launch { dx.snapTo(dx.value + drag) } }
            }, pinned = true) {
            NoteFace(item, today, enabled = true, onDone = { done(item.item) }, onEdit = { onEdit(item.item.day.task) })
        }
    }
}

/** A square of paper with a soft shadow, a lighter adhesive strip along the top and (optionally) a pin. */
@Composable private fun Paper(color: Color, modifier: Modifier, pinned: Boolean = false, content: @Composable ColumnScope.() -> Unit) {
    Box(modifier.size(268.dp), contentAlignment = Alignment.TopCenter) {
        Column(Modifier.fillMaxSize().graphicsLayer { shadowElevation = 14.dp.toPx(); shape = RoundedCornerShape(3.dp); clip = true }
            .background(color)
            .drawBehind { drawRect(Color.White.copy(alpha = 0.32f), size = size.copy(height = 34.dp.toPx())) },
            content = content)
        if (pinned) Canvas(Modifier.size(22.dp).offset(y = (-8).dp)) {
            val r = size.minDimension / 2
            drawCircle(Color.Black.copy(alpha = 0.25f), r * 0.9f, center = center + Offset(r * 0.25f, r * 0.45f))
            drawCircle(Brush.radialGradient(listOf(Color(0xFF5A5A5A), Color(0xFF111111)), center = center - Offset(r * 0.35f, r * 0.35f), radius = r * 1.4f), r)
            drawCircle(Color.White.copy(alpha = 0.7f), r * 0.22f, center = center - Offset(r * 0.38f, r * 0.38f))
        }
    }
}

@Composable private fun ColumnScope.NoteFace(p: PinnedTask, today: LocalDate, enabled: Boolean, onDone: () -> Unit, onEdit: () -> Unit) {
    val t = p.item.day.task
    val date = p.item.date
    val label = typewriterStyle(11.sp)
    Row(Modifier.fillMaxWidth().height(34.dp).padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
        Text((p.kind.title + if (t.priority == Priority.HIGH) " · high" else "").uppercase(), style = label, color = noteSoft, modifier = Modifier.weight(1f), maxLines = 1)
        Text(relative(date, t.dueTime?.takeIf { date != null }, today), style = label, color = if (p.kind == SectionKind.OVERDUE) marker else noteSoft, maxLines = 1)
    }
    Column(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 18.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        Text(t.title, style = TextStyle(fontFamily = hand, fontWeight = FontWeight.Bold, fontSize = 30.sp, lineHeight = 33.sp, textAlign = TextAlign.Center),
            color = noteInk, maxLines = 3, overflow = TextOverflow.Ellipsis)
        val (lead, mark) = when {
            date == null -> "whenever you" to "can"
            t.dueTime != null -> (if (date == today) "at" else "${date.format(noteDay)} at") to t.dueTime!!.format(noteTime).lowercase()
            date == today -> "by" to "tonight"
            date == today.plusDays(1) -> "by" to "tomorrow"
            else -> "by" to date.format(noteDay)
        }
        Row(verticalAlignment = Alignment.Bottom) {
            Text("$lead ", style = TextStyle(fontFamily = hand, fontSize = 26.sp), color = noteSoft)
            Text(mark, style = TextStyle(fontFamily = hand, fontWeight = FontWeight.Bold, fontSize = 26.sp), color = noteInk, maxLines = 1,
                modifier = Modifier.drawBehind {
                    val y = size.height - 3.dp.toPx()
                    drawLine(marker, Offset(0f, y), Offset(size.width, y - 2.dp.toPx()), strokeWidth = 2.5.dp.toPx())
                })
        }
    }
    // Repeating occurrences can't be ticked before their day; one-offs can be finished early.
    val canComplete = t.recurrence == Recurrence.NONE || date?.isAfter(today) != true
    Row(Modifier.fillMaxWidth().padding(start = 6.dp, end = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        val action = typewriterStyle(13.sp).copy(fontWeight = FontWeight.Bold)
        if (canComplete) Text("Mark done ✓", style = action, color = noteInk, modifier = Modifier
            .clickable(enabled = enabled, role = Role.Button, onClickLabel = "Complete ${t.title}", onClick = onDone).padding(10.dp))
        else Text(if (t.recurrence == Recurrence.DAILY) "repeats daily" else "repeats weekly", style = label, color = noteSoft, modifier = Modifier.padding(10.dp))
        Spacer(Modifier.weight(1f))
        Text("Edit ↗", style = action, color = noteInk, modifier = Modifier
            .clickable(enabled = enabled, role = Role.Button, onClickLabel = "Edit ${t.title}", onClick = onEdit).padding(10.dp))
    }
}

private fun typewriterStyle(size: androidx.compose.ui.unit.TextUnit) = TextStyle(fontFamily = typewriter, fontSize = size, letterSpacing = 0.5.sp)

/** Corner note: "in 24 mins", "2 h late", "tomorrow", "in 5 days", "someday". */
internal fun relative(date: LocalDate?, time: java.time.LocalTime?, today: LocalDate, now: LocalDateTime = LocalDateTime.now()): String {
    if (date == null) return "someday"
    if (time != null && date == today) {
        val mins = Duration.between(now, date.atTime(time)).toMinutes()
        return when {
            mins in 0..0 -> "now"
            mins in 1..59 -> "in $mins min${if (mins == 1L) "" else "s"}"
            mins >= 60 -> "in ${mins / 60} h"
            mins > -60 -> "${-mins} min late"
            else -> "${-mins / 60} h late"
        }
    }
    val days = java.time.temporal.ChronoUnit.DAYS.between(today, date)
    return when {
        days < -1 -> "${-days} days late"
        days == -1L -> "since yesterday"
        days == 0L -> "today"
        days == 1L -> "tomorrow"
        else -> "in $days days"
    }
}
