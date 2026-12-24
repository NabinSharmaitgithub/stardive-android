# Play Console prep pack — Stardive Android

Why: Google Play Protect's enhanced fraud protection automatically blocks
**internet-sideloaded** apps that declare Accessibility access. Stardive's
core feature needs Accessibility, so no code change can keep sideloading
and remove that block. Distribution through Google Play is the route
where users install normally without disabling Play Protect.

Files: `store-listing.md`, `data-safety.md`, `declarations.md`
(Accessibility API + foreground service + app access + content rating),
`permission-audit.md`, `play-icon-512.png`, `screenshots.md`.
Privacy policy: `../privacy-policy.md` / `.html` (host the HTML at a
public URL and paste it into Play Console; fill every [TO FILL]).

## What Nabin must do (cannot be done from here)
1. Create a Google Play Console developer account, pay the registration
   fee and complete identity verification — check Play Console for the
   current fee and requirements in Nepal (do not rely on old figures).
2. Create the app, upload the signed AAB (`stardive-android-v1.2.1.aab`)
   to a testing track first (internal/closed), complete every form using
   the drafts here, host the privacy policy URL, add real device
   screenshots, and provide reviewer access per `declarations.md`.
3. New personal developer accounts may have to run a closed test with a
   minimum number of testers for a minimum period before production —
   Play Console will state the current requirement for the account.
4. Submit for review. **Approval is Google's decision**: general-purpose
   automation via the Accessibility API is restricted and may be
   rejected even with full disclosure. If rejected, appeal with the
   declaration text, or fall back to sideload/testing distribution.
5. Keep the release keystore + passwords safe forever; Play App Signing
   enrolment is recommended at first upload.
