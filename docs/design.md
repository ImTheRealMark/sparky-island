# Sparky Island flagship redesign spec
Source: HTML prototype supplied as an HTML prototype. Match design language in native Android, do not embed WebView/Tailwind.

Tokens: studio #05070A, obsidian #0F141C, elevated #161D28, emerald #22D38B, deep #10B981, amber #F59E0B, glass border white 8%, specular white 14%, spring cubic-bezier(0.22,1,0.36,1), Inter-like typography (system sans if Inter not bundled).
Island: pure OLED #000000, absorbs punch-hole, morph width/height/radius 460ms spring, shadow, 1px white 7% border.
States: off hidden; idle 118x38; reminder pill 264x40 growing to 332 for long titles; music pill 248x40; expanded reminder 356 wide r36, height measured; voice reply 356 wide r36; music expanded 356 wide r36; toast 214x42. Scale responsively for Fold portrait/landscape, large text.
Pill layout: avatar left, headline immediately beside it and ellipsizing inside its weighted slot, amber 5m chip far right, music equalizer right, idle breathing emerald dot. No camera spacer pushing text into the right half.
Expanded reminder: top clears camera, large 56dp circular emblem, Muse · Reminder with amber ● in 5m pill below, Open pill and circular X top-right, headline 26sp, body 16sp, equal-width 56dp Done and Snooze pills, 64dp reply dock with keyboard icon left, Reply to Muse... prompt, large emerald-ring mic right. Exclude app is long-press header or Apps settings, never a visible popup footer.
Voice reply: Replying to context, close, 7-bar emerald waveform, Listening/Re-speak, transcript card, Edit Text secondary, Send in Muse primary but honest label Open Muse to send if not truly sent.
Music expanded: album/avatar tile, title/artist, collapse, progress, times, prev/play/next.
Companion app: obsidian cards r24, hero avatar emblem, Running · On-Device, master toggle, Test Reminder/Open Muse quiet pills; Setup progress pill, completed rows recede, incomplete mic highlighted with Enable, all-done collapse; privacy chips No Internet/On-Device Only/No Accessibility API + accordion; Quick Customization toggles wrap camera, music visualizer, auto-collapse 8s; Apps exclusion and debug remain accessible without ruining hierarchy.
Behaviour: identical notification re-posts de-duplicated by key/post time/content; dismissed and snoozed cards never re-expand; test reminder single-shot and never resurrected by restart/boot.
Rules: one primary emerald CTA per view, progressive setup, no double-card clutter, no tofu, no clipping, actual Muse avatar likeness in circular emblem, battery-safe motion only while visible/active, no polling/wake locks/continuous animation screen-off, no INTERNET/Accessibility.

Position calibration: front/cover and inner displays saved separately per orientation; horizontal range ±260dp clamped only to keep pill centre tappable, pill may extend off-screen to reach the punch-hole; drag-to-position calibration with Save/Reset per screen.
