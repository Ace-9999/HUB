package dev.personalhub.feature.focus

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.animation.core.animateFloat
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.animation.togetherWith
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.personalhub.design.*
import dev.personalhub.focus.api.*
import java.time.*
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle as DayStyle
import java.util.Locale

private val dayFmt = DateTimeFormatter.ofPattern("EEE d MMM")
private val timeFmt = DateTimeFormatter.ofPattern("h:mm a")

@Composable fun moodColor(mood: Mood): Color = when (mood) {
    Mood.CALM_CONTENT -> Hub.colors.mint; Mood.GOOD_ENERGISED -> Hub.colors.lime; Mood.FLAT_NUMB -> Color(0xFFE2E0D0)
    Mood.FOGGY_UNREAL -> Hub.colors.lavender; Mood.ANXIOUS_RESTLESS -> Hub.colors.apricot; Mood.LOW_SAD -> Hub.colors.cyan
    Mood.IRRITABLE -> Hub.colors.peach; Mood.LONELY_LEFT_OUT -> Color(0xFFF3C7E6); Mood.BORED -> Color(0xFFF3EAA0)
}

/** Focus destination body (FOC-05/06/08/09). The host supplies scrolling and the title row. */
/** Google Tasks controls supplied by the app (the feature never touches the network adapter directly). */
class GoogleTasksControls(val state: kotlinx.coroutines.flow.StateFlow<GoogleSyncState>, val connected: kotlinx.coroutines.flow.Flow<Boolean>,
    val connect: () -> Unit, val syncNow: () -> Unit, val disconnect: () -> Unit,
    /** True once the owner closed the connect card without connecting; it then stays a small icon. */
    val dismissed: kotlinx.coroutines.flow.Flow<Boolean> = kotlinx.coroutines.flow.flowOf(false), val setDismissed: (Boolean) -> Unit = {})

@Composable fun FocusContent(vm: FocusViewModel, usage: UsageViewModel, tab: Int, onTab: (Int) -> Unit, openAccessibilitySettings: () -> Unit, google: GoogleTasksControls? = null,
    /** Optional read-only workout summaries for trends, supplied by the app from Training's public state. */
    workouts: kotlinx.coroutines.flow.Flow<List<dev.personalhub.core.WorkoutDay>>? = null) {
    val ui by vm.state.collectAsStateWithLifecycle()
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        PillTabs(listOf("Tasks", "Habits", "Mood", "Trends", "Usage"), tab, onTab)
        vm.message.collectAsStateWithLifecycle().value?.let { MessageBar(it, vm::dismissMessage) }
        androidx.compose.animation.AnimatedContent(tab, transitionSpec = {
            val dir = if (targetState > initialState) 1 else -1
            (androidx.compose.animation.fadeIn(androidx.compose.animation.core.tween(220, 60)) + androidx.compose.animation.slideInHorizontally(androidx.compose.animation.core.tween(280)) { it / 6 * dir }) togetherWith
                (androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(120)) + androidx.compose.animation.slideOutHorizontally(androidx.compose.animation.core.tween(280)) { -it / 6 * dir })
        }, label = "focusTab") { t ->
            Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                when (t) {
                    0 -> TasksPane(vm, ui, google)
                    1 -> HabitsPane(vm, ui)
                    2 -> MoodPane(vm, ui)
                    3 -> TrendsPane(ui, workouts)
                    else -> UsagePane(usage, openAccessibilitySettings)
                }
            }
        }
    }
}

@Composable fun MessageBar(text: String, onDismiss: () -> Unit) {
    HubPanel(color = Hub.colors.peach, padding = 12.dp) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(text, style = MaterialTheme.typography.bodyMedium, color = Hub.colors.onAccent, modifier = Modifier.weight(1f))
            HubButton("OK", onDismiss, tone = ButtonTone.Plain, compact = true)
        }
    }
}

/** Sticky undo affordance for the host scaffold. */
@Composable fun FocusUndoBar(vm: FocusViewModel, modifier: Modifier = Modifier) {
    val notice by vm.undo.collectAsStateWithLifecycle()
    val current = notice ?: return
    LaunchedEffect(current.id) { kotlinx.coroutines.delay(6_000); if (vm.undo.value?.id == current.id) vm.dismissUndo() }
    HubPanel(modifier, color = Hub.colors.ink, padding = 10.dp) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(current.message, style = MaterialTheme.typography.bodyMedium, color = Hub.colors.canvas, modifier = Modifier.weight(1f).padding(start = 6.dp), maxLines = 2, overflow = TextOverflow.Ellipsis)
            HubButton("Undo", vm::performUndo, icon = HubIcons.Undo, compact = true)
        }
    }
}

