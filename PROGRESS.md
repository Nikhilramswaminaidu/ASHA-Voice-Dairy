# Progress: where we left off (29 Nov 2026)

Snapshot tag: `checkpoint-1` (commit 3695ad0). Plan being executed: `D:\.gradle\NEW_EXECUTION-PLAN (1).md`.

## Done
- App: voice loop, 6 official forms from `asha-forms.json`, 29 danger rules, plan, money, register, offline queue, widget.
- UI redesign steps 1–2 (`UI_STEPS.md`).
- **Plan Phase 1 complete (Checkpoint 1 reported):**
  - Google speech is the main engine, continuous across pauses; falls back to online Google because the phone has no offline Hindi pack.
  - Form filling on free Gemini (`gemini-3.5-flash-lite`) behind `ai/Ai.kt`; Claude optional (`AI_PROVIDER=claude`).
  - Debug panel + "Run test sentences" on the home screen: 9/9 (+2b) pass, median 1.5 s.
- Fixed: Hindi-script "हाँ, सही है" not recognised; wrong "Internet nahi hai" message; Devanagari names.

- Manual form editing (29 Nov): "✍️ हाथ से भरें" on Home (new form) and "✏️ बदलें" on every visit (edit). Same validation, computed fields and danger rules as voice. Tested on the phone: new ANC with BP 150/100 → danger alert; edit to 120/80 → alert cleared. Keyboard no longer covers fields (imePadding).

- Names (29 Nov): a name not in the village list (e.g. "Kajal") is offered as a new patient ("list mein nahi hai, nayi jod doon?"), created only when the visit is saved. Name search falls back to the whole village when the form's patient type doesn't match. Unit tests pass; not yet spoken on the phone.

- Questions (29 Nov): after the one-go extraction it asks each required missing field once, directly (no hint, no retry). Silence (5 s), a mic tap, "silent" or "chhodo" skips to the next; "sab chhodo / bas / save karo" skips the rest. Read-back says "N jaankari baaki hai". Unit tests pass; not yet spoken on the phone.

- Hindi only (29 Nov): language switcher removed; speech in/out and Sarvam fixed to hi-IN (`Speech.LANGUAGE`).

- Name said once (29 Nov): a name in the first sentence is never asked again. Registration copies the heard name into `woman_name`; other visits match the whole first sentence against the village before asking. Unit test passes; not yet spoken on the phone.

- Incentive claim (29 Nov): follows the official NHM 2025-26 rate list (Annexure I), not flat per-visit fees. Routine Rs 2000/month; JSY Rs 600 per institutional delivery (rural); HRP ANC Rs 100/visit max 3; HBNC Rs 250 on the 6th visit (7th for home birth); HBYC Rs 50/visit max 5. "ANM ko bhejein" sends the claim with each earning visit as proof via the share sheet. Pay is read-only (no rate editing, no self-verify): fixed rates in `Rules.rates`; the screen shows today's earnings, the month claim with each earning visit, and "aage milega" (HBNC/HBYC still to finish). Rate table dropped (DB v3, demo data reseeded). Installed on the phone 29 Nov.

- Design system applied (29 Nov): `ui/theme/` Color, Type, Theme from `D:\.gradle` (tokens.json). Rose brand, marigold money, green saved, red danger only; Baloo 2 + Mukta fonts in `res/font` (Baloo 2 is one variable file). `C`/`T` in `ui/Theme.kt` now point at the tokens, so every screen follows. Rose gradient mic with white glyph; app icon and widget rose. Light theme only. Components.kt not copied: its pieces need material-icons-extended and duplicate existing screens.

- Speak to fill (29 Nov): "🎤 बोलकर भरें" on the hand-fill form and next to "Edit this form" on every visit (opens the form with the mic on). AI fills only what she says on top of what is there; picks form + patient for a new form; nothing saved until she taps Save. Installed; not yet spoken on the phone.

- Visits due (29 Nov): "आज के विज़िट" renamed "बाकी विज़िट". Sorted: danger-sign patients first, then days waiting since the window opened (family planning is monthly, never "waiting", so it sorts last). Each card shows ⚠️ high risk, ⏰ due N days (7+), 💰 ₹ it earns (same rules as the claim). Read-aloud says "jokhim wali" and the rupees.

