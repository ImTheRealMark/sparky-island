package com.sparky.island;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.Locale;

/** Pure logic: colour rotation, gesture mapping, notification classification. Unit tested. */
public final class Logic {
    private Logic() {}

    public static final String[] COLOUR_NAMES = {
        "Electric blue", "Emerald", "Crimson", "Burnt orange", "Purple", "Teal", "Gold"
    };
    public static final int[] COLOURS = {
        0xFF2563EB, 0xFF10B981, 0xFFDC2626, 0xFFEA580C, 0xFF7C3AED, 0xFF0D9488, 0xFFD97706
    };
    // Emerald week began Monday 21 Dec 2026; rotation advances each Monday.
    private static final LocalDate EMERALD_MONDAY = LocalDate.of(2026, 12, 21);

    public static int colourIndexForDate(LocalDate date) {
        LocalDate monday = date.with(DayOfWeek.MONDAY);
        long weeks = ChronoUnit.WEEKS.between(EMERALD_MONDAY, monday);
        return (int) Math.floorMod(1 + weeks, COLOUR_NAMES.length);
    }

    public enum GestureAction { VOICE, KEYBOARD }

    /** Notifications always arrive as a pill. The user taps to expand. */
    public static boolean shouldAutoExpandOnArrival(Kind kind, boolean ongoing,
            boolean testReminder) {
        return false;
    }

    /** Once the user expands a popup it stays open until they act. */
    public static final boolean DEFAULT_AUTO_COLLAPSE = false;
    public static long autoCollapseMs(boolean ignoredLegacySetting) { return 0L; }

    // ---- Pill touch gestures (pure, unit tested) ----

    /**
     * Single tap must expand immediately on finger-up. It must never wait
     * for double-tap confirmation: that delay made the pill feel broken,
     * and a second impatient tap was then classified as double-tap reply
     * instead of expand. Double-tap is therefore recognised after the
     * first tap has already expanded: tap, tap quickly = expand, then the
     * remapped double-tap reply action.
     */
    public enum TapGesture { NONE, SINGLE_TAP, DOUBLE_TAP, LONG_PRESS,
        SWIPE_SNOOZE, SWIPE_EXPAND, DRAG_CALIBRATE }

    public static final long TAP_MAX_MS = 400L;
    public static final long DOUBLE_TAP_WINDOW_MS = 350L;
    public static final long LONG_PRESS_MS = 450L;
    public static final float TAP_SLOP_DP = 18f;
    /** Invisible touch ring around the island window, each side. */
    public static final int TOUCH_PAD_DP = 12;

    public static boolean isTap(long durationMs, float dxDp, float dyDp) {
        return durationMs >= 0 && durationMs <= TAP_MAX_MS
                && Math.hypot(dxDp, dyDp) <= TAP_SLOP_DP;
    }

    public static boolean isDoubleTap(long previousTapUpMs, long downMs) {
        long gap = downMs - previousTapUpMs;
        return previousTapUpMs > 0 && gap >= 0 && gap <= DOUBLE_TAP_WINDOW_MS;
    }

    public static boolean longPressDue(long downMs, long nowMs,
            float dxDp, float dyDp) {
        return nowMs - downMs >= LONG_PRESS_MS
                && Math.hypot(dxDp, dyDp) <= TAP_SLOP_DP;
    }

    /** Swipe away snoozes; swipe down expands. Pill states only in service. */
    public static TapGesture swipeGesture(float dxDp, float dyDp) {
        if (Math.abs(dxDp) > 70f || dyDp < -60f) return TapGesture.SWIPE_SNOOZE;
        if (dyDp > 60f) return TapGesture.SWIPE_EXPAND;
        return TapGesture.NONE;
    }

