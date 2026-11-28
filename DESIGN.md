# ASHA Voice Diary — design rules

Tokens live in `app/src/main/java/com/asha/voicediary/ui/Theme.kt` (`C`, `T`, `Motion`, `pressable`). Use them, never raw colours or sizes.

## Feel
Calm, trustworthy, a well-made paper notebook. Readable in sunlight on a ₹7,000 phone. The voice is the hero; the screen is a quiet companion.

## Rules
- **Colour:** warm paper background, white cards with a 1 dp hairline (`C.Line`); no drop shadows or gradients for decoration. Green (`C.Primary`) = normal or done, orange (`C.Accent`) = needs her, red (`C.Danger`) = danger only, never decoration.
- **Type:** the `T` scale only. No negative letter-spacing: it breaks Devanagari. Numbers use `T.Number` (tabular figures).
- **Icons:** every label has an emoji on an `IconChip`; tinting the chip, not the emoji, keeps them one family.
- **Touch:** targets ≥ 52 dp; everything pressable uses `pressable()` (0.97 scale, no ripple).
- **Motion:** ease-out (`Motion.EaseOut`) for enter/exit, never ease-in; UI ≤ 300 ms, sheets ≤ 500 ms;
  springs critically damped (`dampingRatio = 1f`) unless a fling carried momentum. Urgent things (danger screen) appear instantly.
- **Feedback:** haptics only on meaningful moments (mic start/stop, save, danger), fired on the same frame as the visual.
