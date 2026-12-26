# Sparky Island flagship redesign spec
Source: HTML prototype supplied as an HTML prototype. Match design language in native Android, do not embed WebView/Tailwind.

Tokens: studio #05070A, obsidian #0F141C, elevated #161D28, emerald #22D38B, deep #10B981, amber #F59E0B, glass border white 8%, specular white 14%, spring cubic-bezier(0.22,1,0.36,1), Inter-like typography (system sans if Inter not bundled).
Island: pure OLED #000000, absorbs punch-hole, morph width/height/radius 460ms spring, shadow, 1px white 7% border.
States: off 24dp hidden; idle 118x36; reminder pill 256x38; music pill 238x38; expanded reminder 342x256 r30; voice reply 342x274 r30 emerald border; music expanded 342x186 r30; toast 214x40. Scale responsively for Fold portrait/landscape, large text.
Pill layout: avatar left of camera, content right of camera, amber 5m chip reminder, music equalizer right, idle breathing emerald dot.
Expanded reminder: top clears camera, avatar + Muse · Reminder, amber Leave in 5m chip, collapse, headline 20sp, body, one primary emerald Done, Snooze 10m secondary, Open icon, integrated reply dock with mic button, Reply to Sparky..., keyboard icon. Exclude app is long-press header or Apps settings, never a visible popup footer.
Voice reply: Replying to context, close, 7-bar emerald waveform, Listening/Re-speak, transcript card, Edit Text secondary, Send in Muse primary but honest label Open Muse to send if not truly sent.
Music expanded: album/avatar tile, title/artist, collapse, progress, times, prev/play/next.
Companion app: obsidian cards r24, hero avatar emblem, Running · On-Device, master toggle, Test Reminder/Open Muse quiet pills; Setup progress pill, completed rows recede, incomplete mic highlighted with Enable, all-done collapse; privacy chips No Internet/On-Device Only/No Accessibility API + accordion; Quick Customization toggles wrap camera, music visualizer, auto-collapse 8s; Apps exclusion and debug remain accessible without ruining hierarchy.
Rules: one primary emerald CTA per view, progressive setup, no double-card clutter, no tofu, no clipping, actual Muse avatar likeness in circular emblem, battery-safe motion only while visible/active, no polling/wake locks/continuous animation screen-off, no INTERNET/Accessibility.
