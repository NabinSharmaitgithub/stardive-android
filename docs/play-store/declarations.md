# Play declarations — drafts

## Accessibility API declaration
Core purpose: Stardive is a voice-driven agent. Its single core feature
is performing on-screen actions (tap/type/swipe/open app) in other apps
at the user's spoken request. That is impossible without the
Accessibility API: there is no alternative API to read another app's UI
or perform gestures in it. The service is user-initiated only (Talk
session), shows a prominent in-app disclosure and requires explicit
consent before directing the user to Accessibility settings, displays a
persistent floating pill with Stop while active, and applies a cancel
countdown to risky actions. It does not extract credentials, does not
bypass security controls, does not read notifications/SMS, and data goes
only to the model provider the user configured with their own key.
Stardive is not a disability tool and does not claim isAccessibilityTool.
⚠️ Honest risk: Google restricts Accessibility to approved use cases;
general automation may be rejected. This declaration is truthful; the
decision is Google's.

## Foreground service declaration
Types: microphone + specialUse. A user-started Talk session must keep
listening and show the Stop/Cancel pill while the user is in other apps;
stopping when the app backgrounds would break the core feature. Video
demo of the user flow: [TO FILL: record on device before submission].

## App access (reviewer instructions)
Login required: create an account in-app (email/password + verification,
or Google). Full function also needs an OpenRouter API key (Settings →
API Keys) and enabling Accessibility + overlay via the setup checklist.
Reviewer test account: [TO FILL: create a dedicated test account and,
if possible, a capped OpenRouter key for reviewers; never ship a
personal key]. Without a key, reviewers can still verify login, setup,
disclosure and settings.

## Content rating questionnaire (draft)
No violence/sex/gambling/drugs content; user-generated content: voice
commands processed by third-party AI (unrestricted user input — answer
the UGC/AI questions truthfully); shares user location: No; digital
purchases: No (BYO external API keys); target age 13+/not for children.
Expected rating likely Teen/Everyone-with-UGC-notes — Console decides.

## Target audience / news / COVID / finance declarations
Not for children; not a news app; no financial services (it can operate
other apps at user request — disclose in listing, supervise payments).
