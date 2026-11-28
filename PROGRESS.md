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
- Keys in `local.properties` (git-ignored): `AI_PROVIDER`, `GEMINI_API_KEY`, `GEMINI_MODEL`, optional `ANTHROPIC_API_KEY`, `SARVAM_API_KEY`.
- Phone: wireless adb (`adb mdns services`, then `adb connect <ip:port>`), `ADB_LIBUSB=1`, install with `adb install -r`.
