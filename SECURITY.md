# Security

- There is no Stardive account and no Stardive server. Your OpenRouter
  and Soniox API keys are stored only on your phone, encrypted with
  the Android Keystore, and sent only to those providers.
- The Accessibility Service can read the screen and tap/type/swipe in
  other apps at your spoken request. Only install APKs from this
  project's GitHub Releases, and check the SHA-256 in `SHA256SUMS.txt`.
- A model decides the taps and can be misled by on-screen text. Don't
  leave a session unattended; risky actions get a cancellable
  countdown by default.

## Reporting a vulnerability

Please report privately via GitHub Security Advisories
("Report a vulnerability" on the Security tab) instead of a public
issue. Never include API keys in a report.
