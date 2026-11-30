# ASHA Voice Diary

**Say it once, filled everywhere.** A voice-first visit logbook for ASHA workers (India's village health workers): she describes a home visit once, out loud, in Hindi mixed with English, and the app fills the register, asks for anything missing, flags danger signs, plans her visits and builds her monthly incentive claim.

Built for the Scaler x Wispr Flow "India Runs on Voice" hackathon (Healthcare track).

## Run it (judges: start here)

```bash
docker compose up --build
```

Open **http://localhost:3000** in **Chrome or Edge** and allow the microphone. No API keys and no `.env` file are needed.

1. Tap the big 🎤 and speak a visit in Hindi, then tap again to stop. No mic? Type in the box under it.
2. Or tap a **Try a demo sentence** button:
   - **🤰 ANC विज़िट**: a normal pregnancy check-up. The app reads it back; tap **✅ हाँ** (or say "haan") and it is saved.
   - **⚖️ वज़न छूटा**: the weight is missing, so the app asks "उनका वज़न कितना था?". Say or type `58 kilo`, then confirm.
   - **🚨 खतरा**: BP 160/110 with a severe headache and blurred vision. "Sunita" matches two women, so pick Sunita Devi, then confirm. A **red full-screen alert** appears with **108** and **ANM** call buttons.
3. Open the tiles: **बाकी विज़िट** (visits due, most urgent first), **पैसा** (incentive claim computed from saved visits), **अलर्ट** and **रजिस्टर**. Saved visits survive a reload. **🔄 Reset demo village** starts over.

Stop it with `docker compose down`.

### Demo Mode vs real AI

With no key, a yellow banner says *"Demo Mode: AI key not set. Using the built-in parser."* A rule-based parser (`web/src/fallbackParser.js`) handles the village names, BP ("120 by 80", "ek sau tees by pachasi"), weight, temperature, Hb, iron tablets and symptom words (sar dard, dhundhla, khoon, daure, sujan). It reads Roman Hindi and the Devanagari that Chrome's Hindi speech recognition returns.

For the real AI, copy `.env.example` to `.env`, add a key and run `docker compose up --build` again:

- `GEMINI_API_KEY=...` uses Google Gemini (`gemini-3.5-flash-lite`, the default provider).
- `AI_PROVIDER=claude` plus `ANTHROPIC_API_KEY=...` uses Claude Haiku 5.5.

Keys stay on the server and never reach the browser. If the AI call fails, the server falls back to the built-in parser.

## The Android app

The full product is a native Android app in `app/` (Kotlin, Jetpack Compose, Room, WorkManager; minSdk 26, runs on 2 GB phones). The website has the same features: all six register forms (pregnancy registration, ANC, delivery, PNC/HBNC, HBYC, eligible couple), new patients by voice, hand-fill and speak-to-fill, visit detail and edit, the patients list, the visits-due plan, voice commands and sending the claim to the ANM. Only the phone has the home-screen mic widget and background sync.

Build the APK (Android SDK and JDK 17+ needed):

```bash
# put GEMINI_API_KEY=... (and optionally ANTHROPIC_API_KEY=..., AI_PROVIDER=claude) in local.properties
./gradlew assembleRelease        # Windows: .\gradlew.bat assembleRelease
# APK: app/build/outputs/apk/release/app-release.apk
```

The release build has no debug panel. It is signed with the debug key so it installs directly; use a real keystore for the Play Store.

## Architecture

```
voice ──▶ speech-to-text ──▶ AI extraction (strict JSON) ──▶ validate in code ──▶ ask missing fields
                              └─ or built-in parser                              ──▶ read back ──▶ "haan" ──▶ save
saved visit ──▶ danger rules (code) ──▶ alert     saved visits ──▶ register · visits due · incentive claim
```

- **One file defines the forms**: `app/src/main/assets/asha-forms.json` holds the official NHM/MoHFW fields, Hindi questions, `required`/`ask_when` conditions, danger-rule messages and schedules. Both apps read it; Docker copies it from there.
- **One visit record is the single source of truth.** The register, the due list and the incentive claim are computed views of saved visits.
- **Web demo** (`web/`): Node 20 + Express (`src/server.js`) and plain HTML/CSS/JS (`public/`) with no build step. Browser speech recognition (`hi-IN`) and `speechSynthesis`; data in `localStorage`, seeded with the demo village. The shared logic (`src/forms.js`, `src/dangerRules.js`, `src/demo.js`) runs in both Node and the browser.
- **Tests**: `cd web && npm test` runs `test-sentences.json` through the fallback parser and the danger rules. The Android unit tests run with `./gradlew test`.

## Safety

- **Danger signs are fixed rules in code** (`logic/Rules.kt`, ported to `web/src/dangerRules.js` with the same thresholds). The AI only extracts what she said; it never decides a danger sign.
- **The app never diagnoses.** Every alert says to tell the ANM today or call 108.
- **Nothing AI-filled is saved until the ASHA confirms** by saying "haan" or tapping the button.
- **Made-up demo data only**: one demo village of invented families. No real names, Aadhaar or phone numbers.
- Incentive amounts come from the NHM ASHA incentive rates (2025-26) and are fixed in code. Only her confirmed visits decide the claim, so she can't edit it.

## Built hands-free

The whole app was built hands-free: every instruction to Claude Code was dictated with **Wispr Flow**, not typed.
