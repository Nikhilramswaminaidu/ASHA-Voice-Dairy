# ASHA Voice Diary — build & test steps

Each step is a layer you can test on the phone on its own. All code is already written; work through the
steps in order and tick them off.

## Status (2026-11-27)
- All features coded; `assembleDebug` builds; 7 unit tests pass.
- Installed and running on the Motorola Edge 60 Pro (Android 17) over Wi-Fi debugging, no crash.
- Verified: home screen, permissions, offline queue ("सिंक बाकी: 1").
- **Next:** add SARVAM_API_KEY and ANTHROPIC_API_KEY to `local.properties`, rebuild, reinstall, then Step 4.
  The Claude extraction path has never run yet.

## Install on the phone (Motorola, Wi-Fi debugging)
```powershell
$env:ADB_LIBUSB='1'
D:\AndroidSDK\platform-tools\adb.exe mdns services          # shows phone IP:port
D:\AndroidSDK\platform-tools\adb.exe connect <IP:port>
cd D:\Projects\AshaVoiceDiary; .\gradlew.bat assembleDebug
D:\AndroidSDK\platform-tools\adb.exe install -r app\build\outputs\apk\debug\app-debug.apk
```
(`gradlew installDebug` loses the phone on this PC; use `adb install`.)

---

## Step 1 — Data + screens (no keys needed) ✅ verified on phone
Layer: `data/Db.kt` (Room, 12 demo patients in 10 families, rates), `MainActivity.kt` (screens).
- [ ] Home shows "नमस्ते, सुनीता जी", today's date, big mic, tiles with badges (8 due, ₹250)
- [ ] परिवार / Patients: 12 people with 🤰👶🧒 icons and months/days
- [ ] रजिस्टर / Visit register: 5 old demo visits; "गर्भ / Pregnancy" chip filters
- [ ] 🌐 button cycles languages

## Step 2 — Fixed rules (no phone needed)
Layer: `logic/Rules.kt` — danger signs, name matching, haan/nahi, due list, incentives, read-back.
- [ ] `.\gradlew.bat testDebugUnitTest` → 7 tests pass (passing now)

## Step 3 — Voice in/out (no keys needed)
Layer: `voice/Speech.kt` — Hindi TTS, Android SpeechRecognizer (offline), WAV recorder + silence stop.
- [ ] First launch speaks "Aapki awaaz sunne ke liye mic ki permission chahiye"
- [ ] Tap mic → phone vibrates, live words appear, stops after 2 s silence or second tap
- [ ] Without keys the visit goes to "🔄 सिंक बाकी" (sync pending) and the phone says so (seen working)
- [ ] Offline safety net: say "BP 150 by 100" → red alert even with no internet

## Step 4 — AI extraction + confirm loop (needs keys)
Put keys in `local.properties` (`SARVAM_API_KEY=`, `ANTHROPIC_API_KEY=`), rebuild, reinstall.
Layer: `logic/Forms.kt` (official registers from `assets/asha-forms.json`), `voice/Extractor.kt` (Claude Haiku 5.5 picks the form and fills its fields), `AppVm.kt` (the loop).
After each, open 📖 Register → tap the visit → every field of the official form is shown (✅ filled, ⚙️ computed, ❓ missing).
- [ ] **ANC (PW-2):** "Sunita ke ghar gayi thi, BP 150 by 100 hai, pairon mein sujan hai, iron ki sau goliyan di" → asks "Sunita Devi ya Sunita Kumari?" → "Devi" → asks weight in Hindi ("उनका वज़न कितना था?") → "pachpan kilo" → reads back → "nahi, BP 140 by 90 tha" → only BP changes → "haan" → red alert (high BP + swelling)
- [ ] **Delivery (PW-3):** "Kavita Singh ki delivery kal PHC mein hui, normal, beta hua, dhai kilo, turant roya, ek ghante mein doodh pilaya" → saved; Kavita becomes a mother and "Kavita ka beta" appears in 👪 Patients; low-weight advice is spoken
- [ ] **PNC / HBNC (PW-4):** "Anita ke ghar gayi, maa ko teen pad lag rahe, bacche ko bukhar hai 100 degree, doodh kam pee raha" → asks the remaining required newborn questions → red alert (baby fever / feeding)
- [ ] **HBYC:** "Golu ko dekha, wazan saade chhe kilo, MCP card mein peela, maa ka doodh pee raha, teeke poore" → saved with underweight advice
- [ ] **Eligible couple:** "Meena Kumari, mala-D goli le rahi hai, mahina nahi chhoota" → saved, Meena drops off today's plan
- [ ] **New pregnancy (PW-1):** "Naya registration, Priya, pati Mohan, umar 24, aakhri mahina 1 October ko" → asks mobile → saved; Priya appears as pregnant with EDD computed
- [ ] Tap the 🔄 sync-pending tile → the old queued note goes through the same loop

## Step 5 — Danger alert
- [ ] After Step 4's save: red full screen, strong vibration, spoken "Yeh khatre ka sanket hai…"
- [ ] "ANM को कॉल करो" opens the dialer with ANM_PHONE; "108 कॉल करो" opens 108
- [ ] ⚠️ Alerts tile lists the visit
- [ ] Newborn test: "Pooja ke bacche ko dekha, doodh nahi pee raha, bukhar hai" → alert

## Step 6 — Daily plan + morning notification
- [ ] Say "Aaj kiske ghar jaana hai?" → opens plan, reads the due list aloud
- [ ] 📋 screen: pregnancy checks due, newborn day 3/7/…/42 visits, overdue vaccines
- [ ] Notification at 8 AM "Aaj N visit baaki hain"; tapping it reads the list

## Step 7 — Incentives + claim
- [ ] Say "Is mahine kitna paisa banega?" → opens 💰 and reads the total by activity
- [ ] − / + changes a rate (no typing), totals update
- [ ] "ANM सत्यापन करें" marks the month verified

## Step 8 — Offline queue + widget
- [ ] Airplane mode with keys set: visit queued with its audio; turn internet back on → notification
      "N visit confirm karne baaki hain" (WorkManager transcribes the audio)
- [ ] Long-press home screen → Widgets → "ASHA Mic" → tapping it opens the app and starts listening

---

## Where things live
| Layer | File |
|---|---|
| Storage (single source of truth: `Visit`) | `app/src/main/java/com/asha/voicediary/data/Db.kt` |
| Fixed rules (never the LLM) | `.../logic/Rules.kt` + `app/src/test/.../RulesTest.kt` |
| Voice I/O | `.../voice/Speech.kt` |
| LLM extraction | `.../voice/Extractor.kt` |
| Voice loop + state | `.../AppVm.kt` |
| Screens | `.../MainActivity.kt` |
| Sync, morning reminder, widget | `.../Workers.kt` |

## Known limits
- Live words show only on the offline recognizer. With Sarvam it shows "Sun rahi hoon…" and then the
  transcript, because Sarvam's REST API returns text after recording ends.
- Questions and read-back are in Hinglish even when another language is picked (that setting changes
  speech-to-text and the TTS voice).
- Incentive rates are demo values, editable on the 💰 screen.