// ---------------------------------------------------------------- Google Tasks
/**
 * Compact Google Tasks control for the Tasks header: a sync arrow. Connected: tap syncs, long-press shows details.
 * Not connected (card dismissed): tap brings the connect card back. Spins while syncing; a dot shows trouble.
 */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable private fun GoogleSyncIcon(g: GoogleTasksControls, onExpand: () -> Unit) {
    val state by g.state.collectAsStateWithLifecycle()
    val connected by g.connected.collectAsStateWithLifecycle(false)
    val syncing = connected && state is GoogleSyncState.Syncing
    val trouble = connected && (state is GoogleSyncState.Failed || state is GoogleSyncState.NeedsConsent)
    val spin = androidx.compose.animation.core.rememberInfiniteTransition(label = "sync")
    val angle by spin.animateFloat(0f, if (syncing) -360f else 0f, androidx.compose.animation.core.infiniteRepeatable(androidx.compose.animation.core.tween(900, easing = androidx.compose.animation.core.LinearEasing)), label = "angle")
    val shape = RoundedCornerShape(12.dp)
    Box {
        Box(Modifier.size(46.dp).clip(shape).background(if (connected) Hub.colors.mint else Hub.colors.surface).border(1.5.dp, Hub.colors.outline, shape)
            .combinedClickable(role = androidx.compose.ui.semantics.Role.Button,
                onClickLabel = if (connected) "Sync with Google Tasks" else "Show Google Tasks setup",
                onLongClickLabel = "Google Tasks details",
                onLongClick = onExpand,
                onClick = { if (!connected) onExpand() else if (state is GoogleSyncState.NeedsConsent) g.connect() else g.syncNow() }),
            contentAlignment = Alignment.Center) {
            androidx.compose.material3.Icon(HubIcons.Sync, null, tint = if (connected) Hub.colors.onAccent else Hub.colors.inkSoft,
                modifier = Modifier.size(22.dp).graphicsLayer { rotationZ = if (syncing) angle else 0f })
        }
        if (trouble) Box(Modifier.align(Alignment.TopEnd).offset(x = 3.dp, y = (-3).dp).size(12.dp).clip(androidx.compose.foundation.shape.CircleShape)
            .background(Hub.colors.danger).border(1.dp, Hub.colors.outline, androidx.compose.foundation.shape.CircleShape))
    }
}

/** Settings entry point: the same card, without the close button, so the owner can connect or disconnect any time. */
@Composable fun GoogleTasksSettingsCard(g: GoogleTasksControls) = GoogleTasksCard(g, null)

@Composable private fun GoogleTasksCard(g: GoogleTasksControls, onClose: (() -> Unit)?) {
    val state by g.state.collectAsStateWithLifecycle()
    val connected by g.connected.collectAsStateWithLifecycle(false)
    val (pill, color) = when {
        !connected -> "Off" to Hub.colors.raised
        state is GoogleSyncState.Syncing -> "Syncing" to Hub.colors.cyan
        state is GoogleSyncState.Failed || state is GoogleSyncState.NeedsConsent -> "Attention" to Hub.colors.peach
        else -> "On" to Hub.colors.mint
    }
    HubCard("Google Tasks", trailing = { Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Pill(pill, color); onClose?.let { HubIconButton(HubIcons.Close, if (connected) "Minimise Google Tasks" else "Not now", it) } } }) {
        if (!connected) {
            Text("Two-way sync with your Google Tasks: lists come in, one-off tasks go out, completions and deletes match. Repeating tasks stay on this phone.",
                style = MaterialTheme.typography.bodyMedium, color = Hub.colors.inkSoft)
            HubButton("Connect Google Tasks", g.connect, Modifier.fillMaxWidth(), icon = HubIcons.Sync)
        } else {
            val s = state
            Text(when (s) {
                is GoogleSyncState.Synced -> "Synced " + java.time.Duration.between(s.at, java.time.Instant.now()).toMinutes().let { if (it < 1) "just now" else "$it min ago" } + " · ${s.pulled} in · ${s.pushed} out"
                is GoogleSyncState.Failed -> s.reason
                GoogleSyncState.NeedsConsent -> "Google needs you to approve access again."
                GoogleSyncState.Syncing -> "Syncing…"
                GoogleSyncState.Off -> "Waiting for the first sync."
            }, style = MaterialTheme.typography.bodyMedium, color = Hub.colors.ink)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val consent = s is GoogleSyncState.NeedsConsent
                HubButton(if (consent) "Approve" else "Sync now", if (consent) g.connect else g.syncNow, compact = true, icon = HubIcons.Sync)
                HubButton("Disconnect", g.disconnect, tone = ButtonTone.Plain, compact = true)
            }
        }
        var help by remember { mutableStateOf(false) }
        HubButton("How to set up Google Cloud", { help = true }, Modifier.fillMaxWidth(), tone = ButtonTone.Plain, compact = true)
        if (help) GoogleSetupDialog { help = false }
    }
}

/** This install's signing-certificate SHA-1, as Google Cloud expects it (AA:BB:...). */
private fun signingSha1(context: android.content.Context): String = runCatching {
    val info = context.packageManager.getPackageInfo(context.packageName, android.content.pm.PackageManager.GET_SIGNING_CERTIFICATES)
    val cert = info.signingInfo!!.apkContentsSigners.first().toByteArray()
    java.security.MessageDigest.getInstance("SHA-1").digest(cert).joinToString(":") { "%02X".format(it) }
}.getOrDefault("unavailable")

/** One-time Google Cloud setup for Tasks sync. No secrets: an Android OAuth client is identified by package + SHA-1 only. */
@Composable private fun GoogleSetupDialog(onDismiss: () -> Unit) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val clipboard = androidx.compose.ui.platform.LocalClipboardManager.current
    val pkg = context.packageName
    val sha = remember { signingSha1(context) }
    androidx.compose.ui.window.Dialog(onDismissRequest = onDismiss) {
        HubPanel(padding = 20.dp) {
            Column(Modifier.heightIn(max = 560.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Connect via Google Cloud", style = MaterialTheme.typography.headlineSmall, color = Hub.colors.ink)
                Text("Google only lets an app read your Tasks once you register it in your own (free) Google Cloud project. Do this once, on any browser:",
                    style = MaterialTheme.typography.bodySmall, color = Hub.colors.inkSoft)
                listOf(
                    "Open console.cloud.google.com and create a new project (any name, e.g. HUB).",
                    "APIs & Services → Library → search \"Google Tasks API\" → Enable.",
                    "APIs & Services → OAuth consent screen (Google Auth Platform) → Get started. User type: External; add your app name and your email.",
                    "Audience → Test users → add the Google account whose tasks you want to sync. (Leave the app in Testing.)",
                    "Data access → Add scope → .../auth/tasks → Save.",
                    "Clients (Credentials) → Create client → OAuth client ID → type Android. Paste the package name and SHA-1 below → Create. No secret or JSON download is needed.",
                    "Come back here and tap Connect Google Tasks, choose that account and allow access. It can take a few minutes after creating the client before Google accepts it.",
                ).forEachIndexed { i, step ->
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Pill("${i + 1}", Hub.colors.lime)
                        Text(step, style = MaterialTheme.typography.bodyMedium, color = Hub.colors.ink, modifier = Modifier.weight(1f))
                    }
                }
                listOf("Package name" to pkg, "SHA-1" to sha).forEach { (label, value) ->
                    HubSurface(Modifier.fillMaxWidth(), color = Hub.colors.raised, radius = 12.dp, shadow = 2.dp) {
                        Row(Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(label, style = MaterialTheme.typography.labelSmall, color = Hub.colors.inkSoft)
                                Text(value, style = MaterialTheme.typography.bodySmall, color = Hub.colors.ink)
                            }
                            HubButton("Copy", { clipboard.setText(androidx.compose.ui.text.AnnotatedString(value)) }, tone = ButtonTone.Plain, compact = true)
                        }
                    }
                }
                Text("The SHA-1 belongs to this exact build. If you install a build signed with a different key, add another Android client with its SHA-1.",
                    style = MaterialTheme.typography.bodySmall, color = Hub.colors.inkSoft)
                HubButton("Got it", onDismiss, Modifier.fillMaxWidth(), compact = true)
            }
        }
    }
}

