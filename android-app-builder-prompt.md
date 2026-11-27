Build a native Android app called "ASHA Voice Diary": a voice-first visit logbook for ASHA workers, India's village health workers. Use Kotlin with Jetpack Compose, or Flutter if your builder needs it. It must run smoothly on cheap phones: Android 8+, 2 GB RAM.

The user is a woman in her 30s or 40s with patchy internet and limited reading or typing confidence. She speaks Hindi mixed with English words, with a regional accent. She must be able to use the whole app without typing.

Core promise: she describes a home visit once, out loud, and the app fills every record.

SCREENS
- Home: greeting "Namaste, Sunita ji", today's date, one huge round mic button, and three large icon tiles: "Aaj ke visit" (today's plan), "Mera paisa" (incentives), "Alerts".
- Patient list, visit history and monthly claim screens, pre-loaded with 10 made-up families in one village. No real names or ID numbers.
- Big text, large touch targets, an icon on every label, Hindi labels with English subtitles.
- A home-screen widget with just the mic button.

FIRST LAUNCH
Ask for microphone permission with a spoken Hindi explanation: "Aapki awaaz sunne ke liye mic ki permission chahiye."

VOICE FLOW, STEP BY STEP
1. She taps the mic. The phone vibrates and a live transcript appears. Recording stops after 2 seconds of silence or a second tap.
2. She speaks freely, for example: "Sunita Devi ke ghar gayi thi, saat mahine ki pregnant hai, BP 150 by 100 hai, pairon mein sujan hai, iron ki goli khatam ho gayi."
3. Transcribe with a speech-to-text API that handles Hindi and code-mixed Hinglish (Sarvam AI or OpenAI Whisper). Offline, fall back to Android's built-in SpeechRecognizer with locale "hi-IN".
4. Send the transcript to an LLM that returns strict JSON: patient name (fuzzy-matched to the patient list), visit type (pregnancy check, after-delivery check, newborn visit, child vaccination, other), pregnancy month, BP, weight, haemoglobin, symptoms, medicines given or missing, vaccines given, and next visit date. Mark each field filled, missing or uncertain.
5. If a required field is missing, ask one short question aloud at a time, such as "Sunita ji ka wazan kitna tha?", and fill it from her answer. Ask at most 3 questions, then save and flag the rest.
6. Read back a one-line summary using Android TextToSpeech in Hindi: "Sunita Devi, saat mahine, BP 150 by 100, sujan hai, iron ki goli chahiye. Sahi hai?"
7. "Haan", "sahi hai" or "theek hai" saves it. A correction like "nahi, BP 140 tha" changes only that field, then reads back again.
8. On save, update every view from that one record: pregnancy register, visit register, due list and monthly incentive claim. Show a big green tick and say "Save ho gaya."

DANGER SIGNS (fixed rules in code, never the LLM)
Trigger on: BP 140/90 or higher in pregnancy; high BP with swelling, headache or blurred vision; bleeding in pregnancy; a newborn not feeding, with fever, cold to touch, breathing fast or yellow skin; haemoglobin under 7. Show a red full-screen alert, vibrate strongly, and say: "Yeh khatre ka sanket hai. Aaj hi ANM didi ko batayein ya 108 bulayein." Add two giant buttons, "ANM ko call karo" and "108 call karo", that open the phone dialer. Never diagnose; always advise referral.

OTHER VOICE COMMANDS
- "Aaj kiske ghar jaana hai?" reads out today's due visits: pregnancy checks due, overdue vaccines, and newborn visits on days 3, 7, 14, 21, 28 and 42.
- "Is mahine kitna paisa banega?" reads out this month's incentive total by activity, from an editable rate table, and opens a claim form the supervising nurse (ANM) can verify.
- A morning notification: "Aaj 4 visit baaki hain", which reads the list aloud when tapped.

ACCENTS AND MIXED LANGUAGE
- Tell the LLM that input mixes Hindi, English and regional words and may contain transcription errors. Include a glossary: "sujan" (swelling), "khoon ki kami" (anaemia), "teeka" (vaccine), "pet dard" (stomach pain), "bukhar" (fever), "doodh nahi pee raha" (not feeding).
- Normalise numbers spoken any way: "dedh sau by sau", "150 over 100", "ek sau pachaas".
- Match names phonetically (Sunita, Suneeta, Sunitha). If two patients match, ask: "Sunita Devi ya Sunita Kumari?"
- If audio is unclear, ask her to repeat only that part.
- Hindi by default; a setting adds other Indian languages where supported.

OFFLINE AND RELIABILITY
- Store everything, including audio, in a local Room database so nothing is lost offline.
- Queue voice notes and sync with WorkManager when internet returns, with a "sync pending" badge.
- Nothing AI-filled is saved without her spoken confirmation.
- Show "Sun rahi hoon..." while processing.

Deliver an installable APK with the demo data, the full voice loop, the danger-sign alert, the daily plan and the incentive screen.
