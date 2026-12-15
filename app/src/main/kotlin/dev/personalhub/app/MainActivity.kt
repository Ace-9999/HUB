package dev.personalhub.app

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.*
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import dev.personalhub.core.*
import dev.personalhub.design.*
import dev.personalhub.feature.college.*
import dev.personalhub.feature.focus.*
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.map
import androidx.lifecycle.lifecycleScope
import java.time.LocalTime
import java.time.format.DateTimeFormatter

class MainActivity : ComponentActivity() {
    companion object { const val OPEN_USAGE = "openUsage"; const val OPEN_TARGET = "openTarget" }
    /** Where a tapped notification wants to go ("marks", "timetable", "workout", "inbox"); consumed by the shell. */
    val openTarget = mutableStateOf<String?>(null)
    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); intent.getStringExtra(OPEN_TARGET)?.let { openTarget.value = it } }
    private val consent = registerForActivityResult(androidx.activity.result.contract.ActivityResultContracts.StartIntentSenderForResult()) { r ->
        val app = application as PersonalHubApplication
        val token = dev.personalhub.googletasks.GoogleAuth.tokenFromConsent(this, r.data)
        lifecycleScope.launch { if (token != null) { app.googleTasks.sync(token); app.googleTasks.schedule(this@MainActivity) } }
    }
    /** Enables sync and runs it; launches Google's consent screen when needed. */
    fun connectGoogleTasks() {
        val app = application as PersonalHubApplication
        lifecycleScope.launch {
            app.settings.googleTasks(true)
            when (val a = runCatching { dev.personalhub.googletasks.GoogleAuth.authorize(this@MainActivity) }.getOrNull()) {
                is dev.personalhub.googletasks.Auth.NeedsConsent -> consent.launch(androidx.activity.result.IntentSenderRequest.Builder(a.intent.intentSender).build())
                is dev.personalhub.googletasks.Auth.Token -> { app.googleTasks.sync(a.value); app.googleTasks.schedule(this@MainActivity) }
                null -> app.googleTasks.sync()
            }
        }
    }
    /** Device-credential/biometric prompt (platform API; no extra library). Unlock lasts until the app leaves the foreground. */
    fun unlockFocus() {
        val km = getSystemService(android.app.KeyguardManager::class.java)
        if (!km.isDeviceSecure) { FocusLock.unlock(); return }
        val builder = android.hardware.biometrics.BiometricPrompt.Builder(this).setTitle("Unlock Focus").setSubtitle("Tasks, habits and mood stay private")
        if (android.os.Build.VERSION.SDK_INT >= 30) builder.setAllowedAuthenticators(android.hardware.biometrics.BiometricManager.Authenticators.BIOMETRIC_WEAK or android.hardware.biometrics.BiometricManager.Authenticators.DEVICE_CREDENTIAL)
        else @Suppress("DEPRECATION") builder.setDeviceCredentialAllowed(true)
        builder.build().authenticate(android.os.CancellationSignal(), mainExecutor, object : android.hardware.biometrics.BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: android.hardware.biometrics.BiometricPrompt.AuthenticationResult?) { FocusLock.unlock() }
        })
    }
    /** Manual VTOP website sign-in (captcha fallback); a signed-in result continues the sync in the background. */
    private val portalSignIn: androidx.activity.result.ActivityResultLauncher<Intent> =
        registerForActivityResult(androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult()) { r ->
            if (r.resultCode == RESULT_OK) collegeSync.request(SyncRequest.from(r.data))
        }
    val collegeSync: CollegeSync by lazy {
        CollegeSync(this, application as PersonalHubApplication) { request -> portalSignIn.launch(request.into(Intent(this, CollegeConnectActivity::class.java))) }
    }
    override fun onDestroy() { collegeSync.dispose(); super.onDestroy() }
    override fun onStop() { super.onStop(); if (!isChangingConfigurations) FocusLock.lock() }
    override fun onStart() {
        super.onStart()
        val app = application as PersonalHubApplication
        lifecycleScope.launch { if (app.googleTasks.enabled()) app.googleTasks.syncSoon(this@MainActivity, 1) }
    }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val app = application as PersonalHubApplication
        intent?.getStringExtra(OPEN_TARGET)?.let { openTarget.value = it }
        setContent {
            val theme by app.settings.theme.collectAsStateWithLifecycle(SettingsStore.DEFAULT_THEME)
            PersonalHubTheme(theme) {
                val dark = Hub.colors.dark
                val view = androidx.compose.ui.platform.LocalView.current
                SideEffect { androidx.core.view.WindowCompat.getInsetsController(window, view).run { isAppearanceLightStatusBars = !dark; isAppearanceLightNavigationBars = !dark } }
                HubApp(app, theme, collegeSync, intent?.getBooleanExtra(OPEN_USAGE, false) == true, openTarget)
            }
        }
    }
}

