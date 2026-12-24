# Data Safety form — draft answers (verify in Console at submission)

- Does the app collect or share user data? **Yes** (processors below).
- Account: Email address, Name (Google sign-in) — collected, shared with
  Firebase Authentication; purpose: account management; required;
  encrypted in transit; deletable on request [TO FILL deletion route].
- Audio: Voice recordings — shared with Soniox **only if** user adds a
  Soniox key/selects it, else Android speech recognition; purpose: app
  functionality (transcription); not stored by developer; ephemeral.
- App activity / other user-generated content: spoken command text,
  on-screen text and screenshots — shared with OpenRouter (user's own
  key/model) during a user-started command; purpose: app functionality;
  not stored by developer; encrypted in transit (HTTPS).
- Personal identifiers: Firebase user ID — account management.
- No location, contacts, SMS, photos/files collection, browsing history,
  financial data collection by the developer, ads, or analytics.
- Data encrypted in transit: Yes. Users can request deletion: Yes
  [TO FILL route]. Independent security review: No.
Note: screen content can incidentally contain sensitive info the user
chooses to operate on; disclose this in the form's free-text/privacy
policy exactly as written there.
