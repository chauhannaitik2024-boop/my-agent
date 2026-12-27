# My Agent

Android voice/text assistant (Gemini + Accessibility).

## Install
1. Open **Releases** on this repo, download `richa-vN-full.apk` from the newest build and install it.
2. Open the app, tap **Settings** and paste your key from https://aistudio.google.com/apikey
3. Tap **Accessibility on karo** and enable My Agent.
   If Android says "Restricted setting": phone Settings > Apps > My Agent > ⋮ > Allow restricted settings.

## Updating
Install the newer APK over the old one. If Android reports a package conflict, uninstall first.

## Two builds
- `richa-vN.apk`: no screen control. Installs from the browser.
- `richa-vN-full.apk`: full. Play Protect may block browser installs because of the accessibility service.

## Can do
Torch, volume, YouTube/web search, maps directions, SMS/email/calendar drafts, camera, settings screens,
open apps, open the dialer, draft WhatsApp messages, set alarms and timers, remember notes,
and tap / type / scroll in other apps. It asks before tapping Send, Delete, Pay and similar.

## Wake word
Tap the "Hi Richa" button and allow "Display over other apps". Listening for the phrase happens on the phone
(Vosk, Apache 2.0). A notification shows while the mic is on. It works while the phone is unlocked.

## Privacy
Your commands, saved notes and, during multi-step tasks, on-screen text are sent to Google's Gemini API.
On the free tier Google may use this data to improve its products. Turn Accessibility off when not needed.
