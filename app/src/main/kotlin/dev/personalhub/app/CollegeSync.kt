package dev.personalhub.app

import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.lifecycle.lifecycleScope
import dev.personalhub.college.api.ImportState
import dev.personalhub.design.*
import dev.personalhub.vtop.PortalPolicy
import dev.personalhub.vtop.RememberedLogin
import dev.personalhub.vtop.SyncMode
import dev.personalhub.vtop.SyncOutcome
import dev.personalhub.vtop.VtopDiagnostics
import dev.personalhub.vtop.VtopSyncView
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlin.coroutines.resume

/** The device's saved VTOP login (COL-01/02), observable by Compose. Credentials stay in [RememberedLogin]. */
class VtopAccount(context: Context) {
    enum class State { NONE, SAVED, NEEDS_UPDATE }
    val login = RememberedLogin(context.applicationContext)
    var state by mutableStateOf(State.NONE); private set
    var username by mutableStateOf<String?>(null); private set
    init { refresh() }

    fun refresh() {
        state = when { !login.stored -> State.NONE; login.enabled -> State.SAVED; else -> State.NEEDS_UPDATE }
        username = if (login.stored) login.username() else null
    }
    fun save(username: String, password: String): Boolean = runCatching { login.save(username.trim(), password) }.isSuccess.also { refresh() }
    fun forget() { runCatching { login.clear() }; refresh() }
}

/** What to fetch; round-trips through the manual portal sign-in screen as intent extras. */
data class SyncRequest(val semester: String?, val full: Boolean = true, val mode: SyncMode = SyncMode.ALL) {
    fun into(intent: Intent): Intent = intent.putExtra(FULL, full).putExtra(MODE, mode.name).apply { semester?.let { putExtra(SEMESTER, it) } }
    companion object {
        private const val SEMESTER = "semester"; private const val FULL = "full"; private const val MODE = "mode"
        fun from(intent: Intent?) = SyncRequest(intent?.getStringExtra(SEMESTER), intent?.getBooleanExtra(FULL, true) ?: true,
            runCatching { SyncMode.valueOf(intent?.getStringExtra(MODE) ?: "") }.getOrDefault(SyncMode.ALL))
    }
}

enum class SyncFix(val label: String) { UPDATE_LOGIN("Update login"), PORTAL("Sign in on VTOP"), RETRY("Try again") }

sealed interface SyncUi {
    data object Idle : SyncUi
    data class Running(val message: String) : SyncUi
    data class Done(val message: String) : SyncUi
    data class Failed(val message: String, val request: SyncRequest, val fixes: List<SyncFix> = emptyList()) : SyncUi
}

/** Credentials page request: [request] runs once a login is saved; [rejected] = the saved login stopped working. */
data class LoginPrompt(val request: SyncRequest?, val rejected: Boolean)

/**
 * College sync without leaving the app: an invisible official-portal WebView hosted in MainActivity resumes the
 * session or signs in with the saved login, then reads and saves the data. Progress shows as [SyncStatusBar].
 * Sign-in problems surface as the credentials page (no saved login) or a banner with a fix.
 */
class CollegeSync(private val activity: MainActivity, private val app: PersonalHubApplication, private val signInOnPortal: (SyncRequest) -> Unit) {
    var ui by mutableStateOf<SyncUi>(SyncUi.Idle); private set
    var loginPrompt by mutableStateOf<LoginPrompt?>(null); private set
    private val main = Handler(Looper.getMainLooper())
    private var portal: VtopSyncView? = null
    private val account get() = app.vtopAccount

    fun request(request: SyncRequest) {
        if (ui is SyncUi.Running) return
        account.refresh()
        val session = PortalPolicy.hasSessionCookie(CookieManager.getInstance().getCookie(PortalPolicy.content))
        when {
            session || account.state == VtopAccount.State.SAVED -> start(request)
            account.state == VtopAccount.State.NONE -> { show(SyncUi.Idle); loginPrompt = LoginPrompt(request, rejected = false) }
            else -> rejected(request)
        }
    }

    fun fix(fix: SyncFix) {
        val failed = ui as? SyncUi.Failed ?: return
        show(SyncUi.Idle)
        when (fix) {
            SyncFix.UPDATE_LOGIN -> openLogin(failed.request)
            SyncFix.PORTAL -> signInOnPortal(failed.request)
            SyncFix.RETRY -> request(failed.request)
        }
    }

    fun dismiss() { if (ui !is SyncUi.Running) show(SyncUi.Idle) }