    /**
     * Gesture decided on finger-up. Calibration drag exists only in
     * calibration mode; outside it the same movement is a swipe or nothing,
     * never a drag. Long-press is fired by timer while finger is down and
     * suppresses the tap on release.
     */
    public static TapGesture gestureOnUp(long downMs, long upMs,
            float dxDp, float dyDp, long previousTapUpMs,
            boolean calibrateMode, boolean longPressFired, boolean swipeFired) {
        if (calibrateMode) return TapGesture.DRAG_CALIBRATE;
        if (longPressFired || swipeFired) return TapGesture.NONE;
        TapGesture swipe = swipeGesture(dxDp, dyDp);
        if (swipe != TapGesture.NONE) return swipe;
        if (!isTap(upMs - downMs, dxDp, dyDp)) return TapGesture.NONE;
        return isDoubleTap(previousTapUpMs, downMs)
                ? TapGesture.DOUBLE_TAP : TapGesture.SINGLE_TAP;
    }

    /** Window top for a desired visual island top, given the touch ring. */
    public static int windowYForVisualTopDp(int visualTopDp) {
        return visualTopDp - TOUCH_PAD_DP;
    }

    public static int visualTopForWindowYDp(int windowYDp) {
        return windowYDp + TOUCH_PAD_DP;
    }

    /** Remap rule: long-press and double-tap always hold opposite actions. */
    public static GestureAction other(GestureAction a) {
        return a == GestureAction.VOICE ? GestureAction.KEYBOARD : GestureAction.VOICE;
    }

    public enum Kind {
        CALL("Call", "☎"), TIMER("Timer", "◷"), MUSIC("Music", "♪"),
        NAVIGATION("Navigation", "➤"), DOWNLOAD("Download", "⬇"),
        DELIVERY("Delivery", "▣"), RIDE("Ride", "●"), SCORE("Score", "★"),
        WORKOUT("Workout", "♥"), MESSAGE("Message", "✉"),
        MUSE("Muse", "⚡"), ALERT("Alert", "!"), GENERAL("Notification", "●");
        public final String label; public final String glyph;
        Kind(String label, String glyph) { this.label = label; this.glyph = glyph; }
    }

    public static Kind classify(String pkg, String category, String title, String text) {
        String p = lower(pkg), c = lower(category), t = lower(title) + " " + lower(text);
        if (p.equals("com.facebook.aura") || p.contains("muse")) return Kind.MUSE;
        if (c.equals("call") || t.contains("incoming call") || t.contains("ongoing call")) return Kind.CALL;
        if (c.equals("alarm") || t.contains("timer") || t.contains("stopwatch")) return Kind.TIMER;
        if (c.equals("transport") || p.contains("music") || p.contains("spotify")
                || p.contains("youtube.music")) return Kind.MUSIC;
        if (c.equals("navigation") || p.contains("maps") || t.contains("turn left")
                || t.contains("turn right") || t.contains("head north") || t.contains("head south")) return Kind.NAVIGATION;
        if (c.equals("progress") || t.contains("downloading") || t.contains("uploading")) return Kind.DOWNLOAD;
        if (containsAny(t, "out for delivery", "delivered", "parcel", "your order", "arriving today")) return Kind.DELIVERY;
        if (containsAny(p, "uber", "lyft", "bolt") || containsAny(t, "driver is", "your ride", "pickup")) return Kind.RIDE;
        if (c.equals("workout") || containsAny(p, "fit", "strava", "garmin", "health")
                || containsAny(t, "workout", "pace", "heart rate")) return Kind.WORKOUT;
        if (containsAny(t, "full time", "half time", "goal!", "kick-off", "kick off")) return Kind.SCORE;
        if (c.equals("msg") || c.equals("message")) return Kind.MESSAGE;
        return Kind.GENERAL;
    }

    // ---- Notification content extraction (pure, unit tested) ----

    /** What the card/quick-reply should show first. */
    public static final class Content {
        public final String headline;   // sender / reminder / message, never just the app name if avoidable
        public final String body;       // message/reminder text, may be empty
        public final String context;    // conversation/app context line, may be empty
        public final boolean detailKnown;
        public Content(String headline, String body, String context, boolean detailKnown) {
            this.headline = headline; this.body = body; this.context = context;
            this.detailKnown = detailKnown;
        }
    }

