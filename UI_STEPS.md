# UI redesign — step by step

Goal: calm, premium, trustworthy; readable in sunlight on a cheap phone; no "AI slop"
(no gradients for decoration, no ripple-everywhere Material look, no bouncy motion for its own sake).
Design rules live in `DESIGN.md`. Each step builds, installs and gets its own git commit,
so `git log --oneline` shows progress and any step can be rolled back.

## Library picks (pick-ui-library → Compose equivalent, zero new dependencies)
| Need | Emil's web pick | What we use in Compose |
|---|---|---|
| Springs, enter/exit, layout motion | motion | `animate*AsState`, `AnimatedContent`, `spring(dampingRatio = 1f)` |
| Animated numbers (₹ total, badges) | NumberFlow | per-digit `AnimatedContent` roll |
| Bottom sheet (read-back card) | Vaul | Material3 `ModalBottomSheet` |
| Toasts ("Saved", "Queued") | Sonner | one in-app toast composable, slides from bottom, swipe down to dismiss |
| Accessible primitives | base-ui | Compose foundation + semantics (already accessible) |
| Long lists | Virtuoso | `LazyColumn` (already used) |
| State | zustand | `StateFlow` in `AppVm` (already used) |

## Steps
- [x] **Step 1: Design tokens and shared pieces** (`ui/Theme.kt`, `DESIGN.md`)
      Warm paper palette, type scale (no negative tracking on Devanagari), the
      emil-design-eng motion curves, `pressable()` (scale 0.97 on press, no ripple), icon chips.
      Restyles every screen at once, because all of them use Label/BigButton/Card/Page.
      Check on the phone: cards are white on warm paper with a hairline edge; buttons shrink slightly when pressed.
- [x] **Step 2: Home and the mic hero** (apple-design, animate) — checked on phone 2026-11-28
      Mic ring follows the voice level with a critically damped spring; status text cross-fades between stages;
      2×2 tile grid with clear hierarchy; haptic tick on mic start/stop, in the same frame as the visual.
- [ ] **Step 3: Screen transitions** (choreograph, gestures)
      Forward slides in from the right, Back reverses it (same axis = spatial consistency), 280 ms ease-out;
      the danger screen appears instantly, with no animation, because it's urgent.
- [ ] **Step 4: Lists and visit cards** (choreograph)
      One staggered entrance per list (first 6 items, 30–60 ms, non-uniform); status pills
      (danger / pending / missing) instead of coloured lines of text.
- [ ] **Step 5: Animated numbers and money screen** (NumberFlow → digit roll)
      ₹ total and badges roll per digit; rate stepper; ANM verify becomes **hold to confirm**
      (2 s linear fill, 200 ms snap back on release) so it can't be tapped by accident.
- [ ] **Step 6: Read-back sheet and toast** (Vaul → ModalBottomSheet, Sonner → toast)
      During "Sahi hai?" a sheet shows the filled fields the app is reading aloud; "Saved ✅" and
      "Queued 🔄" toasts enter from the bottom and swipe down to dismiss.
- [ ] **Step 7: Break it** (break-ui)
      Worst-case data: long Hindi names, ₹1,00,000+, 99+ badges, font size 130 % and 200 %, small screens; fix what breaks.
- [ ] **Step 8: Motion audit and taste file** (review-animations, remove-animations, learn-taste)
      Remove anything that animates without a purpose; honour system "remove animations";
      write the corrections you made along the way into `DESIGN.md`.

## Each step
```powershell
cd D:\Projects\AshaVoiceDiary; .\gradlew.bat assembleDebug
$env:ADB_LIBUSB='1'; D:\AndroidSDK\platform-tools\adb.exe install -r app\build\outputs\apk\debug\app-debug.apk
git log --oneline     # one commit per finished step: "UI step N: ..."
```