// ---------------------------------------------------------------- Tasks
@Composable private fun TasksPane(vm: FocusViewModel, ui: FocusUi, google: GoogleTasksControls? = null) {
    var editing by remember { mutableStateOf<Task?>(null) }
    var adding by rememberSaveable { mutableStateOf(false) }
    var showDone by rememberSaveable { mutableStateOf(false) }
    val sections = agenda(ui.snapshot, ui.today)
    val pending = sections.filter { it.kind != SectionKind.COMPLETED }.sumOf { it.items.size }
    // Google Tasks: the full card only while it's an open question (not connected and not dismissed) or when expanded on request.
    var expanded by rememberSaveable { mutableStateOf(false) }
    val connected = google?.connected?.collectAsStateWithLifecycle(false)?.value ?: false
    val dismissed = google?.dismissed?.collectAsStateWithLifecycle(true)?.value ?: true
    val showCard = google != null && (expanded || (!connected && !dismissed))
    if (showCard) GoogleTasksCard(google!!) { expanded = false; if (!connected) google.setDismissed(true) }
    SectionHeader("Tasks · $pending", action = { Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        if (google != null && !showCard) GoogleSyncIcon(google) { expanded = true; google.setDismissed(false) }
        HubButton("Add", { adding = true; editing = null }, icon = HubIcons.Plus, compact = true) } })
    if (adding || editing != null) TaskEditor(vm, ui, editing) { adding = false; editing = null }
    if (pending == 0 && !adding) EmptyState("All clear", "Add a task with or without a date. Dated tasks are grouped as Today, Tomorrow, Next 7 days and Later.")
    StickyStack(sections.filter { it.kind != SectionKind.COMPLETED }.flatMap { s -> s.items.map { PinnedTask(s.kind, it) } }, ui.today,
        onDone = { vm.setTaskDone(it.day, true) }, onEdit = { editing = it; adding = false })
    sections.forEach { section ->
        val done = section.kind == SectionKind.COMPLETED
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 4.dp)) {
            Text(section.kind.title.uppercase() + " · ${section.items.size}", style = MaterialTheme.typography.labelLarge,
                color = if (section.kind == SectionKind.OVERDUE) Hub.colors.danger else Hub.colors.ink, modifier = Modifier.weight(1f))
            if (done) HubButton(if (showDone) "Hide" else "Show", { showDone = !showDone }, tone = ButtonTone.Plain, compact = true)
        }
        if (!done || showDone) section.items.forEach { item ->
            TaskRow(item, ui.today, onDone = { vm.setTaskDone(item.day, it) }, onEdit = { editing = item.day.task; adding = false }, onDelete = { vm.deleteTask(item.day.task) })
        }
    }
}

private val shortDate = DateTimeFormatter.ofPattern("EEE d MMM")
private fun dueLabel(date: LocalDate?, today: LocalDate): String? = when {
    date == null -> null
    date == today -> "Today"
    date == today.plusDays(1) -> "Tomorrow"
    date.year == today.year -> date.format(shortDate)
    else -> date.format(DateTimeFormatter.ofPattern("d MMM yyyy"))
}

@Composable private fun TaskRow(item: AgendaItem, today: LocalDate, onDone: (Boolean) -> Unit, onEdit: () -> Unit, onDelete: () -> Unit) {
    val t = item.day.task
    val completed = item.day.completed
    // Repeating occurrences can't be ticked before their day; one-offs can be finished early.
    val canComplete = t.recurrence == Recurrence.NONE || item.date?.isAfter(today) != true
    HubSurface(Modifier.fillMaxWidth(), color = if (completed) Hub.colors.raised else Hub.colors.surface, shadow = 3.dp) {
        Row(Modifier.fillMaxWidth().padding(start = 4.dp, end = 10.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            if (canComplete) HubCheck(completed, onDone, if (completed) "Mark ${t.title} not done" else "Complete ${t.title}", check = HubIcons.Check)
            else Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) { Dot(Hub.colors.raised, 14.dp) }
            Column(Modifier.weight(1f).padding(vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Text(t.title, style = MaterialTheme.typography.titleMedium, color = if (completed) Hub.colors.inkSoft else Hub.colors.ink,
                    textDecoration = if (completed) androidx.compose.ui.text.style.TextDecoration.LineThrough else null)
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    dueLabel(item.date, today)?.let { Pill(it, if (item.date?.isBefore(today) == true && !completed) Hub.colors.peach else Hub.colors.cyan) }
                    t.dueTime?.let { Pill(it.format(timeFmt), Hub.colors.apricot) }
                    if (t.priority == Priority.HIGH) Pill("High", Hub.colors.peach)
                    when (t.recurrence) { Recurrence.DAILY -> Pill("Daily", Hub.colors.mint); Recurrence.WEEKLY -> Pill("Weekly", Hub.colors.mint); Recurrence.NONE -> Unit }
                    if (t.google) Pill("Google", Hub.colors.lavender)
                }
            }
            HubIconButton(HubIcons.Edit, "Edit ${t.title}", onEdit)
            Spacer(Modifier.width(4.dp))
            HubIconButton(HubIcons.Trash, "Delete ${t.title}", onDelete, color = Hub.colors.peach)
        }
    }
}