val sections = SectionRegistry(listOf(Section("today", "Today"), Section("college", "College"), Section("training", "Train"), Section("focus", "Focus")))
private val navItems = listOf(NavItem("today", "Today", HubIcons.Home), NavItem("college", "College", HubIcons.School),
    NavItem("training", "Train", HubIcons.Dumbbell), NavItem("focus", "Focus", HubIcons.Bolt))

private val tabs = listOf("today", "college", "training", "focus")

@Composable fun HubApp(app: PersonalHubApplication, theme: String, sync: CollegeSync, openUsage: Boolean = false, target: MutableState<String?> = remember { mutableStateOf(null) }) {
    // Bottom destinations are pages of a horizontal pager: swipe or tap to move between Today, College, Train and Focus.
    val pager = rememberPagerState(initialPage = if (openUsage) 3 else 0) { tabs.size }
    var settings by rememberSaveable { mutableStateOf(false) }
    var inbox by rememberSaveable { mutableStateOf(false) }
    var collegePage by rememberSaveable { mutableStateOf(CollegePage.OVERVIEW) }
    var focusTab by rememberSaveable { mutableIntStateOf(if (openUsage) 4 else 0) }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val focus: FocusViewModel = viewModel(factory = viewModelFactory { initializer { FocusViewModel(app.focus, app.time) } })
    val usage: UsageViewModel = viewModel(factory = viewModelFactory { initializer { UsageViewModel(app.usage, app.usageEngine, app.time.zone) } })
    val openAccessibility = { context.startActivity(Intent(android.provider.Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
    val training: dev.personalhub.feature.training.TrainingViewModel = viewModel(factory = viewModelFactory { initializer { dev.personalhub.feature.training.TrainingViewModel(app.training, app.time, app.restAlerts) } })
    val workoutDays = remember {
        training.state.map { ui ->
            ui.finished.groupBy { it.startedAt.atZone(app.time.zone).toLocalDate() }.map { (d, ws) ->
                dev.personalhub.core.WorkoutDay(d, ws.size, ws.sumOf { java.time.Duration.between(it.startedAt, it.finishedAt).toMinutes() }, ws.sumOf { dev.personalhub.training.api.workingSets(it) })
            }
        }
    }
    var trainNav by rememberSaveable(stateSaver = TrainNavSaver) { mutableStateOf(dev.personalhub.feature.training.TrainNav()) }
    val college: CollegeViewModel = viewModel(factory = viewModelFactory { initializer { CollegeViewModel(app.college, app.time) } })
    // Light sync unless the semester changes, heavy data was never fetched, or a full refresh is requested.
    val connect: (String?, Boolean) -> Unit = { semester, force ->
        val snap = college.state.value.snapshot
        val full = force || semester == null || semester != snap.semester?.id || snap.calendar.isEmpty() || snap.results.isEmpty()
        sync.request(SyncRequest(semester, full))
    }
    // Short syncs: marks for one semester, or Biometric Info only.
    val partial: (dev.personalhub.feature.college.PartialSync, String?) -> Unit = { kind, semester ->
        sync.request(SyncRequest(semester, mode = dev.personalhub.vtop.SyncMode.valueOf(kind.name)))
    }
    val loginPrompt = sync.loginPrompt
    val selected = tabs[pager.currentPage]
    val googleControls = remember {
        GoogleTasksControls(app.googleTasks.state, app.settings.googleTasks,
            connect = { (context as? MainActivity)?.connectGoogleTasks() },
            syncNow = { scope.launch { app.googleTasks.sync() } },
            disconnect = { scope.launch { app.settings.googleTasks(false); app.googleTasks.cancel(context) } },
            dismissed = app.settings.googleTasksDismissed, setDismissed = { d -> scope.launch { app.settings.googleTasksDismissed(d) } })
    }
    val go: (String) -> Unit = { tab -> settings = false; inbox = false; sync.closeLogin(); scope.launch { pager.animateScrollToPage(tabs.indexOf(tab)) } }
    val openTarget: (String) -> Unit = { t ->
        when (t) {
            "marks" -> { collegePage = CollegePage.MARKS; go("college") }
            "timetable" -> { collegePage = CollegePage.TIMETABLE; go("college") }
            "workout" -> { trainNav = dev.personalhub.feature.training.TrainNav(dev.personalhub.feature.training.TrainPage.WORKOUT); go("training") }
            "inbox" -> { settings = false; inbox = true }
        }
    }
    // Re-checked whenever the app comes back to the front, so the offer disappears once the widget is placed.
    var widgetPlaced by remember { mutableStateOf(NextClassWidget.placed(context)) }
    androidx.lifecycle.compose.LifecycleResumeEffect(Unit) { widgetPlaced = NextClassWidget.placed(context); onPauseOrDispose { } }
    LaunchedEffect(target.value) { target.value?.let { openTarget(it); target.value = null } }
    val openInbox = { inbox = true }
    // One scroll state per destination; any sub-page change (forward or BACK) starts at the top of the new page.
    val scrolls = remember { tabs.associateWith { androidx.compose.foundation.ScrollState(0) } }
    LaunchedEffect(collegePage) { scrolls.getValue("college").scrollTo(0) }
    LaunchedEffect(trainNav.page, trainNav.arg) { scrolls.getValue("training").scrollTo(0) }
    LaunchedEffect(focusTab) { scrolls.getValue("focus").scrollTo(0) }
    // Tapping the destination you're already on returns to its home page, scrolled to the top.
    val reselect: (String) -> Unit = { tab ->
        when (tab) {
            "college" -> collegePage = CollegePage.OVERVIEW
            "training" -> trainNav = dev.personalhub.feature.training.TrainNav()
        }
        scope.launch { scrolls.getValue(tab).animateScrollTo(0) }
    }

    BackHandler(enabled = loginPrompt != null || settings || inbox || collegePage != CollegePage.OVERVIEW || trainNav.page != dev.personalhub.feature.training.TrainPage.OVERVIEW || pager.currentPage != 0) {
        when {
            loginPrompt != null -> sync.closeLogin()
            inbox -> inbox = false
            settings -> settings = false
            selected == "college" && collegePage != CollegePage.OVERVIEW -> collegePage = CollegePage.OVERVIEW
            selected == "training" && trainNav.page != dev.personalhub.feature.training.TrainPage.OVERVIEW ->
                trainNav = trainNav.pickFor?.let { dev.personalhub.feature.training.TrainNav(it, trainNav.arg) }
                    ?: if (trainNav.page == dev.personalhub.feature.training.TrainPage.EXERCISE) dev.personalhub.feature.training.TrainNav(dev.personalhub.feature.training.TrainPage.CATALOG)
                    else dev.personalhub.feature.training.TrainNav()
            else -> go("today")
        }
    }

    HubCanvas {
        Column(Modifier.fillMaxSize()) {
            Box(Modifier.weight(1f)) {
                HorizontalPager(pager, Modifier.fillMaxSize(), userScrollEnabled = !settings && !inbox && !(selected == "college" && collegePage != CollegePage.OVERVIEW) && !(selected == "training" && trainNav.page != dev.personalhub.feature.training.TrainPage.OVERVIEW),
                    beyondViewportPageCount = 0, key = { tabs[it] }) { index ->
                    // College draws its own full-bleed page and pinned top bar.
                    if (tabs[index] == "college") {
                        val unread = app.inbox.state.collectAsStateWithLifecycle().value.count { !it.read }
                        CollegeScreen(college, collegePage, { collegePage = it }, connect, partial, scrolls.getValue("college"), if (widgetPlaced) null else ({ NextClassWidget.requestPin(context) })) {
                            MarqueeIconButton(HubIcons.Bell, if (unread > 0) "Notifications, $unread new" else "Notifications", unread, openInbox)
                            MarqueeIconButton(HubIcons.Settings, "Settings") { settings = true }
                        }
                        return@HorizontalPager
                    }
                    PageColumn(scrolls.getValue(tabs[index])) {
                        when (tabs[index]) {
                            "today" -> TodayScreen(app, focus, college, training, usage, onSettings = { settings = true }, onInbox = openInbox, openCollege = { collegePage = it; go("college") }, openFocus = { focusTab = it; go("focus") },
                                openTrain = { trainNav = it; go("training") })
                            "training" -> {
                                if (trainNav.page == dev.personalhub.feature.training.TrainPage.OVERVIEW) Header(app, "Train", "Routines & workouts", openInbox) { settings = true }
                                dev.personalhub.feature.training.TrainingContent(training, trainNav) { trainNav = it }
                            }
                            else -> {
                                Header(app, "Focus", "Tasks, habits & mood", openInbox) { settings = true }
                                val locked by app.settings.focusLock.collectAsStateWithLifecycle(false)
                                if (locked && !FocusLock.unlocked) FocusLockedCard { (context as? MainActivity)?.unlockFocus() }
                                else FocusContent(focus, usage, focusTab, { focusTab = it }, openAccessibility, googleControls, workoutDays)
                            }
                        }
                    }
                }
                androidx.compose.animation.AnimatedVisibility(visible = settings, enter = slideInHorizontally(tween(260)) { it / 4 } + fadeIn(tween(200)), exit = slideOutHorizontally(tween(220)) { it / 4 } + fadeOut(tween(160))) {
                    HubCanvas { PageColumn(rememberScrollState()) { SettingsScreen(app, theme, googleControls, onVtopLogin = { sync.openLogin() }) { settings = false } } }
                }
                androidx.compose.animation.AnimatedVisibility(visible = inbox, enter = slideInHorizontally(tween(260)) { it / 4 } + fadeIn(tween(200)), exit = slideOutHorizontally(tween(220)) { it / 4 } + fadeOut(tween(160))) {
                    HubCanvas { PageColumn(rememberScrollState()) { InboxScreen(app, close = { inbox = false }, open = { t -> inbox = false; openTarget(t) }) } }
                }
                // Credentials page: keeps the last prompt while it animates out.
                var lastPrompt by remember { mutableStateOf<LoginPrompt?>(null) }
                if (loginPrompt != null) lastPrompt = loginPrompt
                androidx.compose.animation.AnimatedVisibility(visible = loginPrompt != null, enter = slideInHorizontally(tween(260)) { it / 4 } + fadeIn(tween(200)), exit = slideOutHorizontally(tween(220)) { it / 4 } + fadeOut(tween(160))) {
                    lastPrompt?.let { p -> HubCanvas { PageColumn(rememberScrollState()) { VtopLoginScreen(p, app.vtopAccount, sync) } } }
                }
                // Canvas-coloured scrim keeps scrolled content out from under the status bar icons.
                val marquee = selected == "college" && !settings && !inbox && loginPrompt == null
                Box(Modifier.fillMaxWidth().windowInsetsTopHeight(WindowInsets.statusBars).background(if (marquee) androidx.compose.ui.graphics.Color.Transparent else Hub.colors.canvas).align(Alignment.TopCenter))
                // College is always dark: light status/nav icons while College shows.
                val barView = androidx.compose.ui.platform.LocalView.current
                val darkTheme = Hub.colors.dark
                SideEffect {
                    (barView.context as? android.app.Activity)?.window?.let { w ->
                        androidx.core.view.WindowCompat.getInsetsController(w, barView).run { isAppearanceLightStatusBars = !darkTheme && !marquee; isAppearanceLightNavigationBars = !darkTheme && !marquee }
                    }
                }
                SyncStatusBar(sync, Modifier.align(Alignment.TopCenter))
                FocusUndoBar(focus, Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(start = Hub.ScreenPadding, end = Hub.ScreenPadding, bottom = 96.dp))
                // Floating capsule; pages scroll underneath it.
                val onTab: (String) -> Unit = { tab -> if (tab == selected && !settings && !inbox && loginPrompt == null) reselect(tab) else go(tab) }
                // College's own bar folds to icons while reading down and opens again on the way up.
                var navCompact by remember { mutableStateOf(false) }
                LaunchedEffect(Unit) {
                    var mark = 0
                    snapshotFlow { scrolls.getValue("college").value }.collect { v ->
                        if (v < 60) { navCompact = false; mark = v }
                        else if (v > mark + 60) { navCompact = true; mark = v }
                        else if (v < mark - 60) { navCompact = false; mark = v }
                    }
                }
                androidx.compose.animation.Crossfade(marquee, Modifier.align(Alignment.BottomCenter), tween(220), label = "nav") { own ->
                    if (own) MarqueeNavBar(navItems, selected, navCompact, onTab)
                    else HubBottomBar(navItems, if (settings || inbox || loginPrompt != null) null else selected, onTab)
                }
            }
        }
    }
}

/** One scrollable page; each pager page keeps its own scroll position. */
@Composable private fun PageColumn(scroll: androidx.compose.foundation.ScrollState, content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxSize().verticalScroll(scroll).statusBarsPadding().navigationBarsPadding().padding(horizontal = Hub.ScreenPadding).padding(top = 12.dp, bottom = 112.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp), content = content)
}

/** College sub-pages push in from the right and slide back on return. */
private fun subPageTransition(forward: Boolean): ContentTransform {
    val dir = if (forward) 1 else -1
    return (fadeIn(tween(200, 40)) + slideInHorizontally(tween(260, easing = FastOutSlowInEasing)) { it / 6 * dir }) togetherWith
        (fadeOut(tween(120)) + slideOutHorizontally(tween(260, easing = FastOutSlowInEasing)) { -it / 10 * dir })
}

@Composable private fun Header(app: PersonalHubApplication, title: String, subtitle: String, onInbox: () -> Unit, onSettings: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.displayMedium, color = Hub.colors.ink)
            Text(subtitle, style = MaterialTheme.typography.bodyLarge, color = Hub.colors.inkSoft)
        }
        BellButton(app, onInbox)
        Spacer(Modifier.width(10.dp))
        HubIconButton(HubIcons.Settings, "Settings", onSettings)
    }
}

