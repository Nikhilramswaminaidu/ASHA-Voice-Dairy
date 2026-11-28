# ASHA Voice Diary

Native Android app for the Scaler x Wispr Flow "India Runs on Voice" hackathon (Healthcare track). The full feature spec is in `android-app-builder-prompt.md` in this folder. Read it before starting work. Every form, field, spoken Hindi question, danger-sign rule and visit schedule is in `app/src/main/assets/asha-forms.json` (readable version: `asha-form-questions.md`). Use it as the source of truth for the data model and the questions the app asks; danger rules are hand-written in `logic/Rules.kt` and a test checks every JSON rule is implemented.

## What it is
A voice-first visit logbook for ASHA workers (India's village health workers). She describes a home visit once, out loud, in Hindi mixed with English, and the app fills every register, flags danger signs, plans her day and builds her monthly incentive claim. Pitch line: "Say it once, filled everywhere."

## Users
ASHA workers: cheap Android phones, patchy internet, limited reading and typing confidence, regional accents. The whole app must work without typing.

## Environment (Windows)
- Project folder: `D:\Projects\AshaVoiceDiary`
- Android SDK: `D:\AndroidSDK` (ANDROID_HOME)
- Java: the JBR bundled with Android Studio (JAVA_HOME)
- Build with `.\gradlew.bat assembleDebug`, install on the connected phone with `.\gradlew.bat installDebug`
- Read crash logs with `adb logcat` (filter by the app package)
- Package name: `com.asha.voicediary`

## Tech
- Kotlin + Jetpack Compose, minSdk 26 (Android 8), must run on 2 GB RAM phones
- Speech-to-text: Google's Android SpeechRecognizer ("hi-IN"), on-device when the Hindi pack is installed, continuous across pauses (`voice/Speech.kt`). Sarvam is optional, used only when `SARVAM_API_KEY` is set and online
- Text-to-speech: Android TextToSpeech in Hindi (free, on-device)
- Form filling: free Gemini API (`GEMINI_MODEL`, default `gemini-3.5-flash-lite`) turns transcripts into strict JSON for one form; Claude Haiku 5.5 (`claude-haiku-5-5`) is an optional provider (`AI_PROVIDER=claude`). Both sit behind `ai/Ai.kt`, and every value is re-validated in code. Free-tier Gemini prompts may be used by Google: demo data only
- Room for local storage, WorkManager for background sync
- Keys and settings (`AI_PROVIDER`, `GEMINI_API_KEY`, `GEMINI_MODEL`, optional `ANTHROPIC_API_KEY`, `SARVAM_API_KEY`) live in `local.properties`, are read into BuildConfig, and are never committed or hard-coded

## Rules
- Danger signs are fixed rules in Kotlin code, never decided by the LLM. Never diagnose; always advise referral to the ANM or 108.
- Nothing AI-filled is saved until the ASHA confirms by voice.
- Use made-up demo data only (10 families in one village). No real names, Aadhaar or phone numbers.
- One visit record is the single source of truth. Registers, the due list and the incentive claim are views of it.
- UI text in Hindi with small English subtitles, big touch targets, an icon on every label.

## How to work
- Build the voice loop first (record, transcribe, extract, ask for missing fields, read back, confirm, save), then the danger-sign alert, daily plan and incentive screen.
- After each change, run `.\gradlew.bat assembleDebug` and fix any errors before moving on.
- Keep changes small and explain briefly what changed, since instructions arrive by voice.

## Hackathon constraint
The build must be done hands-free with Wispr Flow: instructions to Claude Code are dictated, not typed.

## UI
Before building or changing UI, read DESIGN.md. Redesign progress is in UI_STEPS.md.