@Composable private fun TaskEditor(vm: FocusViewModel, ui: FocusUi, task: Task?, close: () -> Unit) {
    val context = androidx.compose.ui.platform.LocalContext.current
    var title by rememberSaveable(task?.id) { mutableStateOf(task?.title ?: "") }
    var priority by rememberSaveable(task?.id) { mutableIntStateOf(task?.priority?.ordinal ?: 1) }
    var repeat by rememberSaveable(task?.id) { mutableIntStateOf(task?.recurrence?.ordinal ?: 0) }
    var date by rememberSaveable(task?.id) { mutableStateOf(if (task == null || task.undated) null else task.firstDay.toString()) }
    var due by rememberSaveable(task?.id) { mutableStateOf(task?.dueTime?.toString() ?: "") }
    val picked = date?.let(LocalDate::parse)
    HubCard(if (task == null) "New task" else "Edit task") {
        HubField(title, { title = it }, "Title", placeholder = "What needs doing?")
        Text("DUE", style = MaterialTheme.typography.labelLarge, color = Hub.colors.ink)
        val chips = listOf("No date", "Today", "Tomorrow", picked?.takeIf { it != ui.today && it != ui.today.plusDays(1) }?.format(shortDate) ?: "Pick date…")
        val selected = when (picked) { null -> 0; ui.today -> 1; ui.today.plusDays(1) -> 2; else -> 3 }
        PillTabs(chips, selected, { i ->
            when (i) {
                0 -> { date = null; due = ""; repeat = 0 }
                1 -> date = ui.today.toString()
                2 -> date = ui.today.plusDays(1).toString()
                else -> { val base = picked ?: ui.today
                    android.app.DatePickerDialog(context, { _, y, m, d -> date = LocalDate.of(y, m + 1, d).toString() }, base.year, base.monthValue - 1, base.dayOfMonth).show() }
            }
        }, color = Hub.colors.cyan)
        if (picked != null) {
            HubField(due, { due = it }, "Time (optional)", placeholder = "e.g. 17:30")
            Text("REPEAT", style = MaterialTheme.typography.labelLarge, color = Hub.colors.ink)
            ChoiceCells(listOf("Once", "Daily", "Weekly"), repeat, { repeat = it }, description = "Repeat")
        }
        Text("PRIORITY", style = MaterialTheme.typography.labelLarge, color = Hub.colors.ink)
        ChoiceCells(listOf("Low", "Normal", "High"), priority, { priority = it }, description = "Priority")
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            HubButton("Save", {
                vm.saveTask {
                    val time = due.trim().takeIf { it.isNotEmpty() && picked != null }?.let { runCatching { LocalTime.parse(if (it.length == 4) "0$it" else it) }.getOrElse { throw IllegalArgumentException("Use 24-hour time like 07:30 or 17:30.") } }
                    TaskDraft(task?.id, title, picked ?: task?.firstDay ?: ui.today, Priority.entries[priority], time,
                        if (picked == null) Recurrence.NONE else Recurrence.entries[repeat], carryForward = false, undated = picked == null)
                }
                if (title.isNotBlank()) close()
            }, Modifier.weight(1f), icon = HubIcons.Check)
            HubButton("Cancel", close, tone = ButtonTone.Plain)
        }
    }
}

// ---------------------------------------------------------------- Habits
@Composable private fun HabitsPane(vm: FocusViewModel, ui: FocusUi) {
    var adding by rememberSaveable { mutableStateOf(false) }
    var editing by remember { mutableStateOf<Habit?>(null) }
    SectionHeader("Daily habits", action = { HubButton("Add", { adding = true; editing = null }, icon = HubIcons.Plus, compact = true) })
    Text("A blank day stays “not recorded”. Use None to confirm a zero.", style = MaterialTheme.typography.bodyMedium, color = Hub.colors.inkSoft)
    if (adding || editing != null) HabitEditor(vm, editing) { adding = false; editing = null }
    if (ui.snapshot.habits.isEmpty() && !adding) EmptyState("No habits yet", "Track counts, minutes or yes/no goals. Sensitive habits stay hidden until you reveal them.")
    ui.snapshot.habits.sortedBy { it.createdAt }.forEach { habit -> HabitCard(vm, ui, habit, onEdit = { editing = habit; adding = false }) }
}

