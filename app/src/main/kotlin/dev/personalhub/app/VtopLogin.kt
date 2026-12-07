package dev.personalhub.app

import android.view.WindowManager
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import dev.personalhub.design.*

/** Credentials page: shown when a sync needs a login and none is saved, or from Settings / a failed-login banner. */
@Composable fun VtopLoginScreen(prompt: LoginPrompt, account: VtopAccount, sync: CollegeSync) {
    SecureWindow()
    val c = Hub.colors
    var username by rememberSaveable { mutableStateOf(account.username.orEmpty()) }
    var password by remember { mutableStateOf("") } // never written to saved instance state
    var reveal by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val ready = username.isNotBlank() && password.isNotEmpty()
    val submit = {
        if (ready) {
            if (sync.saveLogin(username, password)) password = ""
            else error = "Couldn't store the login securely on this device. Try again, or sign in on the VTOP website."
        }
    }

    ScreenTitle("VTOP login", onBack = sync::closeLogin, back = HubIcons.Back)
    HubPanel(padding = 22.dp) {
        Pill("VTOP · CHENNAI", c.lime)
        Text(if (prompt.rejected) "Update your login" else "Sign in to sync", style = MaterialTheme.typography.displaySmall, color = c.ink)
        Text("Enter your VTOP username and password once. HUB signs in to the official portal for you whenever College syncs.",
            style = MaterialTheme.typography.bodyLarge, color = c.inkSoft)
    }
    if (prompt.rejected) HubPanel(color = c.peach, padding = 14.dp) {
        Text("VTOP didn't accept the saved login. Check your username and password — if you changed your VTOP password, enter the new one.",
            style = MaterialTheme.typography.bodyMedium, color = c.onAccent)
    }
    HubField(username, { username = it; error = null }, "Username", placeholder = "Your VTOP username",
        keyboard = KeyboardOptions(autoCorrectEnabled = false, keyboardType = KeyboardType.Ascii, imeAction = ImeAction.Next))
    HubField(password, { password = it; error = null }, "Password", placeholder = "Your VTOP password", secret = !reveal,
        keyboard = KeyboardOptions(autoCorrectEnabled = false, keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
        trailing = {
            Box(Modifier.size(40.dp).clickable(onClickLabel = if (reveal) "Hide password" else "Show password") { reveal = !reveal }, contentAlignment = Alignment.Center) {
                Icon(HubIcons.Eye, if (reveal) "Hide password" else "Show password", tint = c.ink, modifier = Modifier.size(22.dp).alpha(if (reveal) 1f else 0.45f))
            }
        })
    error?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = c.danger) }
    HubButton(if (prompt.request != null) "Save and sync" else "Save login", submit, Modifier.fillMaxWidth(), enabled = ready, icon = HubIcons.Lock)
    if (prompt.request != null) {
        HubButton("Sign in on the VTOP website instead", sync::portalFromLogin, Modifier.fillMaxWidth(), tone = ButtonTone.Plain, compact = true)
        Text("Use the website if VTOP asks for a captcha. HUB won't keep your password that way.", style = MaterialTheme.typography.bodySmall,
            color = c.inkSoft, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
    }
    HubCard("How HUB keeps it", color = c.mint) {
        listOf(
            "Encrypted with a key held in this phone's secure hardware.",
            "Sent only to vtopcc.vit.ac.in, never anywhere else.",
            "Left out of backups and hidden from screenshots.",
            "Forget it any time in Settings. Disconnecting College removes it too.",
        ).forEach { Text("• $it", style = MaterialTheme.typography.bodyMedium, color = c.onAccent) }
    }
}

/** Settings → VTOP login: status plus update / forget. */
@Composable fun VtopLoginCard(account: VtopAccount, onEdit: () -> Unit) {
    val c = Hub.colors
    var confirm by remember { mutableStateOf(false) }
    val state = account.state
    HubCard("VTOP login", trailing = {
        when (state) {
            VtopAccount.State.SAVED -> Pill("Saved", c.mint)
            VtopAccount.State.NEEDS_UPDATE -> Pill("Needs update", c.peach)
            VtopAccount.State.NONE -> Pill("Not saved", c.lavender)
        }
    }) {
        val who = account.username?.let { " for $it" }.orEmpty()
        Text(when (state) {
            VtopAccount.State.SAVED -> "Saved$who. College signs in to VTOP with it when you sync."
            VtopAccount.State.NEEDS_UPDATE -> "VTOP didn't accept the saved login$who. Update it to keep syncing."
            VtopAccount.State.NONE -> "Save your VTOP username and password so College syncs without opening the portal."
        }, style = MaterialTheme.typography.bodyMedium, color = c.inkSoft)
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            HubButton(if (state == VtopAccount.State.NONE) "Add login" else "Update login", { confirm = false; onEdit() }, Modifier.weight(1f),
                tone = if (state == VtopAccount.State.SAVED) ButtonTone.Plain else ButtonTone.Primary, icon = HubIcons.Lock, compact = true)
            if (state != VtopAccount.State.NONE) HubButton(if (confirm) "Confirm" else "Forget", {
                if (confirm) { account.forget(); confirm = false } else confirm = true
            }, tone = ButtonTone.Danger, compact = true)
        }
        if (confirm) Text("Removes the saved username and password from this phone. Your college data stays.",
            style = MaterialTheme.typography.bodySmall, color = c.danger)
    }
}

/** Keeps the credentials page out of screenshots and the recents preview while it is shown. */
@Composable private fun SecureWindow() {
    val window = androidx.activity.compose.LocalActivity.current?.window
    DisposableEffect(window) {
        window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        onDispose { window?.clearFlags(WindowManager.LayoutParams.FLAG_SECURE) }
    }
}