    fun openLogin(request: SyncRequest? = null) {
        account.refresh()
        loginPrompt = LoginPrompt(request, rejected = account.state == VtopAccount.State.NEEDS_UPDATE)
    }
    fun closeLogin() { loginPrompt = null }
    fun portalFromLogin() { val request = loginPrompt?.request ?: return; loginPrompt = null; signInOnPortal(request) }

    /** Saves the login; continues the sync that asked for it. False if the device couldn't store it securely. */
    fun saveLogin(username: String, password: String): Boolean {
        if (!account.save(username, password)) return false
        val next = loginPrompt?.request
        loginPrompt = null
        if ((ui as? SyncUi.Failed)?.fixes?.contains(SyncFix.UPDATE_LOGIN) == true) show(SyncUi.Idle)
        next?.let(::request)
        return true
    }

    private fun start(request: SyncRequest) {
        portal?.let(::close)
        show(SyncUi.Running("Connecting to VTOP…"))
        lateinit var view: VtopSyncView
        view = VtopSyncView(activity) { message -> if (portal === view && ui is SyncUi.Running) ui = SyncUi.Running(message) }
        view.rememberedLogin = account.login
        view.visibility = View.INVISIBLE
        view.isFocusable = false
        view.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        view.onSignedIn = {
            account.refresh()
            activity.lifecycleScope.launch {
                val names = runCatching { app.college.snapshots.first().semesters }.getOrDefault(emptyList())
                if (portal !== view) return@launch
                view.sync(request.semester, request.full, request.mode, names) { outcome ->
                    if (BuildConfig.DEBUG) VtopDiagnostics.last?.chunked(900)?.forEachIndexed { i, part -> Log.i(TAG, "structure[$i]: $part") }
                    if (request.mode == SyncMode.ALL && outcome is SyncOutcome.Success) syncAll(view, outcome, request)
                    else { close(view); save(outcome, request) }
                }
            }
        }
        view.onNeedsSignIn = {
            view.visibility = View.INVISIBLE // never shown here; problems are reported natively
            if (portal === view) needsSignIn(view, request)
        }
        view.onConnectionError = { message -> if (portal === view) { close(view); show(SyncUi.Failed(message, request, listOf(SyncFix.RETRY))) } }
        activity.addContentView(view, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        portal = view
        view.post { view.openPortal(); view.watchSignIn() }
    }

    private fun needsSignIn(view: VtopSyncView, request: SyncRequest) {
        val challenged = view.challenged
        close(view)
        account.refresh()
        when {
            challenged -> show(SyncUi.Failed("VTOP asked for a captcha. Sign in on the VTOP website once to continue.", request, listOf(SyncFix.PORTAL)))
            account.state == VtopAccount.State.NONE -> { show(SyncUi.Idle); loginPrompt = LoginPrompt(request, rejected = false) }
            account.state == VtopAccount.State.NEEDS_UPDATE -> rejected(request)
            else -> show(SyncUi.Failed("Couldn't reach the VTOP sign-in page.", request, listOf(SyncFix.RETRY, SyncFix.PORTAL)))
        }
    }

    private fun rejected(request: SyncRequest) =
        show(SyncUi.Failed("VTOP didn't accept your saved login. Update it to keep syncing.", request, listOf(SyncFix.UPDATE_LOGIN)))

    private fun save(outcome: SyncOutcome, request: SyncRequest) {
        when (outcome) {
            is SyncOutcome.Failure -> show(SyncUi.Failed(outcome.reason, request, listOf(SyncFix.RETRY)))
            is SyncOutcome.Marks -> app.scope.launch { show(saveMarks(outcome, request)) }
            is SyncOutcome.Biometric -> app.scope.launch { show(saveBiometric(outcome, request)) }
            is SyncOutcome.Success -> app.scope.launch { show(saveImport(outcome, request)) }
        }
    }

    /**
     * Sync now: after the main import, the same signed-in session also downloads the previous semester's marks and
     * Biometric Info, so one tap refreshes everything. An extra that fails leaves its saved data unchanged and is
     * named in the finished message; it never undoes the main import.
     */
    private fun syncAll(view: VtopSyncView, main: SyncOutcome.Success, request: SyncRequest) = app.scope.launch {
        val result = saveImport(main, request)
        if (result is SyncUi.Failed) { close(view); show(result); return@launch }
        val import = main.import
        val missed = mutableListOf<String>()
        dev.personalhub.college.api.previousSemester(import.semesters, import.semester)?.let { prev ->
            when (val m = extra(view, prev.id, SyncMode.MARKS, import.semesters)) {
                is SyncOutcome.Marks -> if (saveMarks(m, request) is SyncUi.Failed) missed += "${prev.name} marks"
                else -> missed += "${prev.name} marks"
            }
        }
        when (val b = extra(view, null, SyncMode.BIOMETRIC, import.semesters)) {
            // An unrecognised page comes back as an empty log with a note: keep the saved log instead of wiping it.
            is SyncOutcome.Biometric -> if (b.log.note != null || saveBiometric(b, request) is SyncUi.Failed) missed += "Biometric"
            else -> missed += "Biometric"
        }
        close(view)
        val failed = import.statuses.filter { it.state == ImportState.FAILED }.map { it.dataset.label } + missed
        show(if (missed.isEmpty()) result else SyncUi.Done("Synced ${import.semester.name} · ${failed.joinToString()} didn't load"))
    }

    /** Runs one more portal read in the already signed-in view; null if the view went away or the portal never answered. */
    private suspend fun extra(view: VtopSyncView, semester: String?, mode: SyncMode, names: List<dev.personalhub.college.api.Semester>): SyncOutcome? =
        kotlinx.coroutines.withTimeoutOrNull(320_000) {
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) {
                if (portal !== view) return@withContext null
                kotlinx.coroutines.suspendCancellableCoroutine { cont ->
                    view.sync(semester, false, mode, names) { outcome -> if (cont.isActive) cont.resume(outcome) }
                }
            }
        }