@Composable private fun HabitCard(vm: FocusViewModel, ui: FocusUi, habit: Habit, onEdit: () -> Unit) {
    var revealed by remember(habit.id) { mutableStateOf(!habit.sensitive) }
    val today = ui.entry(habit.id, ui.today)
    val met = goalMet(habit, today)
    HubPanel(color = Hub.colors.surface) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(if (revealed) habit.label else "Private habit · hidden", style = MaterialTheme.typography.titleLarge, color = Hub.colors.ink)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Pill(when (habit.direction) { GoalDirection.INCREASE -> "At least ${habit.unit.format(habit.target)}"; GoalDirection.REDUCE -> "At most ${habit.unit.format(habit.target)}"; GoalDirection.ABSTAIN -> "Abstain" }, Hub.colors.cyan)
                    Pill("Manual", Hub.colors.raised)
                    if (habit.sensitive) Pill("Private", Hub.colors.lavender)
                }
            }
            if (habit.sensitive) HubIconButton(if (revealed) HubIcons.Lock else HubIcons.Eye, if (revealed) "Hide habit" else "Reveal habit", { revealed = !revealed })
        }
        if (revealed) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Column(Modifier.weight(1f)) {
                    Text("TODAY", style = MaterialTheme.typography.labelMedium, color = Hub.colors.inkSoft)
                    Text(today?.let { habit.unit.format(it.value) } ?: "Not recorded", style = MaterialTheme.typography.headlineMedium, color = Hub.colors.ink)
                    met?.let { Text(if (it) "Goal met" else "Goal not met", style = MaterialTheme.typography.labelMedium, color = Hub.colors.inkSoft) }
                }
                when (habit.unit) {
                    HabitUnit.YES_NO -> {
                        HubButton("Yes", { vm.logHabit(habit, ui.today, 1.0) }, tone = if (today?.value == 1.0) ButtonTone.Primary else ButtonTone.Plain, compact = true)
                        HubButton("No", { vm.logHabit(habit, ui.today, 0.0) }, tone = if (today?.value == 0.0) ButtonTone.Primary else ButtonTone.Plain, compact = true)
                    }
                    else -> {
                        val step = if (habit.unit == HabitUnit.MINUTES) 5.0 else 1.0
                        HubIconButton(HubIcons.Minus, "Decrease ${habit.label}", { val v = (today?.value ?: 0.0) - step; vm.logHabit(habit, ui.today, if (v < 0) 0.0 else v) })
                        HubIconButton(HubIcons.Plus, "Increase ${habit.label}", { vm.logHabit(habit, ui.today, (today?.value ?: 0.0) + step) }, color = Hub.colors.lime)
                    }
                }
            }
            // Text actions on the left, icon-only edit/remove on the right so the row never wraps on narrow screens.
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (habit.unit != HabitUnit.YES_NO) HubButton("None today", { vm.logHabit(habit, ui.today, 0.0) }, tone = ButtonTone.Mint, compact = true)
                if (today != null) HubButton("Clear", { vm.logHabit(habit, ui.today, null) }, tone = ButtonTone.Plain, compact = true)
                Spacer(Modifier.weight(1f))
                HubIconButton(HubIcons.Edit, "Edit habit", onEdit)
                HubIconButton(HubIcons.Trash, "Remove habit", { vm.deleteHabit(habit) }, color = Hub.colors.peach)
            }
            WeekStrip(ui, habit)
        }
    }
}

@Composable private fun WeekStrip(ui: FocusUi, habit: Habit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        (6 downTo 0).forEach { back ->
            val day = ui.today.minusDays(back.toLong())
            val e = ui.entry(habit.id, day)
            val met = goalMet(habit, e)
            val shape = RoundedCornerShape(8.dp)
            val fill = when (met) { true -> Hub.colors.mint; false -> Hub.colors.apricot; null -> Hub.colors.raised }
            Column(Modifier.weight(1f).clip(shape).background(fill).border(1.5.dp, Hub.colors.outline, shape).padding(vertical = 6.dp)
                .semantics { contentDescription = "${day.dayOfWeek}: ${e?.let { habit.unit.format(it.value) } ?: "not recorded"}" },
                horizontalAlignment = Alignment.CenterHorizontally) {
                Text(day.dayOfWeek.getDisplayName(DayStyle.NARROW, Locale.getDefault()), style = MaterialTheme.typography.labelSmall, color = Hub.colors.onAccent)
                Text(e?.let { habit.unit.format(it.value).removeSuffix(" min") } ?: "–", style = MaterialTheme.typography.titleSmall, color = Hub.colors.onAccent, maxLines = 1)
            }
        }
    }
}

@Composable private fun HabitEditor(vm: FocusViewModel, habit: Habit?, close: () -> Unit) {
    var label by rememberSaveable(habit?.id) { mutableStateOf(habit?.label ?: "") }
    var unit by rememberSaveable(habit?.id) { mutableIntStateOf(habit?.unit?.ordinal ?: 0) }
    var direction by rememberSaveable(habit?.id) { mutableIntStateOf(habit?.direction?.ordinal ?: 0) }
    var target by rememberSaveable(habit?.id) { mutableStateOf(habit?.target?.let { if (it % 1.0 == 0.0) it.toLong().toString() else it.toString() } ?: "1") }
    var sensitive by rememberSaveable(habit?.id) { mutableStateOf(habit?.sensitive ?: false) }
    HubCard(if (habit == null) "New habit" else "Edit habit") {
        HubField(label, { label = it }, "Label", placeholder = "e.g. Read, Water, Walk")
        if (habit == null) {
            Text("UNIT", style = MaterialTheme.typography.labelLarge, color = Hub.colors.ink)
            ChoiceCells(HabitUnit.entries.map { it.label.replaceFirstChar(Char::uppercase) }, unit, { unit = it }, description = "Unit")
        } else Text("Unit: ${habit.unit.label} (create a new habit to change units)", style = MaterialTheme.typography.bodyMedium, color = Hub.colors.inkSoft)
        Text("GOAL", style = MaterialTheme.typography.labelLarge, color = Hub.colors.ink)
        ChoiceCells(listOf("Increase", "Reduce", "Abstain"), direction, { direction = it; if (it == 2) target = "0" }, description = "Goal")
        if (direction != 2) HubField(target, { target = it }, "Daily target", number = true)
        Row(verticalAlignment = Alignment.CenterVertically) {
            HubCheck(sensitive, { sensitive = it }, "Private habit", color = Hub.colors.lavender, check = HubIcons.Check)
            Text("Private — hide label and values by default", style = MaterialTheme.typography.bodyLarge, color = Hub.colors.ink)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            HubButton("Save", {
                vm.saveHabit {
                    val goal = GoalDirection.entries[direction]
                    val value = if (goal == GoalDirection.ABSTAIN) 0.0 else target.trim().toDoubleOrNull() ?: throw IllegalArgumentException("Enter a numeric target.")
                    HabitDraft(habit?.id, label, habit?.unit ?: HabitUnit.entries[unit], goal, value, sensitive)
                }
                if (label.isNotBlank()) close()
            }, Modifier.weight(1f), icon = HubIcons.Check)
            HubButton("Cancel", close, tone = ButtonTone.Plain)
        }
    }
}

