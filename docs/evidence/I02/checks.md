# I02 evidence ? 12 November 2026

PASS: `test assembleDemoDebug assembleConnectedDebug lintDemoDebug connectedDemoDebugAndroidTest`, API 29 emulator, exit 0, 34s.
PASS: nine JVM tests, including exact-origin spoofing/port/scheme rejection and probe opt-in/allowlist/browser redirect guards.
PASS: module boundaries.
PENDING: actual VTOP login/challenge/semester and validated academic read. Structural inspection does not pass that gate.
PENDING: accessibility permission/events/redirect/reopen/escape on phone, source class samples, battery.
No precision, duration, source connectivity or production blocking claim.
No schema change; revert probe checkpoint or close/disable probes.

Repair verification: opt-in `PublicPortalProbeTest` passed on API 29 emulator (17s)
and OnePlus API 36 (18s). It loads only the public portal and inspects structural
counts; never authenticates. Normal offline JVM/build/lint/Compose suite passed
after repair (22s). TLS remained verified. Public reachability passes; authenticated
dataset gate remains pending.

White-screen repair: callback-only checks did not verify painting. Initial actual
viewport 0/23552 ink samples; native host alone still failed. Official missing
intermediate independently verified against existing trusted roots; exact-domain
NSC and R36/R46 pins added (debug-only). No SSL-error proceed or hostname bypass.
Actual paint check passed on API 29 and physical API 36 (25s); final public visual
run passed (32s). Final JVM/APK/lint/Compose/Room regression passed (43s). Release
manifests exclude probes/config; boundary check passed. See ADR-004/provenance JSON.
Authenticated data gate remains pending.

## Repeat sign-in — 7 December 2026

The StudentCC foreground service reads encrypted credentials and attempts session
resume through the content page. Its helper can show a challenge to the owner.
[Foreground service](https://github.com/Salmanmalvasi/StudentCC/blob/main/app/src/main/java/com/salmanmalvasi/studentcc/services/VTOPService.java)

Passed module boundaries, JVM tests (including 28 VTOP tests in the debug suite),
connected debug and fast builds, demo debug build, and both debug lint tasks.
Four offline WebView tests passed on the emulator with intercepted synthetic pages:
active session, expired session without saved credentials, fresh login through the
student entry form with a device-encrypted password, and fresh login requiring a
challenge. No owner credentials were used.

Pending physical acceptance in the connected debug build: use Remember VTOP login,
let the portal session expire, then refresh and compare a fetched value with VTOP.
Check the challenge, forget and disconnect flows on the phone. The fast build only
enables session reuse until fresh sign-in has been verified on the live portal.

## Background sync and login page — 7 December 2026

Sync runs from MainActivity in an invisible portal view. A progress line and a
status message show at the top of the app. The saved VTOP login is now used in every
build because the owner reported that remembered sign-in works on the phone.
Without a saved login or a live session, a sign-in opens the Compose credentials
page, which is hidden from screenshots. When VTOP rejects the saved login, a banner
offers **Update login**. When VTOP shows a captcha, nothing is submitted, the saved
login stays enabled, and the banner offers **Sign in on VTOP**. That opens the
official page. After sign-in, the sync continues in the background. Settings has
the VTOP login card for adding, updating or forgetting the login.

PASS: JVM tests, connected debug, demo debug and connected fast builds, and both
debug lint tasks. On the API 29 emulator, 7 of 7 instrumented tests passed,
including the four synthetic VTOP sign-in tests. The captcha case now expects the
saved login to stay enabled and `challenged` to be true. The emulator checked the
credentials page, Settings card, progress line and failure banner, using synthetic
states only. No owner credentials were used.
PENDING (owner's phone): save a login on the page, sync with an expired session,
and confirm the top bar shows progress and then "College synced". Enter a wrong
password and confirm **Update login** appears. Then check captcha fallback, forget
and disconnect.
