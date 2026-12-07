package dev.personalhub.app

import android.content.Intent
import android.os.Bundle
import android.view.ViewGroup
import android.view.WindowManager
import android.webkit.CookieManager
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
import dev.personalhub.design.*
import dev.personalhub.vtop.VtopSyncView

/*
 * Manual fallback (I04-T1): the owner signs in on the official VTOP page, e.g. when it shows a captcha. The app never
 * reads what is typed here. Once the portal session is authenticated this screen closes and returns the sync request
 * to MainActivity, which continues the sync in the background. Native host keeps the WebView outside Compose (I02 paint fix).
 */
class CollegeConnectActivity : ComponentActivity() {
    private lateinit var portal: VtopSyncView
    private val status = mutableStateOf("Opening the official portal…")
    private val failed = mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE) // owner login is never captured
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; fitsSystemWindows = true }
        val header = ComposeView(this).apply { setContent { PersonalHubTheme("light") { Header() } } }
        root.addView(header, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        portal = VtopSyncView(this) { status.value = it }
        portal.visibility = android.view.View.INVISIBLE
        portal.onNeedsSignIn = { failed.value = false }
        portal.onConnectionError = { message -> status.value = message; failed.value = true }
        portal.onSignedIn = {
            CookieManager.getInstance().flush()
            setResult(RESULT_OK, Intent().putExtras(intent))
            finish()
        }
        root.addView(portal, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        setContentView(root)
        portal.post { open() }
    }

    private fun open() { failed.value = false; portal.openPortal(); portal.watchSignIn() }

    @Composable private fun Header() {
        val c = Hub.colors
        Column(Modifier.fillMaxWidth().background(c.canvas).padding(horizontal = 16.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                HubIconButton(HubIcons.Close, "Close", ::finish)
                Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                    Text("Sign in to VTOP", style = MaterialTheme.typography.headlineMedium, color = c.ink)
                    Text("Official portal · vtopcc.vit.ac.in", style = MaterialTheme.typography.bodySmall, color = c.inkSoft)
                }
                if (failed.value) Pill("Stopped", c.peach) else Pill("Sign in", c.lime)
            }
            Text(status.value, style = MaterialTheme.typography.bodyMedium, color = c.ink)
            if (failed.value) HubButton("Try again", ::open, tone = ButtonTone.Plain, icon = HubIcons.Sync, compact = true)
            HubDivider()
        }
    }

    override fun onDestroy() {
        (portal.parent as? ViewGroup)?.removeView(portal)
        portal.release()
        super.onDestroy()
    }
}
