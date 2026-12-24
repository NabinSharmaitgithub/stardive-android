# Contributing

Stardive for Android is an unofficial Android port of
[DanielOu1208/stardive](https://github.com/DanielOu1208/stardive)
(Apache-2.0). The goal is the **same** UI, permission flow, frontend
architecture and working principle as the original, with only the
platform changed. Please keep labels, screens and the action-line
format identical to the original unless Android forces a difference —
and call that difference out in your PR.

## Build

Requires JDK 17 and Android SDK platform 36.

```bash
./gradlew testDebugUnitTest assembleDebug
# APK: app/build/outputs/apk/debug/app-debug.apk
```

## Ground rules

- No dead controls: every button/setting must do something real.
- API keys stay on the device (Android Keystore). Never log, commit,
  or paste a key — in code, issues, or PRs.
- Safety first: risky actions keep their cancellable countdown;
  draft-style requests must never auto-tap Send/Post.
- Add unit tests for parser/protocol/session logic changes.
