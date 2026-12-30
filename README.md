# Stardive for Android

[![Android CI](https://github.com/NabinSharmaitgithub/stardive-android/actions/workflows/android.yml/badge.svg)](https://github.com/NabinSharmaitgithub/stardive-android/actions/workflows/android.yml)
[![Latest release](https://img.shields.io/github/v/release/NabinSharmaitgithub/stardive-android)](https://github.com/NabinSharmaitgithub/stardive-android/releases/latest)
[![License: Apache-2.0](https://img.shields.io/badge/license-Apache--2.0-blue.svg)](LICENSE)

**Tell your Android phone what to do, and watch it happen.**

![Stardive for Android UI](ui-mockup-v1.3.1.png)

*UI proof board — labeled mockups from the actual layout/colors, not
device screenshots. The UI is kept exactly like the original Stardive.*

## Download

Get the APK from
[**GitHub Releases**](https://github.com/NabinSharmaitgithub/stardive-android/releases/latest)
(`stardive-android-vX.Y.Z.apk`), and verify it against the release's
`SHA256SUMS.txt`. Then follow [Install](#install-on-your-phone-redmi--any-android-8)
below. **Login is required before Talk** (see below). You will also
need a model provider key (OpenRouter by default; OpenAI, Anthropic,
Gemini, Ollama/LM Studio/vLLM/custom, or the offline Demo), and
optionally a Soniox key (live voice transcription).

Unofficial Android port of [Stardive](https://github.com/DanielOu1208/stardive)
by Daniel Ou (Apache-2.0) — the same UI, permission flow, frontend
architecture and working principle, with only the platform changed.
The original is iPhone-only (Swift, iOS 27, two signed IPAs); this is a
single native Kotlin + Jetpack Compose APK.


> **Play Protect note:** Google Play Protect's enhanced fraud protection
> automatically blocks *internet-sideloaded* apps that declare
> Accessibility access — which Stardive needs as its core feature. That
> block cannot be removed by any code change while sideloading. The
> intended public route is **Google Play** (see `docs/play-store/`),
> where users install normally. Sideloaded APKs are for testing only:
> verify the SHA-256 checksum, and do not treat disabling Play Protect
> as a normal install step for public users.

Privacy policy: [docs/privacy-policy.md](docs/privacy-policy.md)
(also in-app under Settings → Privacy).

## How it works (same principle as the original)

1. Tap **Talk** once and speak. The session keeps listening across
   commands — listen, act, listen again — until you say **"stop"** or
   tap **Stop** on the pill or main screen. Live transcription shows
   what was heard; exact local commands (`stop`, `home`, `scroll down`,
   `scroll up`, `back`, `recents`) act immediately with no model call,
   even mid-sentence. Speaking a new command while the agent is acting
   interrupts it and takes over, like the original.
2. The runner reads the screen: a screenshot plus a numbered list of
   visible elements (`3 Button "7" at 100,200`).
3. A vision model on OpenRouter replies in plain action lines —
   `tap 12`, `tap_xy 376 870`, `type "hello"`, `enter`,
   `swipe up`, `home`, `open "Calculator"`, `wait 1`,
   `confirm "send the message"`, `say "25"`, `done "25"` —
   streamed and executed as each line arrives.
4. The screen is re-read and the loop continues until `done`, `fail`,
   the step limit, or you tap **Stop** on the floating pill.
5. Risky actions (send / post / pay / buy / delete, or anything the
   model flags with `confirm`) get a **3-second countdown** with
   Cancel, unless you turn on *Skip action countdowns* in
   Settings → Safety (behind the same warning as the original).
   Draft-style requests ("open X and draft a post") never auto-tap
   Send/Post — that guard is enforced in code, not just the prompt.



## What's new in v1.3.9 — black-recording fix, verified app opening, 30s watchdog

Fixes the recording where "open YouTube and search for free fire"
(Background mode) showed a black screen for 38s+ with the mic on
and no pill/cursor/border/subtitles: the full-screen rainbow
border window carried `FLAG_SECURE`, so screen recordings rendered
the whole layer opaque black even though its centre is transparent
on the device (cursor/subtitle were secure too). **No overlay
window is `FLAG_SECURE` any more** — border, cursor, subtitle,
highlight and pill all use translucent, transparent-background,
non-touchable (pill excepted) windows from a unit-tested
`OverlayWindowLogic`. Trade-off: overlays can now appear in
screenshots/recordings (that is the point — you can see what the
agent is doing); to keep them out of the screenshot sent to the
model, border/cursor/subtitle/highlight hide briefly during that
capture and come straight back. The pill stays visible throughout,
and the subtitle now shows your command while the model thinks.

Opening apps is verified now: known packages first (YouTube,
WhatsApp, Chrome, Gmail, Maps, Play Store, Settings, Camera,
Calculator variants, …) via `getLaunchIntentForPackage`, then a
launcher-label query, then a YouTube-search web fallback. Each
launch polls the foreground package for ~3s and retries once
(~6s total); if the app never comes forward you get a plain
"Couldn't open YouTube — check HyperOS background pop-up
permission…" instead of silence. "Open YouTube and search for
free fire" is parsed locally and opens YouTube straight into its
search results with no model round; other "open X and search Y"
commands open X first, then the agent continues the search.
Background mode acts exactly like Drive (it only avoids bringing
Stardive forward).

A 30s inactivity watchdog replaces the old 75s provider wait: no
action executed, provider chunk, or state change for 30s cancels
the command gracefully — border/cursor/subtitle are removed, the
pill keeps a plain "took too long with no progress" message, and
Listening is restored in a Talk session. A single provider round
is capped at 45s even if chunks keep arriving.

## What's new in v1.3.8 — retired-model fix, no raw errors

Fixes a real phone bug: NVIDIA retired both Llama 3.2 vision models
(11B on 2026-11-05, 90B on 2026-11-16), failover landed on one, and
its raw HTTP 410 JSON showed on the home screen. The NVIDIA free
vision list is now Nemotron 3.5 Super VL → Nemotron 3 Nano Omni →
Gemma 3 12B (re-checked against NVIDIA's live catalog 2026-12-29).
HTTP 410/404 model-unavailable is classified, that model is skipped
for the rest of the session, and the same command continues on the
next model/provider. A saved retired selection auto-switches to the
live default. Raw provider payloads now stay in Settings →
Diagnostics only — the main screen only ever shows plain language.

## What's new in v1.3.7 — rainbow border + subtitles

While the agent is active (listening, thinking, working, or paused
on a countdown) an animated rainbow border glows around the inside
perimeter of the screen, colours flowing continuously around the
edge; it hides when idle/done. A white subtitle bubble above the
floating character shows your live transcript while listening and
the agent's narration/status while it works, following the
character and flipping/clamping at screen edges. Both are
non-touchable overlays. (Since v1.3.9 they are not FLAG_SECURE —
see above — and hide briefly during the model screenshot.) Preview both in Settings → Test floating window.

## What's new in v1.3.6 — provider error resilience

No more raw "503 Provider returned error" messages, on any provider
(NVIDIA, Gemini, OpenRouter, OpenAI, Anthropic, custom/local, Soniox).
Every failure is classified (busy, limit, model unavailable, bad key,
network, empty reply, safety filter) and shown in plain language with
automatic recovery: retry with backoff for transient errors, alternate
model inside the same provider, then failover to your next keyed
provider in your fallback order — the command continues. Bad keys are
skipped until you re-check them in Settings → API Keys. Soniox voice
failures fall back to Android Speech. Doctor shows last success/error
per provider, failover history, and a Test all providers button. Raw
detail stays in Diagnostics only.

## What's new in v1.3.5 — security hardening

Audited against two security reels (bot probes + 18 vibe-code
vulnerabilities) with the Cloudflare security-audit skill; full
item-by-item verdicts in
[docs/security-reel-checklist.md](docs/security-reel-checklist.md).
Highlights: deep-link commands now require in-app confirmation,
cleartext traffic off except loopback, brain-server rate limits +
constant-time token, hosted-provider endpoints pinned (keys can't be
redirected), log redaction, clipboard cleared after paste, never
types into password fields, prompt-injection hardening, R8 release
minification, FLAG_SECURE on login/Settings. Also fixes CI unit
tests (org.json stub on AGP test classpath — catalog now parses with
the pure-Kotlin JsonMini).

## What's new in v1.3.4 — always use free models

**Settings → Models → Always use free models** is **on by default**.
While it is on, only free routes can run:

- **OpenRouter** models ending in `:free` (curated free vision list in
  Settings, e.g. `nvidia/nemotron-3.5-super-vl:free`,
  `google/gemma-4-31b-it:free`; any `:free` model works)
- **Google Gemini** free tier (`gemini-2.5-flash-lite` ~500/day
  first; newest Flash only ~20/day, labelled very limited)
- **NVIDIA** NIM free endpoints (rate-limited ~40 req/min, no
  published daily cap; not credits — that system ended in 2025).
  Default/vision pick `nvidia/nemotron-3.5-super-vl-120b-a12b`.
  Trial/prototyping terms; NVIDIA may record prompts/answers.
- **Ollama / LM Studio / vLLM** on your own computer, and **Demo**

Paid-only providers (OpenAI, Anthropic, paid OpenRouter models) are
blocked in the picker, and the agent itself refuses a paid model
before any network call. If your saved selection is paid, Stardive
auto-switches to the best free route for the keys you have saved
(NVIDIA ~40/min → Gemini Flash-Lite ~500/day → OpenRouter
`:free` 50/day → local → Demo) and tells you.
The fast decider model is free-only too. Turn the toggle off to use
paid models again.

**Browse free models** (Settings → Models, or the Actions model
picker) lists **all** free models organised **by provider** —
filter chips All / OpenRouter / NVIDIA / Gemini / Local / Demo,
grouped sections with counts, and OpenRouter models sub-grouped by
vendor (Meta, Google, Qwen, DeepSeek, …) with vendor chips, search,
and All / Vision / Text filters. The OpenRouter list is fetched live
from the public `https://openrouter.ai/api/v1/models` API (no key
needed to browse; zero-priced and `:free` models only, vision first),
cached for offline use, with a Refresh button and last-updated time.
Tap any model to select that provider + model.

**Automatic provider failover:** if a provider hits its limit
(HTTP 429 / quota-style 402/403), Stardive cools that provider down
(Retry-After honoured, default 60s, daily quota longer), switches to
the next provider you have a key for, retries the step, and keeps
going — the pill shows "Limit reached — switched to X" and the
session log records the switch. It never switches to a provider
without a saved key (local/Demo excepted); if everything is limited
it says so with the earliest retry time. Doctor shows limit/cooldown
state. **Settings → Models → Provider fallback order** lets you
reorder providers (up/down, persisted, Reset to recommended);
default NVIDIA → Gemini → OpenRouter → local → Demo, and Always-free
filters paid providers out of the effective order while keeping your
saved order.

Free tiers are rate-limited (OpenRouter `:free`: 50 requests/day,
1,000/day if you ever bought $10+ credits; failed attempts count),
and providers may use free-tier
traffic — your command, screen text and screenshot — to improve
their models. Keys are still bring-your-own and stored encrypted on
your phone; nothing is billed by Stardive itself.

## What's new in v1.3.3 — cursor-size character

The companion character is now cursor-scale by default instead of
mascot-scale: Settings → Voice → **Cursor size** — **Small 44dp**
(default), Medium 64dp, Large 96dp, persisted and applied live
(including **Test floating window**). The pointing fingertip/palm
stays anchored on the tap target at every size, for both the sticker
images and the drawn fallback characters. The floating pill is
unchanged.

**NVIDIA provider:** Settings → Models → Provider → **NVIDIA**
(NVIDIA NIM, OpenAI-compatible at
`https://integrate.api.nvidia.com/v1`). Paste your `nvapi-` key in
Settings → API Keys → NVIDIA (stored in the Android Keystore, Test
Connection included). Default model since v1.3.4 is the
vision-capable `nvidia/nemotron-3.5-super-vl-120b-a12b`
(screenshot sent as an `image_url` data URI); the model field is
editable via vendor:model.

> **Personal cursor sticker pack (v1.3.2):** if `app/src/main/assets/cursors/`
> contains pose PNGs (generated locally by `scripts/make-cursor-assets.py`
> from your own sticker sheets), the companion cursor uses those exact
> images, one pose per state. The pack is gitignored and **not included
> in this public repo or public releases** — public builds automatically
> fall back to the original drawn characters.

## What's new in v1.3.1 — companion cursor styles

The agent cursor is now a chibi companion character (Settings →
Voice → **Cursor style**, persisted):

- **Robot** (default) — original red-and-gold armoured robot with
  glowing eyes and chest light.
- **Web Hero** — original red/blue masked hero; working pose shoots
  a web-line trail to the target.
- **Hooded Monarch** — original green hooded cloak + metal mask
  with glowing orange eyes; green energy trail and click sparks.
- **Teardrop** (Freefall-style) and **Dot** remain available.

All three characters are drawn programmatically in the overlay
(Canvas paths, sticker white outline, glossy shading) and pose per
state: idle standing, listening palm-up with voice rings, thinking
head-tilt/crouch/sitting, pointing/flying working pose with click
ripple from the fingertip, leaning scroll with trail, two-hand
typing, sitting paused, error shake with "!", thumbs-up done, and
palm-out / fists risky-confirm. The state pill, fly-to-target
animation, target highlight and non-touchable window are
unchanged; since v1.3.9 overlays are not FLAG_SECURE (black
recordings) and hide briefly during the model screenshot instead. **Test floating window**
now tours Listening → Thinking → Working → Done in the chosen style.

These are original Stardive characters. They are not affiliated
with or endorsed by Marvel or any other rights holder, and no
third-party artwork, logos or emblems are included.

## What's new in v1.3.0 — Freefall parity

Stardive now ports the feasible feature set of
[Freefall](https://github.com/walidboulanouar/freefall) (MIT), the
macOS/Windows/Linux member of this family. Full mapping:
[docs/freefall-parity.md](docs/freefall-parity.md).

- **Any model:** OpenAI, Anthropic, Gemini, OpenRouter, Ollama,
  LM Studio, vLLM or any OpenAI-compatible server (`vendor:model`
  or custom base URL), per-provider Keystore keys, Test Connection.
  **Demo mode** needs no key and no network.
- **Modes:** Drive, Background, Dry-run (plan + highlight, click
  nothing), Guide (explain + point, never act).
- **Visible agent cursor:** a companion character (v1.3.1 styles
  above; orange teardrop in v1.3.0) flies to each target, shows
  click ripple, scroll/swipe trail, typing indicator and long-press
  ring, with a highlight box on the target element. The floating
  pill matches Freefall's state pill (● Listening / Thinking /
  Working / Paused / Done, square Stop). Toggle in Settings →
  Voice → Show agent cursor; verify anytime with
  **Test floating window**.
- **Instant commands:** scroll ×4, next/previous, zoom, click,
  type …, open …, volume, flashlight, again — no model call.
- **Safety gate + decider:** risk classification (credentials and
  payments always confirm), optional fast decider model with offline
  heuristic default, password fields never read, typed text logged
  by length only.
- **Session log:** timed observation/inference/dispatch/result log
  with replay + JSONL export/share in Diagnostics.
- **Doctor:** permissions, keys, provider ping, battery/autostart
  survival checks, last exit reason, default-assistant status.
- **Privacy:** "What leaves your phone" per provider, excluded-apps
  list, per-app notes, prefer-on-device voice toggle.
- **External control:** optional localhost-only brain server
  (off by default, bearer token) + `stardive://command?text=…`
  intent, through the same safety gate. Not the MCP protocol.
- **Default assistant:** set Stardive as your digital assistant
  (Settings → Doctor → Set as default assistant), then long-press
  Home / power gesture starts Talk from anywhere.
- **Background survival:** foreground service + wake lock + audio
  focus + restart after swipe-from-Recents while a session is active.

## Alternatives / related projects

- [Stardive](https://github.com/DanielOu1208/stardive) — original, iPhone.
- [Freefall](https://github.com/walidboulanouar/freefall) — macOS,
  Windows/Linux preview.
- **Stardive for Android** (this repo) — Android.

## Troubleshooting (Xiaomi / HyperOS)

If the floating pill/cursor does not appear, or Stardive stops after
you leave the app:

1. Settings → Apps → Stardive → Other permissions: allow **Display
   over other apps**, **Display pop-up windows while running in
   background**, and **Start in background**.
2. **Autostart ON** (Security app → Autostart, or Doctor → Open
   Autostart), **Battery saver: No restrictions** (Doctor → Allow
   unrestricted battery).
3. Lock Stardive in Recents (long-press its card → lock icon).
4. Use Settings → Voice → **Test floating window** to verify pill +
   cursor for 5 seconds; Diagnostics logs the exact failure reason,
   and Doctor shows the last exit reason if HyperOS killed the app.

**"Stardive Agent — Not working / This service is malfunctioning"**
(toggle ON but service dead): Android marks a bound accessibility
service malfunctioning when its process crashes or is killed — the
toggle stays on, so re-allowing does nothing. Toggle **Stardive
Agent off and back on** (Doctor → "Open Stardive Agent" deep-links
to its exact page), then apply the HyperOS persistence steps above
so it is not killed again. v1.3.1 hardens every service entry
point, records the last crash + heartbeat for Doctor, distinguishes
off / on-but-stopped / running in setup and Doctor, and waits for
the service to rebind mid-command instead of failing. If it is
greyed out, App info → ⋮ → **Allow restricted settings** first.

## Login (required)

Stardive for Android requires an account before Talk works — this is
an addition over the original Stardive, which has no account. On first
launch you get the sign-in screen:

- **Create account** with email + password, then tap the verification
  link emailed to you (check spam too) and tap **I've verified**.
- Or **Continue with Google** with a Google account on the phone.
- **Forgot password?** emails a reset link.

Accounts live in Firebase Auth (project `stardive-android-nabin`).
Only your account email/name are stored there; your OpenRouter and
Soniox keys stay encrypted on the phone and are never uploaded.
You stay signed in across reopening the app; **Settings → Account →
Sign Out** signs out (and stops any running session).

## Install on your phone (Redmi / any Android 8+)

1. Copy the APK to the phone and open it.
   Allow **Install unknown apps** for your file manager/browser when
   Android asks (the equivalent of trusting the developer on iOS).
2. Open Stardive and **sign in** (create an account or Continue with
   Google; verify your email if you signed up with a password).
   Then the setup checklist walks you through, with live
   status and deep links:
   1. **Microphone** — allow.
   2. **Accessibility → “Stardive Agent”** — turn on. This is the
      runner (the iCTRL IPA equivalent), built into the same APK, so
      there is only **one** install instead of two IPAs.
   3. **Display over other apps** — allow. This is the floating pill
      (Dynamic Island equivalent) with heard text, current action,
      countdown + Cancel, and Stop.
   4. **Notifications** — allow (shown while the agent is active).
   5. **OpenRouter API key** — Settings (gear) → API Keys →
      OpenRouter → paste key → **Save Key** → **Test Connection**.
      The key is encrypted with the Android Keystore (Keychain
      equivalent) and never leaves the phone except to OpenRouter.
   6. **Soniox API key (optional)** — Settings → API Keys → Soniox →
      paste key → **Save Key** → **Test Connection**. With a Soniox
      key saved, *Automatic* voice uses Soniox Realtime live
      transcription (provider charges apply); without one it uses
      Android Speech. Same Keystore storage.
3. Tap **Talk** once, leave the app, and keep speaking commands one
   after another — no need to tap Talk again. Say **"Stop"** to end
   the session. Examples:
   - “Open Calculator and calculate five times five”
   - “Open Settings and turn on Wi-Fi” *(confirm countdown applies)*
   - “Scroll down” · “Go home” · “Stop” *(instant, no model call)*

Models: **Actions** picker on the main screen — *Automatic*
(DeepSeek V4.1 Flash `deepseek/deepseek-v4.1-flash-1214` on its fast
provider tiers, then GPT-6.1 Terra `openai/gpt-6.1-terra`), the same
presets as the original (Gemini 3.5 Flash, Claude Opus 5.5), or a
custom OpenRouter model ID. **Voice input**: Automatic (Soniox when a
key is available, otherwise Android Speech) / Soniox Realtime /
Android Speech (the Apple Speech equivalent) — same choices and
labels as the original; stop the session to switch. Language is
selectable in Settings → Android (en-US, en-IN, ne-NP, hi-IN) and is
sent to Soniox as a language hint.

## iOS → Android mapping

| Original (iOS) | This port (Android) |
|---|---|
| `App/` ContentView, SettingsView, SessionController | `app/` ContentView, SettingsView + `MainActivity` |
| `Core/AgentLoop` (loop, LocalCommand, RiskGate, PostComposer) | `core/agentloop/` AgentController + local commands, risky gate, draft guard |
| `Core/ActionModels` (ActionLine, Presets, ActionPrompt, chat completions) | `core/actionmodels/` ActionLine, presets, prompt, OpenRouterClient (SSE streaming) |
| `Core/RunnerClient` + `vendor/iCTRL` runner IPA | `core/runnerclient/` Accessibility Service **in the same APK** |
| `Core/SonioxSpeech` + Apple Speech | `core/speech/` Soniox realtime WebSocket (`stt-rt-v6`, 16 kHz PCM16, endpoint detection, ping/reconnect) + Android SpeechRecognizer, both continuous across utterances |
| `Shared/` + Keychain SecretStore | `shared/` settings + Keystore-encrypted key storage |
| `Widgets/` Live Activity / Dynamic Island | `widgets/` floating overlay pill + foreground notification |
| Developer Mode + trust developer + sign 2 IPAs with a Mac | Install unknown apps + accessibility + overlay permissions, 1 APK, no computer |
| Screenshot + numbered elements from runner | `takeScreenshot()` (API 30+) + accessibility node tree |
| `confirm "<what>"` + 3 s countdown | Same, countdown shown on the pill with Cancel |
| Settings → API Keys / Models / Safety / Diagnostics → Recent taps | Same sections, same labels; Recent taps = last 20 actions |
| No account | **Required Firebase login** (email/password + Google, email verification) before Talk — added for this port; Settings → Account shows the signed-in user + Sign Out |

## Privacy and safety

- Login is required: your account (email/name) is stored in
  Firebase Auth (project `stardive-android-nabin`). There is no other
  Stardive server, and your OpenRouter and Soniox keys stay in the
  Android Keystore on the phone — never uploaded.
- What leaves the phone: the transcript, a screenshot and on-screen
  text go to the action model you chose on OpenRouter. Audio goes to
  Soniox when Soniox voice is selected (including *Automatic* with a
  Soniox key saved), otherwise to Android's speech service (on-device
  when available). Provider charges apply — Soniox bills streamed
  audio while a session is listening, including silence.
- A model decides the taps. It can do anything you can do by touching
  the phone, it makes mistakes, and text on screen can mislead it.
  Don't leave it unattended. The countdown is a check, not a guarantee.
- Stardive never types passwords, payment details or one-time codes
  (prompt rule), and draft requests stop before Send/Post (code guard).

## Known limits vs the original

- **OpenRouter voice models are not ported** (Scribe/Whisper/Nova in
  the original's picker) — voice is Soniox Realtime or Android Speech,
  so those options are not offered (no dead controls).
- Live partials and early local commands work mid-sentence; full
  early-start of safe *model* steps before the sentence ends does not
  (the model round starts at the utterance endpoint, as with the
  original's after-pause voice models).
- No Dynamic Island hardware cutout integration — the pill floats at
  the top of the screen and can be dragged.
- Screenshots need Android 11+ (API 30); older phones send elements only.
- On the Android Speech engine, the recognizer restarts between
  utterances, so a word spoken in the restart gap (~0.3–5 s backoff
  after errors/silence) can be missed; Soniox keeps one stream open
  and does not have this gap. Android Speech may also hear the app's
  own spoken feedback — say "stop" clearly or use the pill.
- Android adds `back` / `recents` local commands, which iOS has no
  universal form of.
- Some apps block accessibility content or screenshots (banking apps,
  DRM video); the agent will say it cannot see the screen.

## Build

Normal machine / CI (GitHub Actions workflow included):

```bash
./gradlew testDebugUnitTest assembleDebug
# APK: app/build/outputs/apk/debug/app-debug.apk
```

Requires JDK 17 and Android SDK platform 36. minSdk 26, targetSdk 36,
package `com.nabin.stardive`, version 1.2.0. UI proof board: `ui-mockup-v1.2.png` (labeled mockups from the actual layout/colors, not device screenshots; regenerate with `scripts/make-ui-mockup.py`).

### Building in this VM

The VM's Gradle daemon cannot make outbound TCP connections (sandbox),
and Java needs the egress proxy + its CA. Workaround used here:
dependencies are prefetched into `~/.m2/repository` (client-process
downloads work; this includes OkHttp 4.12.0 + Okio for the Soniox
WebSocket, and Firebase Auth / Credential Manager / google-services
plugin for login), Gradle resolves from `mavenLocal()` and runs
`--offline` via `scripts/build-local.sh`, which also sets
`java.net.preferIPv4Stack=true` (daemon communication) and the
truststore. Release builds in this VM also need
`-x lintVitalAnalyzeRelease -x lintVitalReportRelease -x lintVitalRelease`
(the lint artifact isn't prefetched); CI runs lint normally.
On a normal machine none of this is needed.

## Release signing (maintainers)

Release APKs are signed with the project release keystore, which is
**not** in this repo. `assembleRelease` reads signing from the
environment (`RELEASE_KEYSTORE`, `RELEASE_KEYSTORE_PASSWORD`,
`RELEASE_KEY_ALIAS`, `RELEASE_KEY_PASSWORD`) or a gitignored
`keystore.properties`; without them it builds unsigned. CI release
builds use the same names as repository secrets
(`RELEASE_KEYSTORE_BASE64` holds the base64-encoded keystore).
**Keep the keystore and its passwords safe forever** — Android only
installs updates signed with the same key, so losing it means users
must uninstall/reinstall (losing saved keys/settings).

## Credits

Original Stardive by Daniel Ou:
https://github.com/DanielOu1208/stardive — this unofficial port
mirrors its UI, architecture and working principle in Kotlin for
Android and is not affiliated with or endorsed by the original author.

## License

Apache-2.0, same as the original. See [LICENSE](LICENSE) and
[NOTICE](NOTICE).
