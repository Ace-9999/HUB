package dev.personalhub.feature.college

import android.view.HapticFeedbackConstants
import android.view.View
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.*
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.personalhub.design.NavItem
import kotlinx.coroutines.delay

/** How many sheets are open; the page steps back behind them. */
internal val LocalSheets = staticCompositionLocalOf { mutableIntStateOf(0) }

/** Light taps that follow the phone's own touch-feedback setting. */
internal fun View.tapTick() { performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK) }
internal fun View.scrollTick() { performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK) }

/** Springy press: the element sinks under the finger, rebounds on release and clicks with a haptic tap. Put it first in the chain. */
internal fun Modifier.press(label: String? = null, role: Role = Role.Button, depth: Float = 0.95f, onClick: () -> Unit): Modifier = composed {
    val source = remember { MutableInteractionSource() }
    val down by source.collectIsPressedAsState()
    val view = LocalView.current
    val s by animateFloatAsState(if (down) depth else 1f, if (down) tween(90) else spring(0.45f, 520f), label = "press")
    graphicsLayer { scaleX = s; scaleY = s }.clickable(source, null, role = role, onClickLabel = label) { view.tapTick(); onClick() }
}

/** Rises and fades in once, [index] steps after its siblings. */
internal fun Modifier.enter(index: Int, pop: Boolean = false): Modifier = composed {
    val a = remember { Animatable(0f) }
    LaunchedEffect(Unit) { delay(minOf(index, 10) * 38L); a.animateTo(1f, spring(if (pop) 0.55f else 0.82f, if (pop) 300f else 260f)) }
    graphicsLayer {
        alpha = a.value.coerceIn(0f, 1f)
        if (pop) { val k = 0.5f + 0.5f * a.value; scaleX = k; scaleY = k } else translationY = (1f - a.value) * 26.dp.toPx()
    }
}

/** Runs 0 -> 1 once, for count-ups and bars that fill on arrival. */
@Composable internal fun rise(key: Any? = Unit, ms: Int = 850): Float {
    val a = remember(key) { Animatable(0f) }
    LaunchedEffect(key) { a.animateTo(1f, tween(ms, 120, FastOutSlowInEasing)) }
    return a.value
}

/** Banner title that builds itself word by word, holds, then replays. */
@Composable internal fun wordBeat(count: Int, key: Any): List<Float> {
    val anims = remember(key) { List(count) { Animatable(0f) } }
    LaunchedEffect(key) {
        while (true) {
            anims.forEachIndexed { i, a -> a.animateTo(1f, spring(0.5f, if (i == 0) 260f else 620f), initialVelocity = 2f) }
            delay(6500)
            anims.reversed().forEach { it.animateTo(0f, tween(110)) }
            delay(120)
        }
    }
    return anims.map { it.value }
}

/** Charcoal capsule tab bar for College. Shrinks to icons while reading down the page and opens again on the way up. */
@Composable fun MarqueeNavBar(items: List<NavItem>, selected: String?, compact: Boolean, onSelect: (String) -> Unit, modifier: Modifier = Modifier) {
    val view = LocalView.current
    val t by animateFloatAsState(if (compact) 1f else 0f, spring(0.78f, 420f), label = "navSize")
    Box(modifier.fillMaxWidth().background(Brush.verticalGradient(listOf(Color.Transparent, Mq.bg.copy(alpha = 0.9f), Mq.bg))).navigationBarsPadding().padding(top = 22.dp, bottom = 8.dp), contentAlignment = Alignment.BottomCenter) {
        Row(Modifier.fillMaxWidth((0.91f - 0.29f * t).coerceIn(0.5f, 1f)).clip(CircleShape).background(Brush.verticalGradient(listOf(Color(0xFF303033), Color(0xFF1F1F22)))).border(1.dp, Mq.rim, CircleShape).padding(4.dp)) {
            items.forEach { item ->
                val on = item.id == selected
                val pill by animateColorAsState(if (on) Color(0xFF48484C) else Color.Transparent, tween(200), label = "pill")
                val tint by animateColorAsState(if (on) Mq.fg else Mq.navOff, tween(200), label = "tint")
                Column(Modifier.weight(1f).press(item.label, Role.Tab, 0.9f) { onSelect(item.id) }.clip(CircleShape).background(pill).padding(vertical = 9.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(item.icon, item.label, tint = tint, modifier = Modifier.size(25.dp))
                    AnimatedVisibility(!compact, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut(tween(90))) {
                        Text(item.label, style = mq(12.sp, if (on) FontWeight.Bold else FontWeight.Medium, tint), maxLines = 1)
                    }
                }
            }
        }
    }
    LaunchedEffect(compact) { if (compact) view.scrollTick() }
}