    /** All text-bearing fields recovered from a notification and its public version. */
    public static final class Raw {
        public String appLabel = "", title = "", titleBig = "", bigText = "", text = "";
        public String subText = "", summaryText = "", infoText = "", conversationTitle = "";
        public String lastSender = "", lastMessage = "", textLines = "", ticker = "";
        public String publicTitle = "", publicTitleBig = "", publicBigText = "", publicText = "";
        public String publicSubText = "", publicSummaryText = "", publicInfoText = "";
        public String publicConversationTitle = "", publicSender = "", publicMessage = "";
        public String publicTextLines = "", publicTicker = "";
        public final List<String> customTitles = new ArrayList<>();
        public final List<String> customTexts = new ArrayList<>();
        public final List<String> actionTitles = new ArrayList<>();
    }

    public static Content extractContent(String appLabel, String title, String bigText,
            String text, String subText, String summaryText, String conversationTitle,
            String lastSender, String lastMessage, String textLines) {
        Raw r = new Raw();
        r.appLabel = appLabel; r.title = title; r.bigText = bigText; r.text = text;
        r.subText = subText; r.summaryText = summaryText;
        r.conversationTitle = conversationTitle; r.lastSender = lastSender;
        r.lastMessage = lastMessage; r.textLines = textLines;
        return extractContent(r);
    }

    /**
     * Priority: MessagingStyle sender+message, conversation title, title/body,
     * public-version equivalents, then text-like custom extras. Generic app
     * names and message counts never beat real text in another field.
     */
    public static Content extractContent(Raw r) {
        if (r == null) r = new Raw();
        String app = clean(r.appLabel);
        String sender = firstUseful(app, r.lastSender, r.publicSender);
        String message = firstUseful(app, r.lastMessage, r.publicMessage);
        String convo = firstUseful(app, r.conversationTitle, r.publicConversationTitle);
        String title = firstUseful(app, r.title, r.publicTitle);
        String titleBig = firstUseful(app, r.titleBig, r.publicTitleBig);
        List<String> bodyCandidates = new ArrayList<>();
        addAll(bodyCandidates, r.bigText, r.publicBigText, r.text, r.publicText,
                r.infoText, r.publicInfoText, r.textLines, r.publicTextLines,
                r.summaryText, r.publicSummaryText, r.subText, r.publicSubText);
        bodyCandidates.addAll(r.customTexts);
        addAll(bodyCandidates, r.ticker, r.publicTicker);
        String body = firstUseful(app, bodyCandidates.toArray(new String[0]));

        if (!sender.isEmpty() && !message.isEmpty()) {
            String ctx = !convo.isEmpty() && !convo.equalsIgnoreCase(sender) ? convo : app;
            return new Content(sender, message, ctx, true);
        }
        if (!message.isEmpty() && title.isEmpty() && convo.isEmpty()) {
            return new Content(message, "", app, true);
        }
        if (!convo.isEmpty() && !body.isEmpty() && !body.equalsIgnoreCase(convo)) {
            return new Content(convo, body, app, true);
        }
        if (!title.isEmpty()) {
            if (body.equalsIgnoreCase(title)) body = firstUseful(app, titleBig);
            if (body.equalsIgnoreCase(title)) body = "";
            return new Content(title, body, app, true);
        }
        if (!convo.isEmpty()) return new Content(convo, body, app, true);
        if (!titleBig.isEmpty()) {
            if (body.equalsIgnoreCase(titleBig)) body = "";
            return new Content(titleBig, body, app, true);
        }
        for (String customTitle : r.customTitles) {
            String ct = clean(customTitle);
            if (!ct.isEmpty() && !isGeneric(ct, app)) {
                if (body.equalsIgnoreCase(ct)) body = "";
                return new Content(ct, body, app, true);
            }
        }
        if (!body.isEmpty()) return new Content(body, "", app, true);
        if (!message.isEmpty()) return new Content(message, "", app, true);
        String name = app.isEmpty() ? "Notification" : app;
        return new Content(name + " notification",
                "No message text was included in the notification.", app, false);
    }

