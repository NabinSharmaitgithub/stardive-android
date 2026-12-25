# Security reel checklist — Stardive Android v1.3.5

Driven by the Cloudflare security-audit skill (guidance mode): only
real trust-boundary violations were treated as findings; checklist
items with no reachable boundary in this app are marked N/A with the
reason, not dressed up as vulnerabilities.

Stardive's boundaries: (1) other apps/web pages on the phone,
(2) screen content from arbitrary apps (prompt injection),
(3) the network (provider APIs, local model servers),
(4) anyone holding the unlocked phone / a sideloaded APK copy,
(5) Firebase Auth as the only backend. There is no web server, no
database of users, no payments, no admin panel, no file uploads.

## Reel 1 — bot probes & scanners (vikasbuildsapp)

| Probe | Verdict |
|---|---|
| `.env` files | **Fixed/hardened.** No `.env` in app/repo; `.gitignore` now blocks `.env*`, `*.pem`, `*.key`, credential/service-account JSON. Keys live only in Android Keystore (AES-GCM). |
| WordPress/CMS, script/backdoor paths | **N/A.** No web server/CMS; brain server is loopback-only, token-gated, fixed 4 routes, everything else 404. |
| git/CI metadata | **Already safe.** Public repo is intentional; workflows contain no secrets (signing via env/keystore.properties, both gitignored); release workflow unsigned without secrets. |
| Debug/server info | **Fixed.** Release now R8-minified; `allowBackup=false`; diagnostics/session log redact keys/passwords/tokens before storage or export. |
| Backups/config exposure | **Already safe.** `allowBackup=false`, no exported files, log export is user-initiated share of redacted JSONL (no path traversal — no file paths from input). |
| Cloud/SSH credentials | **Already safe.** None in APK/repo. `google-services.json` is public Firebase client config (not a secret); restrict its API key in Google Cloud Console (see server-side list). |
| Admin routes / don't use `/admin` | **N/A + gated.** No admin panel/route. Doctor/Settings/diagnostics sit behind the Firebase login gate; no client-side admin role exists to escalate. |
| Path traversal | **Already safe.** No user-controlled file paths; cursor assets are fixed names; log export has no filename input. |
| MobSF-style static scan | **Done manually:** no hardcoded keys, no debuggable release, exported components reviewed (launcher, accessibility + voice-interaction permission-bound, overlay not exported), cleartext now off except loopback via network security config, no WebView, no custom TrustManager/hostname verifier, redirects disabled on provider/catalog/Soniox HTTP. |
| OWASP ZAP / SafeLine WAF | **N/A.** No public HTTP surface to scan/WAF; the only listener is 127.0.0.1 brain server (token + rate limits added). |

## Reel 2 — 18 vibe-code vulnerabilities (mdimran.py)

