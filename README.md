# ASHA Voice Diary

**Say it once, filled everywhere.** A voice-first visit logbook for ASHA workers, India's village health workers: she describes a home visit once, in Hindi or Hinglish, and the register, danger alerts, visit plan and incentive claim fill themselves.

**The problem.** After every home visit an ASHA copies the same facts by hand into several paper registers, and she is paid only for what is recorded. Danger signs such as high BP in pregnancy get written down and missed, and most existing apps expect her to type.

[Pitch deck (PDF)](docs/ASHA-Voice-Diary-Pitch-Deck.pdf) · Demo video: **TODO: add link** · Android APK: **TODO: add GitHub Releases link**

Built for the Scaler x Wispr Flow "India Runs on Voice" hackathon (Healthcare track).

## Quick start

```bash
docker compose up --build
```

Open **http://localhost:3000** in **Chrome or Edge** and allow the microphone. No API keys and no `.env` file are needed. Stop it with `docker compose down`.

Tap the big 🎤 and speak, type in the box under it, or click a **Try a demo sentence** button:

| Button | What it shows |
|---|---|
| **a. Normal ANC visit** | Weight, BP, Hb, iron tablets and the baby's movement are filled from one sentence. It asks only what she left out, reads the visit back, and saves on "haan". No alert. |
| **b. ANC visit, weight missing** | "130 by 85" is understood from spoken number words, and the app **asks for the weight**. |
| **c. Danger visit** | BP 160/110, severe headache and blurred vision. Tap **Sunita Devi** (the village has two Sunitas), then save: a **red alert** with **108** and **ANM** buttons. |

Answer each question by voice or typing. Say or type `chhodo` or `pata nahi` to leave one blank, or `bas` to skip the rest. Then click **हाँ, सेव करें / Yes, save**.

After saving, look at **रजिस्टर** (register), **बाकी विज़िट** (visits due), **पैसा** (incentive claim) and **अलर्ट** (alerts). Visits survive a reload. **Reset demo village** is on the **About** page.

## Demo Mode and real AI

With no key, a yellow banner says *"Demo Mode: AI key not set. Using the built-in parser."* The built-in parser understands the demo sentences and similar visits in Roman Hindi and Devanagari. It is simpler than the AI.

For real AI, copy `.env.example` to `.env`, add a key and run `docker compose up --build` again:

- `GEMINI_API_KEY=...` uses Google Gemini (the default).
- `AI_PROVIDER=claude` and `ANTHROPIC_API_KEY=...` uses Claude Haiku 5.5.

Keys stay on the server and never reach the browser.

## Android app

The full product is a native app in `app/` (Kotlin, Jetpack Compose, Room, WorkManager; Android 8+). On top of what the website does, it adds:

- **Home-screen widget**: one tap starts the mic.
- **Offline queue**: with no internet it keeps the recording on the phone, transcribes it and fills the form when internet returns, and lists it under "Visits to finish". The recording is deleted once she confirms. If offline Hindi speech is installed (Android 13+), possible danger signs are flagged right after she stops speaking.
- **Morning reminder** at about 8 AM with the day's visits.

Download: **TODO: add GitHub Releases link**. To build it (Android SDK and JDK 17+):

```bash
./gradlew assembleRelease        # Windows: .\gradlew.bat assembleRelease
# APK: app/build/outputs/apk/release/app-release.apk
```

Keys go in `local.properties` (git-ignored): `GEMINI_API_KEY=...`, optionally `ANTHROPIC_API_KEY`, `AI_PROVIDER`, `SARVAM_API_KEY`. Anything set there is built **into** the APK, so never publish an APK built with a real key. Without a key the app still opens, records offline and can be filled by hand. The release APK is signed with a debug key so that it installs directly.

## Architecture

```
voice ─▶ speech to text ─▶ AI extracts values (or built-in parser) ─▶ validated in code
      ─▶ asks what is missing ─▶ reads back ─▶ "haan" ─▶ saved visit
saved visit ─▶ danger rules      saved visits ─▶ register · visits due · incentive claim
```

- **One shared forms file**: `app/src/main/assets/asha-forms.json` holds six official NHM/MoHFW forms, the Hindi questions and the danger messages. Both apps read it, and Docker copies it from there.
- **The AI only extracts values** from what she said. Every value is checked in code.
- **29 fixed danger rules in code**: `logic/Rules.kt`, with the same thresholds in `web/src/dangerRules.js`.
- **NHM pay rates in code**: the claim is computed from confirmed visits only.
- **One visit record is the single source of truth.** The register, the plan and the claim are views of it.
- **Web** (`web/`): Node 20 and Express, plain HTML/CSS/JS, no build step. Data stays in the browser's `localStorage`.
- **Tests**: `cd web && npm ci && npm test`; Android: `./gradlew testDebugUnitTest`.

## Safety

- It **never diagnoses**. Referral alerts say to tell the ANM or call 108.
- **Nothing is saved without "haan"** (or tapping the save button).
- **Made-up data only**: one invented village, no real names, Aadhaar or phone numbers.
- **HIV status is never stored**: no form has a field for it, the AI is told to leave it out, and mentions are removed from saved text.

## Dependencies, and what happens if they fail

| Depends on | If it fails |
|---|---|
| Web speech (Chrome/Edge recognition, needs internet) | Type in the box, fill a form by hand, or use the demo buttons |
| Android speech (Google recognizer; Sarvam AI if a key is set) | The visit is recorded and finished later, or filled by hand |
| Spoken replies (browser or phone Hindi voice) | The same text is always on screen |
| Gemini or Claude on the web | The server switches to the built-in parser |
| Gemini or Claude on Android | The visit waits in the queue and nothing is lost; or fill it by hand |

## Built hands-free

Built hands-free with **Wispr Flow**: instructions to Claude Code were dictated, not typed.