    /** Decision for notifications that should not become a card. */
    /**
     * Generic assistant progress text, e.g. "Sparky is working on your
     * request". These updates must never become popup cards or re-expand
     * anything. Real messages/reminders with useful extra content are kept.
     */
    public static boolean isTransientStatus(Kind kind, String pkg, String headline,
            String body, String category, boolean ongoing) {
        String text = (clean(headline) + " " + clean(body)).trim()
                .toLowerCase(Locale.UK)
                .replaceAll("[^a-z0-9 ]", " ")
                .replaceAll("\\s+", " ").trim();
        if (text.isEmpty()) return false;
        boolean assistant = kind == Kind.MUSE || lower(pkg).contains("aura")
                || lower(pkg).contains("muse") || text.contains("sparky")
                || text.contains("muse");
        if (!assistant && !ongoing) return false;
        String[] phrases = {
            "working on your request", "working on it", "still working",
            "is working", "thinking", "processing your request", "processing",
            "generating a response", "generating response", "preparing a response",
            "preparing your response", "typing", "please wait", "in progress",
            "working on your message", "looking into it"
        };
        boolean statusPhrase = false;
        for (String phrase : phrases) {
            if (text.equals(phrase) || text.startsWith(phrase + " ")
                    || text.contains(" " + phrase + " ") || text.endsWith(" " + phrase)) {
                statusPhrase = true;
                break;
            }
        }
        if (!statusPhrase) return false;
        // Keep real content that merely mentions work in a fuller message.
        if (text.length() > 90) return false;
        String[] useful = {"bag", "leave", "reminder", "done", "finished",
            "ready", "reply", "message from", "call", "door", "minutes"};
        for (String word : useful) if (text.contains(word)) return false;
        return true;
    }

    public enum IgnoreReason { NONE, OWN_PACKAGE, GROUP_SUMMARY_WITH_CHILD,
        GENERIC_ONGOING_SERVICE, MUTED, EXCLUDED, PRESET, TRANSIENT_STATUS }

    public static IgnoreReason ignoreReason(boolean ownPackage, boolean muted,
            boolean groupSummary, boolean hasGroupChild, boolean ongoing,
            String category, boolean detailKnown) {
        return ignoreReason(ownPackage, muted, false, false, groupSummary,
                hasGroupChild, ongoing, category, detailKnown);
    }

    public static IgnoreReason ignoreReason(boolean ownPackage, boolean muted,
            boolean excluded, boolean presetBlocked,
            boolean groupSummary, boolean hasGroupChild, boolean ongoing,
            String category, boolean detailKnown) {
        return ignoreReason(ownPackage, muted, excluded, presetBlocked,
                groupSummary, hasGroupChild, ongoing, category, detailKnown, false);
    }

    public static IgnoreReason ignoreReason(boolean ownPackage, boolean muted,
            boolean excluded, boolean presetBlocked,
            boolean groupSummary, boolean hasGroupChild, boolean ongoing,
            String category, boolean detailKnown, boolean transientStatus) {
        if (ownPackage) return IgnoreReason.OWN_PACKAGE;
        if (transientStatus) return IgnoreReason.TRANSIENT_STATUS;
        if (excluded) return IgnoreReason.EXCLUDED;
        if (presetBlocked) return IgnoreReason.PRESET;
        if (muted) return IgnoreReason.MUTED;
        if (groupSummary && hasGroupChild) return IgnoreReason.GROUP_SUMMARY_WITH_CHILD;
        String c = lower(category);
        if (ongoing && !detailKnown && (c.equals("service") || c.equals("status")
                || c.equals("progress") || c.equals("system"))) {
            return IgnoreReason.GENERIC_ONGOING_SERVICE;
        }
        return IgnoreReason.NONE;
    }

    // ---- Easy app exclusion (pure, unit tested) ----

    /** Toggle one package in the excluded set; returns a new set (undo = toggle again). */
    public static Set<String> toggleExcluded(Set<String> excluded, String pkg) {
        Set<String> out = new LinkedHashSet<>();
        if (excluded != null) for (String p : excluded) out.add(lower(p));
        String key = lower(pkg);
        if (!key.isEmpty()) {
            if (out.contains(key)) out.remove(key); else out.add(key);
        }
        return out;
    }

    public static boolean isExcluded(Set<String> excluded, String pkg) {
        return excluded != null && pkg != null && excluded.contains(lower(pkg));
    }