    private suspend fun saveMarks(outcome: SyncOutcome.Marks, request: SyncRequest): SyncUi {
        val before = runCatching { app.college.snapshots.first() }.getOrNull()
        return runCatching { app.college.saveMarks(outcome.semester, outcome.marks, java.time.Instant.now()) }.fold({
            before?.let { b -> runCatching { CollegeNotices.afterMarksSync(app, b, outcome.semester, outcome.marks) } }
            SyncUi.Done("Marks updated · ${outcome.semester.name}")
        }, { SyncUi.Failed("Couldn't save on this device. Previously saved marks are unchanged.", request, listOf(SyncFix.RETRY)) })
    }

    private suspend fun saveBiometric(outcome: SyncOutcome.Biometric, request: SyncRequest): SyncUi =
        runCatching { app.college.saveBiometric(outcome.log) }.fold({
            val note = outcome.log.note
            if (note == null) SyncUi.Done("Biometric updated · ${outcome.log.rows.size} entries") else SyncUi.Failed(note, request)
        }, { SyncUi.Failed("Couldn't save on this device.", request, listOf(SyncFix.RETRY)) })

    private suspend fun saveImport(outcome: SyncOutcome.Success, request: SyncRequest): SyncUi {
        val retry = listOf(SyncFix.RETRY)
        val before = runCatching { app.college.snapshots.first() }.getOrNull()
        return runCatching { app.college.save(outcome.import) }.fold({
            before?.let { b -> runCatching { CollegeNotices.afterSync(app, b, outcome.import) } }
            runCatching { CollegeNotices.scheduleClassAlert(app) }
            val s = outcome.import
            val failed = s.statuses.filter { it.state == ImportState.FAILED }.map { it.dataset.label }
            if (BuildConfig.DEBUG) Log.i(TAG, "sync statuses: " + s.statuses.joinToString { "${it.dataset}=${it.state}/${it.rows}" } + " meetings=${s.meetings.size} cgpaFound=${s.summary?.cgpa != null}")
            when {
                s.statuses.none { it.state == ImportState.OK } -> SyncUi.Failed("Nothing new could be read for ${s.semester.name}.", request, retry)
                failed.isEmpty() -> SyncUi.Done("College synced · ${s.semester.name}")
                else -> SyncUi.Done("Synced ${s.semester.name} · ${failed.joinToString()} didn't load")
            }
        }, { SyncUi.Failed("Couldn't save on this device. Previously saved data is unchanged.", request, retry) })
    }

    /** Thread-safe state change; a finished sync clears itself after a few seconds. */
    private fun show(next: SyncUi) {
        val apply = Runnable {
            ui = next
            if (next is SyncUi.Done) main.postDelayed({ if (ui === next) ui = SyncUi.Idle }, 4_000)
        }
        if (Looper.myLooper() == Looper.getMainLooper()) apply.run() else main.post(apply)
    }

    private fun close(view: VtopSyncView) {
        if (portal === view) portal = null
        // Deferred: the view may still be inside its own callback.
        main.post { (view.parent as? ViewGroup)?.removeView(view); view.release() }
    }