// ---------------------------------------------------------------- Mood
private val backdates = listOf("Now" to 0L, "15 min ago" to 15L, "1 hr ago" to 60L, "3 hr ago" to 180L)

@Composable private fun MoodPane(vm: FocusViewModel, ui: FocusUi) {
    var selected by rememberSaveable { mutableStateOf<String?>(null) }
    var note by rememberSaveable { mutableStateOf("") }
    var back by rememberSaveable { mutableIntStateOf(0) }
    var editing by remember { mutableStateOf<MoodEntry?>(null) }
    SectionHeader(if (editing == null) "How are you?" else "Edit entry")
    Text("Every save adds a timestamped entry. Log as often as you like.", style = MaterialTheme.typography.bodyMedium, color = Hub.colors.inkSoft)
    MoodGrid(selected?.let(Mood::fromCode)) { selected = it.code }
    if (editing == null) PillTabs(backdates.map { it.first }, back, { back = it }, color = Hub.colors.apricot)
    HubField(note, { note = it }, "Private note (optional)", singleLine = false)
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        HubButton(if (editing == null) "Log mood" else "Save changes", {
            val mood = selected?.let(Mood::fromCode) ?: return@HubButton
            val at = editing?.occurredAt ?: vm.now().minus(Duration.ofMinutes(backdates[back].second))
            vm.saveMood(editing?.id, mood, at, note)
            selected = null; note = ""; back = 0; editing = null
        }, Modifier.weight(1f), enabled = selected != null, trailingIcon = HubIcons.Arrow)
        if (editing != null) HubButton("Cancel", { editing = null; selected = null; note = "" }, tone = ButtonTone.Plain)
    }
    val todays = ui.recentMoods.filter { it.occurredAt.atZone(ui.zone).toLocalDate() == ui.today }
    SectionHeader("Today · ${todays.size}")
    if (ui.recentMoods.isEmpty()) EmptyState("No entries yet", "Pick a mood above. Entries stay on this device.")
    ui.recentMoods.take(20).forEach { entry ->
        MoodRow(entry, ui.zone, onEdit = { editing = entry; selected = entry.mood.code; note = entry.note ?: "" }, onDelete = { vm.deleteMood(entry) })
    }
}

@Composable fun MoodGrid(selected: Mood?, onSelect: (Mood) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Mood.entries.chunked(3).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                row.forEach { mood ->
                    HubSurface(Modifier.weight(1f), color = if (mood == selected) moodColor(mood) else Hub.colors.surface, radius = 14.dp, shadow = if (mood == selected) 4.dp else 2.dp,
                        onClick = { onSelect(mood) }, onClickLabel = mood.label) {
                        Column(Modifier.fillMaxWidth().padding(vertical = 10.dp, horizontal = 4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(mood.emoji, style = MaterialTheme.typography.headlineMedium)
                            Text(mood.label, style = MaterialTheme.typography.labelSmall, color = if (mood == selected) Hub.colors.onAccent else Hub.colors.ink, textAlign = TextAlign.Center, minLines = 2)
                        }
                    }
                }
            }
        }
    }
}

@Composable private fun MoodRow(entry: MoodEntry, zone: ZoneId, onEdit: () -> Unit, onDelete: () -> Unit) {
    var open by remember(entry.id) { mutableStateOf(false) }
    val at = entry.occurredAt.atZone(zone)
    HubSurface(Modifier.fillMaxWidth(), shadow = 3.dp, onClick = if (entry.note != null) ({ open = true }) else null, onClickLabel = "Read note") {
        Row(Modifier.fillMaxWidth().padding(10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Box(Modifier.size(44.dp).clip(RoundedCornerShape(10.dp)).background(moodColor(entry.mood)).border(1.5.dp, Hub.colors.outline, RoundedCornerShape(10.dp)), contentAlignment = Alignment.Center) {
                Text(entry.mood.emoji, style = MaterialTheme.typography.titleLarge)
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(entry.mood.label, style = MaterialTheme.typography.titleMedium, color = Hub.colors.ink)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("${at.toLocalDate().format(dayFmt)} · ${at.toLocalTime().format(timeFmt)}", style = MaterialTheme.typography.bodySmall, color = Hub.colors.inkSoft)
                    if (entry.note != null) Pill("note", Hub.colors.apricot)
                }
            }
            HubIconButton(HubIcons.Edit, "Edit mood entry", onEdit)
            HubIconButton(HubIcons.Trash, "Delete mood entry", onDelete, color = Hub.colors.peach)
        }
    }
    val note = entry.note
    if (open && note != null) androidx.compose.ui.window.Dialog(onDismissRequest = { open = false }) {
        HubPanel(padding = 20.dp) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Box(Modifier.size(52.dp).clip(RoundedCornerShape(12.dp)).background(moodColor(entry.mood)).border(1.5.dp, Hub.colors.outline, RoundedCornerShape(12.dp)), contentAlignment = Alignment.Center) {
                    Text(entry.mood.emoji, style = MaterialTheme.typography.headlineMedium)
                }
                Column {
                    Text(entry.mood.label, style = MaterialTheme.typography.titleLarge, color = Hub.colors.ink)
                    Text("${at.toLocalDate().format(dayFmt)} · ${at.toLocalTime().format(timeFmt)}", style = MaterialTheme.typography.bodySmall, color = Hub.colors.inkSoft)
                }
            }
            HubDivider()
            Text(note, style = MaterialTheme.typography.bodyLarge, color = Hub.colors.ink, modifier = Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState()))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                HubButton("Close", { open = false }, Modifier.weight(1f), tone = ButtonTone.Plain, compact = true)
                HubButton("Edit", { open = false; onEdit() }, Modifier.weight(1f), compact = true, icon = HubIcons.Edit)
            }
        }
    }
}