| # | Issue | Verdict |
|---|---|---|
| 1 | Admin panel without login | **Already safe.** Settings/Doctor/keys behind Firebase login + email verification; Talk/assistant/brain/deep-link all pass the same gate. |
| 2 | IDOR (change user ID) | **N/A.** No user records/API; app only ever reads its own Firebase user. No Firestore. |
| 3 | API key exposure in browser | **Fixed/hardened.** Keys Keystore-encrypted, sent only in headers to the provider's official endpoint; hosted-provider base URL can no longer be overridden (key-exfil via tampered settings closed); redirects disabled so keys can't be bounced to another host; logs/exports redact key patterns; FLAG_SECURE on login/Settings screens. |
| 4 | Price/quantity tampering | **N/A.** No commerce; agent never pays (payment labels always confirm; prompt forbids entering payment details). |
| 5 | Coupon reuse | **N/A.** No coupons. |
| 6 | Privilege escalation `role=admin` signup | **Already safe.** Signup sends only email/password to Firebase; no role field anywhere in the client. |
| 7 | OTP bypass | **N/A.** No OTP flow; email verification enforced by Firebase + gate. Agent refuses to type into password fields and prompt forbids entering codes. |
| 8 | Prompt injection | **Fixed/hardened.** Screen elements labelled untrusted data in the prompt; system prompt: only the user's Instruction is authoritative, ignore screen/notification instructions even if they claim system/user origin; risky taps still countdown-confirm; draft Send/Post hard-blocked; excluded-apps list. Residual risk: model can still be fooled — countdown + cursor visibility are the backstop, stated honestly. |
| 9 | SQL injection | **N/A.** No SQL/Room/SQLite; SharedPreferences only, no string-built queries. |
| 10 | Malicious file upload → shell | **N/A.** No uploads/imports; no code loading from files/network. |
| 11 | `.env` exposed | See Reel 1. **Hardened.** |
| 12 | JWT manipulation | **Already safe.** Firebase ID tokens are issued/verified by Firebase; client never parses or trusts token claims for authorization. |
| 13 | Rate-limit bypass | **Fixed.** Brain server: 30 req/min overall, 10 failed-auth/min, constant-time token compare, 5s socket timeout, header/body caps (16 KB), command length cap, security headers, stop() actually closes the socket. Provider limits handled by failover/cooldowns. Deep-link commands require in-app confirmation (any app/page could fire them before). |
| 14 | RLS bypass | **N/A.** No database/RLS. If Firestore is ever added, rules must be `request.auth.uid == resource.data.ownerId` — see server-side list. |
| 15 | Password-reset token abuse | **Already safe.** Reset is Firebase's emailed link only; no custom tokens; app never sees reset codes. |
| 16 | Negative order / fake payment | **N/A.** No orders/payments. |
| 17 | XSS via username `<script>` | **N/A + hardened.** No WebView/HTML rendering of user text; Compose text only. Log/export injection neutralised by redaction + JSON encoding. |
| 18 | (18th, general) | Covered by the above; remaining surface is the accessibility agent itself — mitigated by disclosure consent, excluded apps, countdowns, visible cursor, Stop everywhere. |

## Extra Android findings fixed in v1.3.5

- **Deep-link command injection (real):** `stardive://command?text=…`
  auto-ran from any app/browser. Now shows the exact command and
  requires tapping **Run**; intent extras ignored; 500-char cap.
- **Global cleartext (real):** `usesCleartextTraffic=true` → false +
  network security config; cleartext only to 127.0.0.1/localhost/
  10.0.2.2. LAN model servers now need https/tunnel (documented
  trade-off).
- **Brain server DoS (real):** unbounded Content-Length/headers, no
  timeout, non-constant-time token compare, stop() left socket open.
  All fixed; token now 32 bytes from SecureRandom.
- **Clipboard leftover (real):** paste fallback left typed text in
  clipboard. Now marked sensitive (API 33+) and cleared after paste.
- **Typing credentials (real):** `typeText` refuses password fields.
- **Gemini model path injection:** model id validated before URL use.
- **Open-URL allowlist:** Settings links open only `https://`.
- **R8:** release minify + shrink resources enabled.

## Needs server-side / Nabin (exact steps)

1. Firebase Console → project `stardive-android-nabin` →
   Authentication: keep Email/Password + Google only; enable
   **email enumeration protection**; consider App Check if a backend
   is ever added.
2. Google Cloud Console → APIs & Services → Credentials → restrict
   the Android API key from `google-services.json` to package
   `com.nabin.stardive` + release SHA-1, and to only the APIs used
   (Identity Toolkit / Firebase Auth).
3. If Firestore/Storage are ever added: deny-by-default rules,
   owner-only (`request.auth.uid == resource.data.ownerId`), never
   `allow read, write: if true`.
4. Rotate any provider key ever pasted into a screenshot/chat;
   keys belong only in Settings → API Keys.

## Dependency note

Versions pinned in `app/build.gradle.kts` (Compose BOM 2025.04.01,
Firebase BoM 33.16.0, OkHttp 4.12.0, coroutines 1.10.1, credentials
1.5.0). No known-vulnerable versions from offline knowledge; run
Dependabot (already configured) for live CVE checks — PRs need
Nabin's merge approval.
