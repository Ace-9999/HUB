package dev.personalhub.vtop

import org.json.JSONObject

internal object PortalSignIn {
    // Follow the public student-entry form once if /login first serves the role picker.
    const val OPEN_STUDENT_LOGIN = """
        (() => {
          if (location.origin !== 'https://vtopcc.vit.ac.in') return false;
          const form = document.getElementById('stdForm');
          if (!form || form.querySelector('input[type=password]')) return false;
          fetch('/vtop/prelogin/setup', {
            method: 'POST', credentials: 'same-origin', mode: 'same-origin',
            body: new URLSearchParams(new FormData(form))
          }).then(r => { if (r.ok) location.assign('/vtop/login'); }).catch(() => {});
          return true;
        })()
    """
    // Use only the official page's own form and submit control, including its validation and challenges.
    fun fill(username: String, password: String) = """
        (() => {
          if (window !== window.top || location.origin !== 'https://vtopcc.vit.ac.in' ||
              !location.pathname.startsWith('/vtop/')) return 'manual';
          const form = document.getElementById('vtopLoginForm');
          if (!form || new URL(form.action, location.href).origin !== location.origin) return 'manual';
          const pass = form.querySelector('input[type=password]');
          const user = form.querySelector('input[name=username],input#username');
          const submit = form.querySelector('button[type=submit],input[type=submit],button#submitBtn,button:not([type])');
          if (!user || !pass || (submit && submit.hasAttribute('formaction') &&
              new URL(submit.formAction, location.href).origin !== location.origin)) return 'manual';
          user.value = ${JSONObject.quote(username)};
          pass.value = ${JSONObject.quote(password)};
          for (const field of [user, pass]) {
            field.dispatchEvent(new Event('input', {bubbles:true}));
            field.dispatchEvent(new Event('change', {bubbles:true}));
          }
          const challenge = form.querySelector('input[name*=captcha i]:not([type=hidden]),iframe[src*=recaptcha],.g-recaptcha');
          if (!submit || (challenge && challenge.getClientRects().length && challenge.dataset.size !== 'invisible') ||
              !form.checkValidity() || submit.disabled) return 'challenge';
          submit.click();
          return 'submitted';
        })()
    """.trimIndent()
}