private val TrainNavSaver = androidx.compose.runtime.saveable.listSaver<dev.personalhub.feature.training.TrainNav, String?>(
    save = { listOf(it.page.name, it.arg, it.pickFor?.name) },
    restore = { dev.personalhub.feature.training.TrainNav(dev.personalhub.feature.training.TrainPage.valueOf(it[0]!!), it[1], it[2]?.let(dev.personalhub.feature.training.TrainPage::valueOf)) })

@Composable private fun TodayScreen(app: PersonalHubApplication, focus: FocusViewModel, college: CollegeViewModel, training: dev.personalhub.feature.training.TrainingViewModel, usage: UsageViewModel, onSettings: () -> Unit, onInbox: () -> Unit,
    openCollege: (CollegePage) -> Unit, openFocus: (Int) -> Unit, openTrain: (dev.personalhub.feature.training.TrainNav) -> Unit) {
    val now = LocalTime.now()
    val greeting = when (now.hour) { in 5..11 -> "Good morning ☀️"; in 12..16 -> "Good afternoon 🌤️"; in 17..20 -> "Good evening 🌆"; else -> "Good night 🌙" }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Pill(AppTime().today().format(DateTimeFormatter.ofPattern("EEEE, d MMMM")).uppercase(), Hub.colors.lime)
        Spacer(Modifier.weight(1f))
        BellButton(app, onInbox)
        Spacer(Modifier.width(10.dp))
        HubIconButton(HubIcons.Settings, "Settings", onSettings)
    }
    androidx.compose.foundation.text.BasicText(greeting, style = MaterialTheme.typography.displayLarge.copy(color = Hub.colors.ink), maxLines = 1, softWrap = false,
        autoSize = androidx.compose.foundation.text.TextAutoSize.StepBased(minFontSize = 20.sp, maxFontSize = MaterialTheme.typography.displayLarge.fontSize))
    SunLine()
    Text("Here's your day at a glance ✨", style = MaterialTheme.typography.bodyLarge, color = Hub.colors.inkSoft)
    TodayGlance(app, focus, college, usage, openCollege = { openCollege(CollegePage.OVERVIEW) }, openTasks = { openFocus(0) },
        openUsage = { openFocus(4) }, openSettings = onSettings)
    val context = LocalContext.current
    val fact = remember { FunFacts.random(context) }
    CollegeTodayCards(college, openCollege, fact)
    FocusTodayCard(focus) { openFocus(0) }
    HabitsTodayCard(focus) { openFocus(1) }
    ScreenTimeCard(usage) { openFocus(4) }
    MoodQuickCard(focus) { openFocus(2) }
    val t by training.state.collectAsStateWithLifecycle()
    val active = t.active
    val week = t.finished.count { dev.personalhub.training.api.inRange(it, java.time.LocalDate.now().minusDays(6), java.time.LocalDate.now(), java.time.ZoneId.systemDefault()) }
    HubCard(if (active != null) "🔥 Workout in progress" else "🏋️ Training", color = if (active != null) Hub.colors.lime else Hub.colors.surface,
        trailing = { Pill("$week this week", Hub.colors.mint) },
        onClick = { openTrain(dev.personalhub.feature.training.TrainNav(if (active != null) dev.personalhub.feature.training.TrainPage.WORKOUT else dev.personalhub.feature.training.TrainPage.OVERVIEW)) }) {
        Text(active?.let { "${it.name} — tap to resume." } ?: t.finished.firstOrNull()?.let { "Last: ${it.name}, ${it.startedAt.atZone(java.time.ZoneId.systemDefault()).toLocalDate().format(DateTimeFormatter.ofPattern("EEE d MMM"))}." }
            ?: "No workouts yet. Build a routine in Train.", style = MaterialTheme.typography.bodyLarge, color = if (active != null) Hub.colors.onAccent else Hub.colors.inkSoft)
    }
}


