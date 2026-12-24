# Permission audit (v1.2.1, targetSdk 36, minSdk 26)

| Capability | Kept? | Why minimum necessary |
|---|---|---|
| INTERNET | Yes | Firebase Auth, OpenRouter, Soniox |
| RECORD_AUDIO | Yes | Voice commands (runtime permission, only in Talk session) |
| POST_NOTIFICATIONS | Yes | Foreground-service status while agent runs |
| SYSTEM_ALERT_WINDOW | Yes | Floating pill with Stop/Cancel over other apps (user-granted in Settings) |
| FOREGROUND_SERVICE | Yes | Session survives leaving the app |
| FOREGROUND_SERVICE_MICROPHONE | Yes | Mic-type FGS for continuous listening |
| FOREGROUND_SERVICE_SPECIAL_USE | Yes | Pill subtype declared in manifest property; session UI over other apps |
| VIBRATE | **Removed in 1.2.1** | Declared but never used in code |
| QUERY_ALL_PACKAGES | Not present | `<queries>` MAIN/LAUNCHER intent only, to resolve "open <app>" |
| SMS / call log / contacts / notification listener | Not present | Not needed; absence also avoids extra Play Protect fraud categories |
| Accessibility service | Yes, core | Reads screen, screenshot, gestures — the product itself. `isAccessibilityTool` is **not** set: Stardive is a voice agent, not a disability tool, and must not claim otherwise |
| allowBackup | false | Keys/settings do not leave device via backup |

Accessibility config is already minimal: window state/content events,
canRetrieveWindowContent, canPerformGestures, canTakeScreenshot,
flagReportViewIds + flagRetrieveInteractiveWindows. No
flagIncludeNotImportantViews, no filterKeyEvents, no fingerprint/touch
exploration flags.
