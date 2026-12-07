package dev.personalhub.app

import android.os.Bundle
import android.app.AlertDialog
import android.text.InputType
import android.widget.EditText
import android.util.Log
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.LinearLayout
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.unit.dp
import dev.personalhub.college.api.ImportState
import dev.personalhub.design.*
import dev.personalhub.vtop.SyncMode
import dev.personalhub.vtop.RememberedLogin
import dev.personalhub.vtop.SyncOutcome
import dev.personalhub.vtop.VtopDiagnostics
import dev.personalhub.vtop.VtopSyncView
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.first

/*
 * Owner-operated VTOP sign-in and sync (I04-T1/T2). The owner types credentials and solves captchas inside the
 * official page; the app only reads bounded table text after sign-in and saves typed rows locally.
 * Native host keeps the WebView outside Compose (I02 paint fix); the header is Compose.
 */
class CollegeConnectActivity : ComponentActivity() {
    private lateinit var portal: VtopSyncView
    private val login by lazy { RememberedLogin(this) }
    private var hasSavedLogin by mutableStateOf(false)
    private val status = mutableStateOf("Opening the official portal…")
    private val phase = mutableStateOf(Phase.CHECKING)
    private val result = mutableStateOf<List<String>>(emptyList())
    @Volatile private var semesterNames: List<dev.personalhub.college.api.Semester> = emptyList()
    private enum class Phase { CHECKING, SIGN_IN, SYNCING, DONE, FAILED }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE) // owner login is never captured
        val app = application as PersonalHubApplication
        val semester = intent.getStringExtra(SEMESTER)
        app.scope.launch { semesterNames = runCatching { app.college.snapshots.first().semesters }.getOrDefault(emptyList()) }
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; fitsSystemWindows = true }
        val header = ComposeView(this).apply { setContent { PersonalHubTheme("light") { Header(::finish, ::retry) } } }
        root.addView(header, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        portal = VtopSyncView(this) { status.value = it }
        // Enable the new authentication path for owner verification on a connected debug build.
        if (BuildConfig.DEBUG && !BuildConfig.DEMO) {
            portal.rememberedLogin = login
            hasSavedLogin = login.stored
        }
        portal.visibility = android.view.View.INVISIBLE
        portal.onNeedsSignIn = { phase.value = Phase.SIGN_IN }
        portal.onConnectionError = { message -> status.value = message; phase.value = Phase.FAILED }
        portal.onSignedIn = { startSync(app, semester) }
        root.addView(portal, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        setContentView(root)
        portal.post { portal.openPortal(); portal.watchSignIn() }
    }

    private fun startSync(app: PersonalHubApplication, semester: String?) {
        if (phase.value == Phase.SYNCING) return
        phase.value = Phase.SYNCING
        val mode = runCatching { SyncMode.valueOf(intent.getStringExtra(MODE) ?: "ALL") }.getOrDefault(SyncMode.ALL)
        portal.sync(semester, intent.getBooleanExtra(FULL, true), mode, semesterNames) { outcome ->
            when (outcome) {
                is SyncOutcome.Marks -> app.scope.launch {
                    val before = runCatching { app.college.snapshots.first() }.getOrNull()
                    runCatching { app.college.saveMarks(outcome.semester, outcome.marks, java.time.Instant.now()) }.onSuccess {
                        before?.let { b -> runCatching { CollegeNotices.afterMarksSync(app, b, outcome.semester, outcome.marks) } }
                        result.value = listOf("Marks: ${outcome.status.detail}")
                        status.value = "Saved marks for ${outcome.semester.name}."
                        phase.value = Phase.DONE
                    }.onFailure { status.value = "Couldn't save on this device. Previously saved marks are unchanged."; phase.value = Phase.FAILED }
                }
                is SyncOutcome.Biometric -> app.scope.launch {
                    runCatching { app.college.saveBiometric(outcome.log) }.onSuccess {
                        val log = outcome.log
                        result.value = listOf(log.note ?: "Biometric: ${log.rows.size} entries")
                        status.value = if (log.note == null) "Saved Biometric Info." else "Biometric Info checked."
                        phase.value = if (log.note == null) Phase.DONE else Phase.FAILED
                    }.onFailure { status.value = "Couldn't save on this device."; phase.value = Phase.FAILED }
                }
                is SyncOutcome.Success -> app.scope.launch {
                    val before = runCatching { app.college.snapshots.first() }.getOrNull()
                    runCatching { app.college.save(outcome.import) }.onSuccess {
                        before?.let { b -> runCatching { CollegeNotices.afterSync(app, b, outcome.import) } }
                        runCatching { CollegeNotices.scheduleClassAlert(app) }
                        val s = outcome.import
                        result.value = s.statuses.map { "${it.dataset.label}: ${it.detail}" }
                        status.value = "Saved ${s.semester.name}."
                        phase.value = if (s.statuses.any { it.state == ImportState.OK }) Phase.DONE else Phase.FAILED
                        if (BuildConfig.DEBUG) Log.i(TAG, "sync statuses: " + s.statuses.joinToString { "${it.dataset}=${it.state}/${it.rows}" } + " meetings=${s.meetings.size} cgpaFound=${s.summary?.cgpa != null}")
                    }.onFailure { status.value = "Couldn't save on this device. Previously saved data is unchanged."; phase.value = Phase.FAILED }
                }
                is SyncOutcome.Failure -> { status.value = outcome.reason; phase.value = Phase.FAILED }
            }
            if (BuildConfig.DEBUG) VtopDiagnostics.last?.chunked(900)?.forEachIndexed { i, part -> Log.i(TAG, "structure[$i]: $part") }
        }
    }

    private fun retry() {
        result.value = emptyList()
        phase.value = Phase.CHECKING
        portal.openPortal(); portal.watchSignIn()
    }

    private fun rememberLogin() {
        val username = EditText(this).apply {
            hint = "VTOP username"
            setSingleLine()
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        }
        val password = EditText(this).apply {
            hint = "VTOP password"
            setSingleLine()
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        }
        val fields = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            importantForAutofill = android.view.View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS
            addView(username)
            addView(password)
        }
        val dialog = AlertDialog.Builder(this)
            .setTitle("Remember VTOP login on this device?")
            .setMessage("Use these credentials when VTOP expires your session. Disconnecting removes them.")
            .setView(fields).setNegativeButton("Cancel", null).setPositiveButton("Save and sign in", null).create()
        dialog.window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        dialog.setOnDismissListener { username.text.clear(); password.text.clear() }
        dialog.show()
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            if (username.text.isBlank() || password.text.isEmpty()) return@setOnClickListener
            runCatching { login.save(username.text.toString().trim(), password.text.toString()) }
                .onSuccess { hasSavedLogin = true; dialog.dismiss(); retry() }
                .onFailure { password.error = "Could not save securely. You can still use the portal." }
        }
    }

    @Composable private fun Header(close: () -> Unit, retry: () -> Unit) {
        val c = Hub.colors
        Column(Modifier.fillMaxWidth().background(c.canvas).padding(horizontal = 16.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                HubIconButton(HubIcons.Close, "Close", close)
                Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                    Text("Connect VTOP", style = MaterialTheme.typography.headlineMedium, color = c.ink)
                    Text("Official portal · vtopcc.vit.ac.in", style = MaterialTheme.typography.bodySmall, color = c.inkSoft)
                }
                when (phase.value) {
                    Phase.CHECKING -> Pill("Connecting", c.cyan)
                    Phase.SYNCING -> Pill("Syncing", c.cyan)
                    Phase.DONE -> Pill("Saved", c.mint)
                    Phase.FAILED -> Pill("Stopped", c.peach)
                    Phase.SIGN_IN -> Pill("Sign in", c.lime)
                }
            }
            Text(status.value, style = MaterialTheme.typography.bodyMedium, color = c.ink)
            if (BuildConfig.DEBUG && !BuildConfig.DEMO && phase.value in setOf(Phase.SIGN_IN, Phase.DONE, Phase.FAILED)) {
                HubButton(if (hasSavedLogin) "Update saved login" else "Remember VTOP login", ::rememberLogin, tone = ButtonTone.Plain)
                if (hasSavedLogin) HubButton("Forget saved login", {
                    login.clear()
                    hasSavedLogin = false
                }, tone = ButtonTone.Plain)
            }
            if (phase.value == Phase.DONE || phase.value == Phase.FAILED) {
                result.value.forEach { Text("• $it", style = MaterialTheme.typography.bodySmall, color = c.ink) }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (phase.value == Phase.DONE) HubButton("Done", close, Modifier.weight(1f), icon = HubIcons.Check)
                    HubButton("Try again", retry, tone = ButtonTone.Plain, icon = HubIcons.Sync, compact = phase.value == Phase.DONE)
                }
            }
            HubDivider()
        }
    }

    override fun onDestroy() {
        (portal.parent as? ViewGroup)?.removeView(portal)
        portal.release()
        super.onDestroy()
    }

    companion object { const val SEMESTER = "semester"; const val FULL = "full"; const val MODE = "mode"; private const val TAG = "PersonalHubSync" }
}