    public static boolean isSystemPackage(String pkg) {
        String p = lower(pkg);
        return p.equals("android") || p.startsWith("com.android.")
                || p.startsWith("com.samsung.") || p.startsWith("com.sec.")
                || p.equals("com.google.android.gms")
                || p.equals("com.google.android.gsf");
    }

    /** Preset quick toggles: system/status, music, only messages/reminders. */
    public static boolean presetBlocks(Kind kind, String pkg, String category,
            boolean excludeSystem, boolean excludeMusic, boolean onlyMessagesReminders) {
        String c = lower(category);
        if (excludeSystem && (isSystemPackage(pkg)
                || c.equals("service") || c.equals("status") || c.equals("system"))) {
            return true;
        }
        if (excludeMusic && kind == Kind.MUSIC) return true;
        if (onlyMessagesReminders) {
            return !(kind == Kind.MESSAGE || kind == Kind.MUSE
                    || kind == Kind.CALL || kind == Kind.TIMER || kind == Kind.ALERT);
        }
        return false;
    }

    public static boolean isSensitiveDebugKey(String key) {
        String k = lower(key);
        return k.contains("token") || k.contains("password") || k.contains("secret")
                || k.contains("auth") || k.contains("credential") || k.contains("cookie");
    }

    public static String truncateDebug(String value, int max) {
        String v = value == null ? "" : value.replace('\n', ' ').replace('\r', ' ').trim();
        if (v.length() <= max) return v;
        return v.substring(0, Math.max(0, max - 1)) + "…";
    }

    private static boolean isGeneric(String value, String app) {
        String v = clean(value).toLowerCase(Locale.UK);
        String a = clean(app).toLowerCase(Locale.UK);
        if (v.isEmpty() || v.equals(a) || v.equals("muse") || v.equals("sparky")
                || v.equals("sparky mnemos") || v.equals("sparky island")
                || v.equals("new message") || v.equals("you have a new message")
                || v.equals("new notification") || v.equals("message")
                || v.equals("notification") || v.equals("reply") || v.equals("open")
                || v.equals("mark as read") || v.equals("dismiss")) return true;
        if (v.matches("\\d+ (new )?(messages?|notifications?)")) return true;
        if (v.matches("(new )?message from (muse|sparky( mnemos)?)")) return true;
        if (v.matches("(muse|sparky( mnemos)?) (sent|replied|messaged)( you)?( a message)?")) return true;
        return !a.isEmpty() && (v.equals("new message from " + a)
                || v.equals(a + " notification"));
    }

    private static String firstUseful(String app, String... values) {
        for (String value : values) {
            String v = clean(value);
            if (!v.isEmpty() && !isGeneric(v, app)) return v;
        }
        return "";
    }

    private static void addAll(List<String> out, String... values) {
        for (String v : values) if (v != null) out.add(v);
    }

    private static String clean(String s) {
        return s == null ? "" : s.replaceAll("[ \t]+", " ").trim();
    }
    private static String firstNonEmpty(String... values) {
        for (String v : values) if (v != null && !v.isEmpty()) return v;
        return "";
    }

    // ---- Reply send route (pure, unit tested) ----

    public enum ReplyRoute { REMOTE_INPUT, OPEN_CLAUDE_TO_SEND, COPY_AND_OPEN }

    /**
     * RemoteInput is the only route that truly sends. Muse exposes no
     * public send API/intent, so share-to-Muse only fills the compose box:
     * it must be labelled "Open Muse to send", never presented as sent.
     * Copy+paste is an explicit last resort, not a silent success.
     */
    public static ReplyRoute replyRoute(boolean hasRemoteInput, boolean claudeShareAvailable) {
        if (hasRemoteInput) return ReplyRoute.REMOTE_INPUT;
        return claudeShareAvailable ? ReplyRoute.OPEN_CLAUDE_TO_SEND : ReplyRoute.COPY_AND_OPEN;
    }

    public static String sendButtonLabel(ReplyRoute route) {
        switch (route) {
            case REMOTE_INPUT: return "Send reply";
            case OPEN_CLAUDE_TO_SEND: return "Open Muse to send";
            default: return "Copy and open Muse";
        }
    }