    fun dispose() {
        portal?.let { (it.parent as? ViewGroup)?.removeView(it); it.release() }
        portal = null
        main.removeCallbacksAndMessages(null)
    }

    private companion object { const val TAG = "PersonalHubSync" }
}

/** Thin progress line across the top of the app, with a small status capsule; failures offer their fix. */
@Composable fun SyncStatusBar(sync: CollegeSync, modifier: Modifier = Modifier) {
    val ui = sync.ui
    var last by remember { mutableStateOf<SyncUi>(SyncUi.Idle) }
    if (ui !is SyncUi.Idle) last = ui
    var collapsed by remember { mutableStateOf(false) }
    LaunchedEffect(ui::class) { if (ui !is SyncUi.Running) collapsed = false }
    AnimatedVisibility(ui !is SyncUi.Idle, modifier, enter = fadeIn(tween(180)) + slideInVertically(tween(240)) { -it / 2 },
        exit = fadeOut(tween(220)) + slideOutVertically(tween(240)) { -it / 2 }) {
        val shown = last
        val c = Hub.colors
        val tone = when (shown) { is SyncUi.Done -> c.mint; is SyncUi.Failed -> c.peach; else -> c.lime }
        Column(Modifier.fillMaxWidth().statusBarsPadding()) {
            ProgressLine(shown is SyncUi.Running, tone)
            if (!collapsed) Box(Modifier.fillMaxWidth().padding(horizontal = Hub.ScreenPadding, vertical = 8.dp), contentAlignment = Alignment.TopCenter) {
                when (shown) {
                    is SyncUi.Failed -> HubPanel(color = c.surface, padding = 14.dp) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Dot(c.peach, 12.dp)
                            Column(Modifier.weight(1f)) {
                                Text("College sync stopped", style = MaterialTheme.typography.titleSmall, color = c.ink)
                                Text(shown.message, style = MaterialTheme.typography.bodySmall, color = c.inkSoft)
                            }
                            HubIconButton(HubIcons.Close, "Dismiss", sync::dismiss)
                        }
                        if (shown.fixes.isNotEmpty()) Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            shown.fixes.forEachIndexed { i, fix ->
                                HubButton(fix.label, { sync.fix(fix) }, Modifier.weight(1f), compact = true,
                                    tone = if (i == 0) ButtonTone.Primary else ButtonTone.Plain,
                                    icon = when (fix) { SyncFix.UPDATE_LOGIN -> HubIcons.Lock; SyncFix.RETRY -> HubIcons.Sync; SyncFix.PORTAL -> HubIcons.Arrow })
                            }
                        }
                    }
                    else -> HubSurface(radius = 50.dp, shadow = 3.dp, color = if (shown is SyncUi.Done) c.mint else c.surface,
                        onClick = { if (shown is SyncUi.Running) collapsed = true else sync.dismiss() }, onClickLabel = "Hide sync status") {
                        Row(Modifier.padding(horizontal = 14.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            val fg = if (shown is SyncUi.Done) c.onAccent else c.ink
                            if (shown is SyncUi.Running) SpinningIcon(fg) else Icon(HubIcons.Check, null, tint = fg, modifier = Modifier.size(18.dp))
                            Text(when (shown) { is SyncUi.Running -> shown.message; is SyncUi.Done -> shown.message; else -> "" },
                                style = MaterialTheme.typography.labelMedium, color = fg, maxLines = 1,
                                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        }
    }
}

@Composable private fun ProgressLine(running: Boolean, color: Color) {
    val c = Hub.colors
    val sweep = rememberInfiniteTransition(label = "sync").animateFloat(0f, 1f, infiniteRepeatable(tween(1_100, easing = FastOutSlowInEasing)), label = "sweep")
    Box(Modifier.fillMaxWidth().height(5.dp).clipToBounds().background(c.surface).drawBehind {
        if (running) {
            val w = size.width * 0.38f
            drawRect(color, Offset((size.width + w) * sweep.value - w, 0f), Size(w, size.height))
        } else drawRect(color)
        drawRect(c.outline, Offset(0f, size.height - 1.5.dp.toPx()), Size(size.width, 1.5.dp.toPx()))
    })
}

@Composable private fun SpinningIcon(tint: Color) {
    val turn = rememberInfiniteTransition(label = "spin").animateFloat(0f, -360f, infiniteRepeatable(tween(1_000, easing = LinearEasing)), label = "turn")
    Icon(HubIcons.Sync, null, tint = tint, modifier = Modifier.size(18.dp).rotate(turn.value))
}