/** Daily step goal (fills the Today ring) and stride length (turns steps into distance walked). */
@Composable private fun StepSettingsCard(app: PersonalHubApplication) {
    val scope = rememberCoroutineScope()
    val goal by app.settings.stepGoal.collectAsStateWithLifecycle(SettingsStore.DEFAULT_STEP_GOAL)
    val stride by app.settings.strideCm.collectAsStateWithLifecycle(SettingsStore.DEFAULT_STRIDE_CM)
    var goalText by remember(goal) { mutableStateOf(goal.toString()) }
    var strideText by remember(stride) { mutableStateOf(stride.toString()) }
    HubCard("👟 Steps") {
        HubField(goalText, { v -> goalText = v.filter(Char::isDigit).take(6); goalText.toIntOrNull()?.takeIf { it in 100..100_000 }?.let { scope.launch { app.settings.stepGoal(it) } } },
            "Daily step goal", placeholder = "8000", number = true, committed = goalText == goal.toString())
        HubField(strideText, { v -> strideText = v.filter(Char::isDigit).take(3); strideText.toIntOrNull()?.takeIf { it in 30..150 }?.let { scope.launch { app.settings.strideCm(it) } } },
            "Stride length (cm)", placeholder = "75", number = true, committed = strideText == stride.toString())
        Text("Steps come from the phone's step counter and stay on this device. Distance = steps × stride (about 0.41 × your height).",
            style = MaterialTheme.typography.bodySmall, color = Hub.colors.inkSoft)
    }
}