// ---------------------------------------------------------------- Trends
@Composable private fun TrendsPane(ui: FocusUi, workouts: kotlinx.coroutines.flow.Flow<List<dev.personalhub.core.WorkoutDay>>? = null) {
    var rangeIndex by rememberSaveable { mutableIntStateOf(1) }
    val range = TrendRange.entries[rangeIndex].range(ui.today, ui.zone)
    PillTabs(TrendRange.entries.map { it.label }, rangeIndex, { rangeIndex = it }, color = Hub.colors.cyan)
    val dist = moodDistribution(ui.snapshot.moods, range)
    val days = range.start.datesUntil(range.endInclusive.plusDays(1)).count()
    HubCard("Mood distribution", trailing = { Pill("${dist.observationCount} entries", Hub.colors.lavender) }) {
        Text("Logged on ${dist.recordedDays} of $days days. Categories are counted, never averaged into a score.", style = MaterialTheme.typography.bodySmall, color = Hub.colors.inkSoft)
        if (dist.observationCount == 0) Text("No mood entries in this range.", style = MaterialTheme.typography.bodyLarge, color = Hub.colors.ink)
        else Mood.entries.filter { (dist.counts[it] ?: 0) > 0 }.sortedByDescending { dist.counts[it] }.forEach { mood ->
            val n = dist.counts[mood] ?: 0
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(mood.emoji, style = MaterialTheme.typography.titleMedium)
                Column(Modifier.weight(1f)) {
                    Text("${mood.label} · $n", style = MaterialTheme.typography.labelMedium, color = Hub.colors.ink)
                    HubBar(n / dist.observationCount.toFloat(), color = moodColor(mood))
                }
            }
        }
    }
    if (rangeIndex == 0) {
        val events = moodEvents(ui.snapshot.moods, range)
        HubCard("Day timeline") {
            if (events.isEmpty()) Text("Nothing logged today.", style = MaterialTheme.typography.bodyLarge, color = Hub.colors.inkSoft)
            events.forEach { e -> Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(e.occurredAt.atZone(ui.zone).toLocalTime().format(timeFmt), style = MaterialTheme.typography.labelMedium, color = Hub.colors.inkSoft, modifier = Modifier.width(72.dp))
                Dot(moodColor(e.mood), 14.dp); Text("${e.mood.emoji} ${e.mood.label}", style = MaterialTheme.typography.bodyLarge, color = Hub.colors.ink)
            } }
        }
    } else MoodDailyStack(ui, range)
    workouts?.let { WorkoutTrend(it, range) }
    ui.snapshot.habits.forEach { habit -> HabitTrend(habit, ui, range) }
}

@Composable private fun MoodDailyStack(ui: FocusUi, range: dev.personalhub.core.DateRange) {
    val days = range.start.datesUntil(range.endInclusive.plusDays(1)).toList()
    val byDay = days.associateWith { d -> moodEvents(ui.snapshot.moods, dev.personalhub.core.DateRange(d, d, ui.zone)) }
    val max = (byDay.values.maxOfOrNull { it.size } ?: 0).coerceAtLeast(1)
    HubCard("Entries per day") {
        Row(Modifier.fillMaxWidth().height(120.dp), horizontalArrangement = Arrangement.spacedBy(if (days.size > 10) 2.dp else 6.dp), verticalAlignment = Alignment.Bottom) {
            days.forEach { d ->
                val events = byDay[d].orEmpty()
                Column(Modifier.weight(1f).fillMaxHeight().semantics { contentDescription = "$d: ${events.size} entries" }, verticalArrangement = Arrangement.Bottom) {
                    if (events.isEmpty()) Box(Modifier.fillMaxWidth().height(3.dp).background(Hub.colors.dot))
                    events.sortedBy { it.mood.ordinal }.forEach { e -> Box(Modifier.fillMaxWidth().weight(1f / max, fill = false).height((100f / max).dp).background(moodColor(e.mood)).border(0.5.dp, Hub.colors.outline)) }
                }
            }
        }
        Text("Each block is one entry; empty days were not logged.", style = MaterialTheme.typography.bodySmall, color = Hub.colors.inkSoft)
    }
}

@Composable private fun WorkoutTrend(source: kotlinx.coroutines.flow.Flow<List<dev.personalhub.core.WorkoutDay>>, range: dev.personalhub.core.DateRange) {
    val all by source.collectAsStateWithLifecycle(emptyList())
    val days = range.start.datesUntil(range.endInclusive.plusDays(1)).toList()
    val byDay = all.associateBy { it.day }
    val max = (days.maxOfOrNull { byDay[it]?.minutes ?: 0 } ?: 0).coerceAtLeast(1)
    val total = days.sumOf { byDay[it]?.workouts ?: 0 }
    HubCard("Workouts", trailing = { Pill("$total in range", Hub.colors.lime) }) {
        Row(Modifier.fillMaxWidth().height(90.dp), horizontalArrangement = Arrangement.spacedBy(if (days.size > 10) 2.dp else 6.dp), verticalAlignment = Alignment.Bottom) {
            days.forEach { d ->
                val m = byDay[d]
                Box(Modifier.weight(1f).fillMaxHeight().semantics { contentDescription = "$d: ${m?.workouts ?: 0} workouts, ${m?.minutes ?: 0} min" }, contentAlignment = Alignment.BottomCenter) {
                    if (m != null && m.workouts > 0) Box(Modifier.fillMaxWidth().fillMaxHeight((m.minutes / max.toFloat()).coerceAtLeast(0.05f)).background(Hub.colors.lime).border(1.dp, Hub.colors.outline))
                }
            }
        }
        Text("Bar height = training minutes. ${days.sumOf { byDay[it]?.minutes ?: 0 }} min · ${days.sumOf { byDay[it]?.workingSets ?: 0 }} working sets. Rest days are simply empty.",
            style = MaterialTheme.typography.bodySmall, color = Hub.colors.inkSoft)
    }
}