- Website (29 Nov, uncommitted): `web/` is a full multi-page site, not a phone mock-up: header nav with hash routes (Record visit, Visits due, Register, Incentive claim, Alerts, About), KPI cards, tables, register search/filter, claim download + print. Checked on desktop and 390px mobile; `npm test` passes.
- Website = Android features (29 Nov, uncommitted): all 6 forms (registration creates the woman, delivery makes her a mother + adds the baby), new-name offer, unclear-part re-ask, skip words, voice commands (kiske ghar / paisa), Patients + patient history, visit detail, hand-fill/edit form with speak-to-fill (`#/edit/...`), JSY Rs 600, monthly family-planning due, "aage milega", send claim to ANM, read aloud. Fix (web only): a surname alone no longer matches a patient ("Priya Kumari" ≠ "Sunita Kumari"); Android fixed 30 Nov (`Rules.firstNameFits`). `npm test` 18 rule checks; 16/16 end-to-end checks in headless Chrome with real Gemini.

- Asking back (30 Nov, web + Android, uncommitted): the voice loop asks every *important* missing field, not just required ones. Important = required, or read by a danger rule (derived from each rule's `condition` in asha-forms.json: `Forms.toAsk` / `F.toAsk`). ANC now also asks Hb, urine albumin, foetal movement (20+ wks), twins; PNC mother fever, foul discharge, urine times, breathing rate, cord, skin, cry; HBYC recent illness, breaths/min, MUAC; EC pregnancy test. Each asked once; "chhodo"/"bas" still skip. Hand-fill marks them ❓. Saved-visit "missing" flags stay required-only. Android unit tests + assembleDebug pass; not yet installed on the phone.

- "Pata nahi" = blank (30 Nov, web + Android): more don't-know phrases in `skip`; the AI returns "unknown", which blanks the field (also removes an old value in a correction) and is not asked again. Only "test nahi hua" (without pata nahi) = not_done. Web backup parser (used on Gemini 429) no longer reads the question as the answer. Not yet installed on the phone.

- Home page (30 Nov): the read-aloud demo sentence is removed from the website.

- Offline "record now, finish later" (30 Nov, Android only): no internet -> `Speech.recordOffline` (m4a in filesDir/pending_audio) -> `PendingVisit` row (DB v4, migration moves the old PENDING visits; nothing wiped). Offline Hindi transcript is made from the saved file after she stops (Android 13+; a live recognizer beside the recorder would silence it) -> `OfflineDangerCheck` -> "possible danger" alert. `SyncWorker` transcribes (Sarvam / Gemini audio / offline text) and fills; `PendingScreens.kt` = "अधूरी विज़िट" list + finish screen. State rules in `logic/Pending.kt`, tests in `PendingTest`. "Simulate offline" is a switch in the Home debug panel (there is no settings screen). Migration checked on a copy of the phone's real database; live Gemini m4a checked from the PC. Debug APK installed 30 Nov; **the on-phone walk-through is not done yet.**

- Submission prep (30 Nov): demo-sentence buttons back on the web home, README rewritten, deck PDF in docs/, HIV mentions removed from saved text. Judge path checked from a fresh clone with no keys (docker up, three demos, reload, down/up). The APK for GitHub Releases is built from a clean clone so no key is inside: `build/submission/asha-voice-diary.apk`. Never upload `app/build/outputs/apk/release/app-release.apk` built here: it contains the key.

## Next
1. User speaks the test sentences on the phone and reports failures (Checkpoint 1 follow-up).
2. On "go": Phase 2 (phone screenshots, Reset demo village, Demo Mode, `DEMO-SCRIPT.md`, `scripts\record-demo.ps1`).
3. Then Phase 3 (read-back sheet, Hindi labels, header, cards, worst-case data) and Phase 4 (`PITCH.md`).

## Open
- Phone still has old demo data (Kavita Singh) until Reset demo village exists.
- Offline Hindi speech pack not installed on the phone (needed for the airplane-mode test).
- Restart beep between pauses: not yet checked by ear.
- `ARCHITECTURE.md` does not exist.

## Setup reminders
- **Submission build (no debug panel):** `.\gradlew.bat assembleRelease` then `adb install -r appuild\outputspk
eleasepp-release.apk`. Signed with the local debug key (fine for the hackathon; use a real keystore for Play Store). `assembleDebug` keeps the debug panel for development.
- Keys in `local.properties` (git-ignored): `AI_PROVIDER`, `GEMINI_API_KEY`, `GEMINI_MODEL`, optional `ANTHROPIC_API_KEY`, `SARVAM_API_KEY`.
- Phone: wireless adb (`adb mdns services`, then `adb connect <ip:port>`), `ADB_LIBUSB=1`, install with `adb install -r`.
