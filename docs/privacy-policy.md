# Stardive Privacy Policy

Last updated: [TO FILL: date of publication]

Stardive ("the app") is a voice agent that operates your Android phone at
your spoken request. This policy explains what data the app handles.
Contact: [TO FILL: developer contact email] · Developer: [TO FILL: legal/developer name]

## Account data (Firebase Authentication)
Login is required. Firebase Authentication stores your email address and,
if you sign in with Google, your name and profile photo URL, solely to
sign you in. Passwords are handled by Firebase Authentication and are
never seen by the developer. No other cloud database is used.

## Voice audio
While a Talk session you started is running, your voice is transcribed by
Android speech recognition or, if you saved a Soniox API key and selected
Soniox, streamed to Soniox (soniox.com) for transcription. Stardive does
not record, store, or upload audio anywhere else.

## Screen content (Accessibility service)
While a command you started is running, the "Stardive Agent"
accessibility service reads on-screen text and controls and may take a
screenshot. Your command, that screen text, and the screenshot (if
enabled in Settings) are sent to the AI model you selected on
OpenRouter (openrouter.ai) using **your own API key**, so the model can
decide the next tap, type, or swipe. Screen content is not sent to the
developer, not stored by the app, and not used for advertising.
Avoid speaking commands on screens showing passwords or financial
details you do not want sent to your chosen model provider; you can
disable screenshots in Settings → Android.

## API keys
Your OpenRouter and Soniox keys are encrypted with the Android Keystore
and stored only on your device. They are sent only to their own provider
to authenticate your requests.

## What we do not do
No ads. No analytics. No tracking. No sale or sharing of personal data
beyond the processors above (Firebase Authentication, and the
transcription/model providers you configure with your own keys), each
under its own privacy policy.

## Retention and deletion
Account data is retained while your account exists. To delete your
account and associated authentication data, contact
[TO FILL: contact email] or use [TO FILL: account-deletion URL/process —
Google Play requires a web-accessible deletion request route]. On-device
data (keys, settings) is deleted by clearing app data or uninstalling.

## Children
Stardive is not directed at children under 13 (or the minimum age in
your country) and requires an account and your own paid/free API keys.

## Changes
Material changes will be posted at this policy's URL with a new date.

## Your control
Stop any command from the floating pill; disable the accessibility
service, overlay, microphone, or notifications any time in Android
Settings; sign out in Settings → Account.