@Composable private fun HabitTrend(habit: Habit, ui: FocusUi, range: dev.personalhub.core.DateRange) {
    val series = habitSeries(habit, ui.snapshot.habitEntries, range)
    val known = series.points.mapNotNull { it.value }
    val max = (known.maxOrNull() ?: 0.0).coerceAtLeast(habit.target).coerceAtLeast(1.0)
    HubCard(if (habit.sensitive) "Private habit" else habit.label, trailing = { Pill("${known.size}/${series.points.size} days logged", Hub.colors.apricot) }) {
        if (habit.sensitive) Text("Values hidden. Reveal on the Habits tab.", style = MaterialTheme.typography.bodyMedium, color = Hub.colors.inkSoft)
        else {
            Row(Modifier.fillMaxWidth().height(90.dp), horizontalArrangement = Arrangement.spacedBy(if (series.points.size > 10) 2.dp else 6.dp), verticalAlignment = Alignment.Bottom) {
                series.points.forEach { p ->
                    Box(Modifier.weight(1f).fillMaxHeight().semantics { contentDescription = "${p.day}: ${p.value?.let { habit.unit.format(it) } ?: "not recorded"}" }, contentAlignment = Alignment.BottomCenter) {
                        if (p.value == null) Text("·", color = Hub.colors.inkSoft)
                        else Box(Modifier.fillMaxWidth().fillMaxHeight((p.value!! / max).toFloat().coerceAtLeast(0.03f)).background(if (goalMet(habit, HabitEntry(habit.id, p.day, p.value!!, p.value == 0.0, null, Instant.EPOCH)) == true) Hub.colors.mint else Hub.colors.apricot).border(1.dp, Hub.colors.outline))
                    }
                }
            }
            Text(if (known.isEmpty()) "No entries in range." else "Total ${habit.unit.format(known.sum())} · dots mark days not recorded (unknown, not zero).", style = MaterialTheme.typography.bodySmall, color = Hub.colors.inkSoft)
        }
    }
}

/** Compact Today card: today's tasks with completion controls. */
@Composable fun FocusTodayCard(vm: FocusViewModel, onOpen: () -> Unit) {
    val ui by vm.state.collectAsStateWithLifecycle()
    val sections = agenda(ui.snapshot, ui.today)
    val items = sections.filter { it.kind == SectionKind.OVERDUE || it.kind == SectionKind.TODAY }.flatMap { it.items }
    val overdue = sections.firstOrNull { it.kind == SectionKind.OVERDUE }?.items?.size ?: 0
    HubCard("📝 Today's tasks", trailing = { Pill(if (items.isEmpty()) "None" else if (overdue > 0) "$overdue overdue" else "${items.size} due", if (overdue > 0) Hub.colors.peach else Hub.colors.mint) }, onClick = onOpen) {
        if (items.isEmpty()) Text("Nothing due today. Tap to see everything.", style = MaterialTheme.typography.bodyLarge, color = Hub.colors.inkSoft)
        items.take(5).forEach { item ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                HubCheck(false, { vm.setTaskDone(item.day, it) }, "Complete ${item.day.task.title}", check = HubIcons.Check)
                Text(item.day.task.title, style = MaterialTheme.typography.bodyLarge, color = Hub.colors.ink, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (item.date?.isBefore(ui.today) == true) Text("overdue", style = MaterialTheme.typography.labelMedium, color = Hub.colors.danger)
                else item.day.task.dueTime?.let { Text(it.format(timeFmt), style = MaterialTheme.typography.labelMedium, color = Hub.colors.inkSoft) }
            }
        }
        if (items.size > 5) Text("+${items.size - 5} more", style = MaterialTheme.typography.labelMedium, color = Hub.colors.inkSoft)
    }
}

@Composable fun MoodQuickCard(vm: FocusViewModel, onOpen: () -> Unit) {
    val ui by vm.state.collectAsStateWithLifecycle()
    val last = ui.recentMoods.firstOrNull()
    HubCard("😊 Check in", color = Hub.colors.lavender, onClick = onOpen, trailing = { Icon(HubIcons.Arrow, null, tint = Hub.colors.onAccent) }) {
        // HAB-06: mood values stay off the Today page; only the time of the last check-in is shown.
        Text(last?.let { "Last check-in at ${it.occurredAt.atZone(ui.zone).toLocalTime().format(timeFmt)}" } ?: "How are you feeling right now?",
            style = MaterialTheme.typography.bodyLarge, color = Hub.colors.onAccent)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf(Mood.CALM_CONTENT, Mood.GOOD_ENERGISED, Mood.ANXIOUS_RESTLESS, Mood.LOW_SAD, Mood.BORED).forEach { m ->
                Box(Modifier.size(48.dp).clip(RoundedCornerShape(12.dp)).background(Hub.colors.surface).border(1.5.dp, Hub.colors.outline, RoundedCornerShape(12.dp))
                    .clickable(role = Role.Button, onClickLabel = "Log ${m.label}") { vm.saveMood(null, m, vm.now(), null) }, contentAlignment = Alignment.Center) { Text(m.emoji, style = MaterialTheme.typography.titleLarge) }
            }
        }
    }
}