/** Session unlock state for the Focus lock; observable so the page re-composes on unlock. */
object FocusLock {
    var unlocked by mutableStateOf(false); private set
    fun unlock() { unlocked = true }
    fun lock() { unlocked = false }
}

@Composable private fun FocusLockedCard(onUnlock: () -> Unit) {
    EmptyState("Focus is locked", "Tasks, habits and mood are protected. Unlock with your fingerprint or screen-lock PIN.") {
        HubButton("Unlock", onUnlock, Modifier.fillMaxWidth(), icon = HubIcons.Lock)
    }
}

@Composable private fun SettingsScreen(app: PersonalHubApplication, theme: String, google: GoogleTasksControls, onVtopLogin: () -> Unit, close: () -> Unit) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    var page by rememberSaveable { mutableStateOf("main") }
    if (page == "notifications") { BackHandler { page = "main" }; NotificationSettings(app) { page = "main" }; return }
    ScreenTitle("Settings", onBack = close, back = HubIcons.Back)
    val lock by app.settings.focusLock.collectAsStateWithLifecycle(false)
    HubCard("Privacy lock") {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Lock Focus with fingerprint / screen lock", style = MaterialTheme.typography.bodyLarge, color = Hub.colors.ink, modifier = Modifier.weight(1f))
            HubCheck(lock, { on -> scope.launch { app.settings.focusLock(on); if (on) FocusLock.lock() } }, "Lock Focus", check = HubIcons.Check)
        }
    }
    HubSurface(Modifier.fillMaxWidth(), onClick = { page = "notifications" }, onClickLabel = "Open notification settings") {
        Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            androidx.compose.material3.Icon(HubIcons.Bell, null, tint = Hub.colors.ink)
            Column(Modifier.weight(1f)) {
                Text("Notifications", style = MaterialTheme.typography.titleLarge, color = Hub.colors.ink)
                Text("Next class, new marks, rest timer, tasks, habits", style = MaterialTheme.typography.bodySmall, color = Hub.colors.inkSoft)
            }
            androidx.compose.material3.Icon(HubIcons.Arrow, null, tint = Hub.colors.ink)
        }
    }
    StepSettingsCard(app)
    VtopLoginCard(app.vtopAccount, onVtopLogin)
    GoogleTasksSettingsCard(google)
    UpdatesCard(app)
    HubCard("Appearance") {
        val modes = listOf("light", "dark", "system")
        ChoiceCells(listOf("Light", "Dark", "System"), modes.indexOf(theme).takeIf { it >= 0 }, { scope.launch { app.settings.theme(modes[it]) } }, description = "Theme")
    }
    dev.personalhub.app.backup.BackupCard(app)
    HubCard("Your data stays here", color = Hub.colors.mint) {
        Text("No account, ads, analytics or remote AI. College data is read from the official portal only when you sync, and saved on this device. Android cloud backup is disabled; use Backup above for local JSON copies.",
            style = MaterialTheme.typography.bodyLarge, color = Hub.colors.onAccent)
    }
    StatusCard(DataStatus.CONTENT, "Screen-time tracking", "Managed in Focus → Usage: opt-in accessibility tracking, limits and night cut-off.")
    if (BuildConfig.DEMO) HubButton("Load sample college data (demo)", { app.scope.launch { app.college.save(DemoData.college(java.time.Instant.now())) } }, tone = ButtonTone.Mint)
    if (BuildConfig.DEMO) HubButton("Load sample workouts (demo)", { app.scope.launch { DemoData.training(java.time.Instant.now()).let { (r, ws) -> app.training.saveRoutine(r); ws.forEach { app.training.saveFinished(it) } } } }, tone = ButtonTone.Mint)
    if (BuildConfig.DEBUG) {
        var calib by remember { mutableStateOf(dev.personalhub.monitoring.Calibration.enabled) }
        HubButton(if (calib) "Layout calibration log: ON (debug)" else "Layout calibration log: off (debug)", {
            calib = !calib; dev.personalhub.monitoring.Calibration.enabled = calib }, tone = if (calib) ButtonTone.Mint else ButtonTone.Plain, compact = true)
    }
    if (BuildConfig.DEBUG) HubButton("Device probes (debug)", { context.startActivity(Intent().setClassName(context, "dev.personalhub.app.ProbeActivity")) }, tone = ButtonTone.Plain)
    Text("HUB ${BuildConfig.VERSION_NAME} · ${if (BuildConfig.DEMO) "Demo" else "Connected"} · Fonts: Archivo Black & Space Grotesk (SIL OFL 1.1)",
        style = MaterialTheme.typography.bodySmall, color = Hub.colors.inkSoft)
}