    // ---- De-dupe / dismiss / snooze gate (pure, unit tested) ----

    public enum GateDecision { EXPAND, UPDATE_ONLY, SUPPRESS }

    /**
     * Stops the same notification popping up repeatedly. A notification is
     * identified by key + post time + content signature. The first post may
     * expand; identical re-posts (listener reconnect, active-notification
     * replay, app updating the same notification) are update-only and must
     * never re-expand a collapsed, dismissed or snoozed card. A genuinely
     * new post time or changed content may expand again, unless dismissed
     * or snoozed. Test cards are single-shot: once dismissed/snoozed they
     * stay gone until the user explicitly taps Test again with a new key.
     */
    public static final class ItemGate {
        private final Map<String, String> seenSignature = new HashMap<>();
        private final Map<String, Long> dismissedPostTime = new HashMap<>();
        private final Map<String, Long> snoozedUntil = new HashMap<>();

        public synchronized GateDecision decide(String key, long postTime,
                String signature, boolean expandRequested, long nowMs) {
            if (key == null || key.isEmpty()) return GateDecision.SUPPRESS;
            Long dismissed = dismissedPostTime.get(key);
            if (dismissed != null && postTime <= dismissed) return GateDecision.SUPPRESS;
            Long until = snoozedUntil.get(key);
            if (until != null && nowMs < until) {
                seenSignature.put(key, signatureOf(postTime, signature));
                return GateDecision.SUPPRESS;
            }
            String sig = signatureOf(postTime, signature);
            boolean duplicate = sig.equals(seenSignature.get(key));
            seenSignature.put(key, sig);
            if (!expandRequested) return GateDecision.UPDATE_ONLY;
            return duplicate ? GateDecision.UPDATE_ONLY : GateDecision.EXPAND;
        }

        public synchronized void markDismissed(String key, long postTime) {
            if (key == null) return;
            dismissedPostTime.put(key, Math.max(postTime,
                    dismissedPostTime.getOrDefault(key, 0L)));
            snoozedUntil.remove(key);
        }

        public synchronized void markSnoozed(String key, long untilMs) {
            if (key != null) snoozedUntil.put(key, untilMs);
        }

        public synchronized void clearSnooze(String key) {
            if (key != null) snoozedUntil.remove(key);
        }

        public synchronized boolean isSuppressed(String key, long postTime, long nowMs) {
            if (key == null) return true;
            Long dismissed = dismissedPostTime.get(key);
            if (dismissed != null && postTime <= dismissed) return true;
            Long until = snoozedUntil.get(key);
            return until != null && nowMs < until;
        }

        /** Forget seen/snooze only; dismissal survives notification removal
         *  so cancelling a notification cannot resurrect the same post. */
        public synchronized void forgetSeen(String key) {
            if (key == null) return;
            seenSignature.remove(key);
            snoozedUntil.remove(key);
        }

        /** External removal: a future re-post of the same key may show again. */
        public synchronized void removed(String key) {
            if (key == null) return;
            seenSignature.remove(key);
            dismissedPostTime.remove(key);
            snoozedUntil.remove(key);
        }

        private static String signatureOf(long postTime, String signature) {
            return postTime + "|" + (signature == null ? "" : signature);
        }
    }

    public static boolean isTestKey(String key) {
        return key != null && (key.equals("test") || key.startsWith("test-"));
    }


    // ---- Per-display position calibration (pure, unit tested) ----

    public enum DisplayBucket {
        COVER_PORTRAIT("cover_portrait", "Front screen · portrait"),
        COVER_LANDSCAPE("cover_landscape", "Front screen · landscape"),
        INNER_PORTRAIT("inner_portrait", "Inner screen · portrait"),
        INNER_LANDSCAPE("inner_landscape", "Inner screen · landscape");
        public final String key; public final String label;
        DisplayBucket(String key, String label) { this.key = key; this.label = label; }
        public boolean inner() { return this == INNER_PORTRAIT || this == INNER_LANDSCAPE; }
    }

