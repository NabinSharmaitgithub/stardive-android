# Freefall → Stardive for Android parity

Freefall (walidboulanouar/freefall, MIT) is a voice + screen agent for
macOS with Windows/Linux in preview. Stardive for Android is the Android
member of the same family (original Stardive = iPhone). This document maps
every Freefall feature to its Android status in v1.3.0. Features were
reimplemented as Android equivalents, not copied; Freefall is credited in
the README and NOTICE.

| Freefall feature | Android status |
|---|---|
| Any model `vendor:model` (OpenAI, Anthropic, Gemini, OpenRouter, Ollama, LM Studio, vLLM, any OpenAI-compatible) | **Added.** Provider picker + model field + custom base URL; per-provider Keystore keys; Test Connection per provider. OpenRouter stays default. Local servers reachable over LAN/loopback (cleartext allowed only to loopback/LAN hosts the user enters). |
| Best model by default from benchmarks | **Partial.** Automatic chain (existing) + Doctor shows the recommendation; no on-device benchmark run (would burn user quota). |
| Sign in with ChatGPT / Codex CLI | **Impossible.** No Codex CLI or ChatGPT-plan API access on Android; use an OpenAI API key instead. No fake control. |
| Demo model, no key/no network, dry-run demo | **Added.** Demo provider + "See it work" simulated scroll; works signed-in without any key. |
| Modes: Dry-run / Background / Drive / Guide | **Added.** Drive = act; Dry-run = plan + highlight, click nothing; Guide = explain + point, never act; Background = Drive via accessibility without bringing Stardive forward (Android has no separate pointer, labelled honestly). |
| Companion shows where it will act | **Added, Freefall-matched.** Orange teardrop cursor (white outline, glow, dotted trail) flies to target, click ripple, scroll trail, typing indicator, long-press ring, highlight box; dark state pill (● Listening/Thinking/Working/Paused/Done, square Stop). Cursor/highlight windows are non-touchable + FLAG_SECURE (out of model screenshots). |
| Push-to-talk shortcut ⌃Space, menu-bar app | **Android equivalent.** Talk button + floating pill; no global hardware shortcut exists for third-party apps. |
| Spoken replies (Settings > Voice) | **Already had, completed.** Speak replies toggle, stops on interrupt/stop/barge-in. |
| Full-duplex Live voice (Gemini Live / OpenAI Realtime) | **Partial.** Continuous listening + barge-in exists (Soniox/Android); true realtime multimodal duplex is not ported — no fake Live toggle. "Live session" naming is honest continuous listening. |
| Consent before first frame | **Already had.** Prominent disclosure + explicit consent before Accessibility; "What leaves your phone" screen names each provider. |
| Continuous screen, change-gated frames | **Added.** Accessibility content-changed counter + element-signature hash; unchanged screens wait/skip instead of burning model rounds. Screenshot downscaled (existing). |
| Exclude app from capture | **Added.** Excluded-apps list (package names); agent refuses to read/act while an excluded app is foreground. |
| Password fields never read | **Added.** Password/secure nodes are skipped in element collection; typed text is redacted in logs (length only). |
| Voice in, partials, early start | **Already had.** Soniox/Android partials; local commands act on partials. Model round still starts at utterance end. |
| Voice stays on device (local Whisper) | **Android equivalent.** "Prefer on-device recognition" toggle (EXTRA_PREFER_OFFLINE); Soniox is cloud and labelled as such. No bundled Whisper. |
| Speak your language (STT language) | **Already had, expanded.** Voice language list widened; hint passed to Android Speech + Soniox; commands stay English. |
| Instant commands, no model | **Expanded.** Scroll ×4, next/previous, zoom in/out, click, type …, open …, back/home/recents, enter, volume, flashlight, again/a little more (repeat last). Same safety gate + mode. |
| Commands run as they stream | **Already had.** SSE line-by-line execution for all providers. |
| Fast decision model | **Added.** Optional decider (same provider, small model field) for risky/done judgments; offline heuristic default; settings toggle. |
| Realtime / computer-use providers | **Not ported.** Planner loop covers the same tasks; no dead controls. |
| Six clocks, JSONL log, replay, bench | **Added.** Session log with observation/inference/dispatch/result timestamps, latency per action, export/share JSONL, replay view in Diagnostics. Provider ping in Doctor (warns it may cost). |
| MCP server for other agents | **Android equivalent.** Localhost-only HTTP brain server (off by default, bearer token) + exported intent interface; commands go through the same safety gate. Not the MCP protocol itself — labelled honestly. |
| Brain server (WebSocket) | **Merged** into the localhost HTTP server above (Android background limits make a persistent WS brain impractical). |
| Doctor | **Added.** In-app Doctor: permissions, keys present (names only), provider, readiness list, optional ping. |
| Per-app notes | **Added (simple).** One notes field per excluded/notes list sent only while that app is foreground. Stored on-device. |
| Safety: confirm sends/deletes/pays/credentials | **Already had, strengthened.** Risk classification + countdown; draft hard-block; credential/payment labels always confirm even if countdowns skipped. |
| Esc twice stops; user input wins | **Android equivalent.** Spoken "stop", pill Stop, notification Stop action. Touch-to-pause is not reliably detectable via accessibility — not faked. |
| Typed text not logged | **Added.** Logs keep `[typed N chars]` only. |
| No telemetry | **Already.** No analytics; logs stay on-device until user shares them. |
| Onboarding (demo, permissions, model+key, disclosure, dry run) | **Added.** First-run card: See it work (demo), setup checklist, provider/key, disclosure, dry-run suggestion. |
| macOS-only: menu bar, Homebrew, ScreenCaptureKit, multi-display, Apple Keychain, DMG signing | **Not applicable.** Android equivalents: pill, APK/Releases, accessibility screenshot, single display, Android Keystore. |
| Windows/Linux clients, MSI/AppImage | **Not applicable** (this is the Android app). |
| Update checker / signed downloads | **Partial.** GitHub Releases + SHA256SUMS (existing); no in-app updater (sideload rules). |

Honest limits: nothing here is phone-verified yet; provider adapters are
thin HTTP clients written against the public APIs; the localhost server
must stay off unless the user enables it and keeps the token private.

| Floating window reliability (HyperOS) | **Fixed/hardened.** FGS type fallbacks with diagnostics, pill re-show on service start, Test floating window button, HyperOS permission guidance. |
| Background survival | **Added.** Wake lock + audio focus during Talk, START_STICKY, restart after task removed while session active, battery-optimization exemption request, autostart guidance, last-exit-reason in Doctor. |
| Default assistant | **Added.** VoiceInteractionService + RoleManager ROLE_ASSISTANT request; assist gesture starts Talk (login gate respected). User confirms in system picker; OEM gestures vary. |
