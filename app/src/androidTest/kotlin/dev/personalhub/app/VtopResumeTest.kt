package dev.personalhub.app

import android.graphics.Bitmap
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.test.core.app.ActivityScenario
import dev.personalhub.vtop.PortalPolicy
import dev.personalhub.vtop.RememberedLogin
import dev.personalhub.vtop.VtopSyncView
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test

class VtopResumeTest {
    @Test fun activeSessionSyncsBehindTheNativeScreen() = exercise(true)
    @Test fun expiredSessionShowsThePortalLogin() = exercise(false)
    @Test fun freshLoginWithRememberedCredentialsStartsSync() = exercise(true, remembered = true)
    @Test fun freshLoginWithChallengeWaitsForTheOwner() = exercise(false, remembered = true)

    private fun exercise(active: Boolean, remembered: Boolean = false) {
        assumeTrue(BuildConfig.DEMO)
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            val complete = CountDownLatch(1)
            lateinit var portal: VtopSyncView
            var signedIn = false
            val studentEntry = AtomicBoolean(remembered && active)
            scenario.onActivity { host ->
                portal = VtopSyncView(host) {}
                if (remembered) {
                    portal.rememberedLogin = RememberedLogin(host).apply { save("tester", "synthetic") }
                }
                val client = portal.webViewClient
                portal.webViewClient = object : WebViewClient() {
                    override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse {
                        val html = if (request.url.path == "/vtop/login" && studentEntry.getAndSet(false)) {
                            "<form id='stdForm'><input name='role' value='student'></form>"
                        } else if (remembered) """
                            <form id="vtopLoginForm" onsubmit="event.preventDefault(); if (this.username.value==='tester' &amp;&amp; this.pass.value==='synthetic') this.outerHTML='&lt;input id=authorizedIDX value=tester&gt;'">
                              <input name=username><input name=pass type=password>
                              ${if (active) "" else "<input name=captcha required>"}
                              <button type=submit>Sign in</button>
                            </form>
                        """.trimIndent() else if (active) "<input id='authorizedIDX' value='synthetic'>"
                            else "<input type='password'>"
                        return WebResourceResponse("text/html", "UTF-8", html.byteInputStream())
                    }
                    override fun onPageStarted(view: WebView, url: String, favicon: Bitmap?) =
                        client.onPageStarted(view, url, favicon)
                    override fun onPageFinished(view: WebView, url: String) = client.onPageFinished(view, url)
                }
                host.addContentView(portal, ViewGroup.LayoutParams(400, 400))
                portal.onSignedIn = { signedIn = true; complete.countDown() }
                portal.onNeedsSignIn = { complete.countDown() }
                val session = if (remembered) "JSESSIONID=; Max-Age=0" else "JSESSIONID=synthetic"
                CookieManager.getInstance().setCookie(PortalPolicy.content, "$session; Path=/vtop; Secure") {
                    portal.openPortal()
                    portal.watchSignIn()
                }
            }
            try {
                assertTrue(complete.await(15, TimeUnit.SECONDS))
                scenario.onActivity {
                    assertEquals(if (remembered) PortalPolicy.landing + "login" else PortalPolicy.content, portal.url)
                    assertEquals(active, signedIn)
                    assertEquals(if (active) View.INVISIBLE else View.VISIBLE, portal.visibility)
                    // A challenge means nothing was submitted, so the saved login stays enabled.
                    if (remembered) assertEquals(true, portal.rememberedLogin?.enabled)
                    assertEquals(remembered && !active, portal.challenged)
                }
            } finally {
                scenario.onActivity {
                    portal.rememberedLogin?.clear()
                    CookieManager.getInstance().setCookie(PortalPolicy.content, "JSESSIONID=; Path=/vtop; Max-Age=0; Secure")
                    (portal.parent as ViewGroup).removeView(portal)
                    portal.release()
                }
            }
        }
    }
}