    /** Fold cover vs inner by smallest width; orientation by aspect. */
    public static DisplayBucket displayBucket(int widthDp, int heightDp) {
        boolean inner = Math.min(widthDp, heightDp) >= 600;
        boolean landscape = widthDp > heightDp;
        if (inner) return landscape ? DisplayBucket.INNER_LANDSCAPE
                : DisplayBucket.INNER_PORTRAIT;
        return landscape ? DisplayBucket.COVER_LANDSCAPE
                : DisplayBucket.COVER_PORTRAIT;
    }

    public static final int OFFSET_X_RANGE = 260;
    public static final int OFFSET_Y_MAX = 240;

    /**
     * Clamp horizontal centre offset so the pill centre can reach a
     * punch-hole near either edge, even if the pill extends off-screen.
     * Only tappability is preserved: centre stays 24dp inside the screen.
     */
    public static int clampOffsetX(int offsetDp, int screenWidthDp) {
        int max = Math.max(0, screenWidthDp / 2 - 24);
        return Math.max(-max, Math.min(max, offsetDp));
    }

    public static int clampOffsetY(int offsetDp) {
        return Math.max(0, Math.min(OFFSET_Y_MAX, offsetDp));
    }

    public static int clampSizePercent(int size) {
        return Math.max(70, Math.min(140, size));
    }

    // ---- Custom avatar image (pure, unit tested) ----

    /** Stored custom avatar is centre-cropped square, at most this size. */
    public static final int AVATAR_MAX_PX = 512;

    /**
     * Power-of-two decode sample size so a huge photo/screenshot is never
     * decoded at full size just to become a small circular avatar. The
     * sampled image stays at least maxPx on its shorter side where the
     * source allows, so the centre crop is not upscaled from a thumbnail.
     */
    public static int avatarSampleSize(int width, int height, int maxPx) {
        if (width <= 0 || height <= 0 || maxPx <= 0) return 1;
        int sample = 1;
        while (Math.min(width, height) / (sample * 2) >= maxPx) {
            sample *= 2;
        }
        // Extremely wide/tall images: also cap the long side so decode
        // memory stays bounded even when the short side is small.
        while (Math.max(width, height) / sample > maxPx * 8) {
            sample *= 2;
        }
        return sample;
    }

    /** Centre square crop: {left, top, size}. Invalid sizes give zeros. */
    public static int[] avatarCentreCrop(int width, int height) {
        if (width <= 0 || height <= 0) return new int[]{0, 0, 0};
        int size = Math.min(width, height);
        return new int[]{(width - size) / 2, (height - size) / 2, size};
    }

    /**
     * EXIF orientation (android.media.ExifInterface values) to clockwise
     * rotation degrees. Mirrored orientations still report their rotation;
     * the store applies the mirror flip separately.
     */
    public static int avatarRotationDegrees(int exifOrientation) {
        switch (exifOrientation) {
            case 3: case 4: return 180;   // ROTATE_180 / FLIP_VERTICAL
            case 5: case 6: return 90;    // TRANSPOSE / ROTATE_90
            case 7: case 8: return 270;   // TRANSVERSE / ROTATE_270
            // Mirrored cases apply rotation then a horizontal flip.
            default: return 0;            // NORMAL / FLIP_HORIZONTAL / unknown
        }
    }

    /** True for EXIF orientations that also mirror the image. */
    public static boolean avatarMirrored(int exifOrientation) {
        return exifOrientation == 2 || exifOrientation == 4
                || exifOrientation == 5 || exifOrientation == 7;
    }

    /**
     * Custom avatar is used only when the user chose one and the private
     * copy still exists with content. Anything else falls back to the
     * bundled Sparky avatar; never a blank circle.
     */
    public static boolean shouldUseCustomAvatar(boolean chosen,
            boolean fileExists, long fileLength) {
        return chosen && fileExists && fileLength > 0;
    }

    private static boolean containsAny(String s, String... needles) {
        for (String n : needles) if (s.contains(n)) return true;
        return false;
    }
    private static String lower(String s) { return s == null ? "" : s.toLowerCase(Locale.UK); }
}
