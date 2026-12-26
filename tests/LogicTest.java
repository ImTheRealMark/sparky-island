import com.sparky.island.Logic;
import java.time.LocalDate;

public final class LogicTest {
    private static int passed;
    private static void check(boolean cond, String name) {
        if (!cond) throw new AssertionError("FAILED: " + name);
        passed++;
    }
    public static void main(String[] args) {
        // Colour rotation: emerald week of Mon 21 Dec 2026, crimson next Monday.
        check(Logic.colourIndexForDate(LocalDate.of(2026, 12, 21)) == 1, "emerald monday");
        check(Logic.colourIndexForDate(LocalDate.of(2026, 12, 26)) == 1, "emerald saturday");
        check(Logic.colourIndexForDate(LocalDate.of(2026, 12, 28)) == 2, "crimson next monday");
        check(Logic.colourIndexForDate(LocalDate.of(2026, 12, 14)) == 0, "electric blue week before");
        check(Logic.COLOUR_NAMES.length == 7, "seven colours");
        // Gesture remap keeps opposites.
        check(Logic.other(Logic.GestureAction.VOICE) == Logic.GestureAction.KEYBOARD, "voice other");
        check(Logic.other(Logic.GestureAction.KEYBOARD) == Logic.GestureAction.VOICE, "keyboard other");
        // Classification.
        check(Logic.classify("com.facebook.aura", null, "Sparky", "Bag") == Logic.Kind.MUSE, "muse");
        check(Logic.classify("com.android.dialer", "call", "Caller", "") == Logic.Kind.CALL, "call");
        check(Logic.classify("com.google.android.deskclock", "alarm", "Timer", "04:59") == Logic.Kind.TIMER, "timer");
        check(Logic.classify("com.spotify.music", "transport", "Song", "Artist") == Logic.Kind.MUSIC, "music");
        check(Logic.classify("com.google.android.apps.maps", "navigation", "Turn left", "") == Logic.Kind.NAVIGATION, "nav");
        check(Logic.classify("com.example.shop", null, "Parcel", "Out for delivery") == Logic.Kind.DELIVERY, "delivery");
        check(Logic.classify("com.example", "progress", "Downloading", "40%") == Logic.Kind.DOWNLOAD, "download");
        check(Logic.classify("com.example.chat", "msg", "Alex", "Hi") == Logic.Kind.MESSAGE, "message");
        check(Logic.classify("com.example", null, "Hello", "World") == Logic.Kind.GENERAL, "general");
        // Content extraction: useful content first, never just the app name.
        Logic.Content muse = Logic.extractContent("Muse", "Muse", "",
                "Bag by the door — leave in 5 minutes", "", "", "", "", "", "");
        check(muse.headline.contains("Bag by the door") && muse.detailKnown, "muse body headline");
        Logic.Content museTitle = Logic.extractContent("Muse", "Bag by the door", "",
                "Leave in 5 minutes", "", "", "", "", "", "");
        check(museTitle.headline.equals("Bag by the door")
                && museTitle.body.equals("Leave in 5 minutes"), "muse title+body");
        Logic.Content generic = Logic.extractContent("Muse", "Muse", "", "", "", "", "", "", "", "");
        check(!generic.detailKnown && generic.headline.equals("Muse notification")
                && generic.body.contains("No message text"), "generic honest");
        Logic.Content wa = Logic.extractContent("WhatsApp", "Family", "", "2 new messages",
                "", "", "Family", "Rachel", "Tea at 6?", "");
        check(wa.headline.equals("Rachel") && wa.body.equals("Tea at 6?")
                && wa.context.equals("Family"), "whatsapp messagingstyle");
        Logic.Content convo = Logic.extractContent("WhatsApp", "", "", "Tea at 6?",
                "", "", "Family", "", "", "");
        check(convo.headline.equals("Family") && convo.body.equals("Tea at 6?"), "conversation title");
        Logic.Content big = Logic.extractContent("Mail", "Invoice", "Full invoice text here",
                "Short", "", "", "", "", "", "");
        check(big.headline.equals("Invoice") && big.body.equals("Full invoice text here"), "bigtext priority");
        // Muse variants that previously fell through to the honest fallback.
        Logic.Raw info = new Logic.Raw();
        info.appLabel = "Muse"; info.title = "Muse";
        info.infoText = "Bag by the door, leave in 5 minutes";
        check(Logic.extractContent(info).headline.contains("Bag by the door"), "muse infoText");
        Logic.Raw titleBig = new Logic.Raw();
        titleBig.appLabel = "Muse"; titleBig.title = "Muse";
        titleBig.titleBig = "Reminder"; titleBig.text = "Bag by the door";
        Logic.Content tb = Logic.extractContent(titleBig);
        check(tb.headline.equals("Reminder") && tb.body.equals("Bag by the door"), "muse titleBig");
        Logic.Raw pub = new Logic.Raw();
        pub.appLabel = "Muse"; pub.title = "Muse";
        pub.publicTitle = "Muse"; pub.publicText = "Bag by the door";
        check(Logic.extractContent(pub).headline.equals("Bag by the door"), "muse publicVersion");
        Logic.Raw custom = new Logic.Raw();
        custom.appLabel = "Muse"; custom.title = "Muse";
        custom.customTexts.add("Bag by the door, leave in 5 minutes");
        check(Logic.extractContent(custom).headline.contains("Bag by the door"), "muse custom extra");
        Logic.Raw count = new Logic.Raw();
        count.appLabel = "Muse"; count.title = "Muse"; count.text = "1 new message";
        count.textLines = "Bag by the door";
        check(Logic.extractContent(count).headline.equals("Bag by the door"), "count loses to lines");
        Logic.Raw summaryOnly = new Logic.Raw();
        summaryOnly.appLabel = "Muse"; summaryOnly.title = "Muse";
        summaryOnly.summaryText = "Muse"; summaryOnly.subText = "Bag by the door";
        check(Logic.extractContent(summaryOnly).headline.equals("Bag by the door"), "generic summary skipped");
        Logic.Raw senderOnly = new Logic.Raw();
        senderOnly.appLabel = "Muse"; senderOnly.title = "Muse";
        senderOnly.lastSender = "Sparky"; senderOnly.text = "Bag by the door";
        check(Logic.extractContent(senderOnly).headline.equals("Bag by the door"), "sender alone no fake headline");
        // Ignore decisions: own status, group summary with child, generic service.
        check(Logic.ignoreReason(true, false, false, false, true, "service", true)
                == Logic.IgnoreReason.OWN_PACKAGE, "own ignored");
        check(Logic.ignoreReason(false, false, true, true, false, "msg", false)
                == Logic.IgnoreReason.GROUP_SUMMARY_WITH_CHILD, "summary with child ignored");
        check(Logic.ignoreReason(false, false, true, false, false, "msg", true)
                == Logic.IgnoreReason.NONE, "summary alone with detail kept");
        check(Logic.ignoreReason(false, false, false, false, true, "service", false)
                == Logic.IgnoreReason.GENERIC_ONGOING_SERVICE, "generic ongoing service ignored");
        check(Logic.ignoreReason(false, false, false, false, false, "msg", false)
                == Logic.IgnoreReason.NONE, "generic message kept for debug");
        check(Logic.isSensitiveDebugKey("android.authToken"), "sensitive debug key");
        check(Logic.truncateDebug("abcdef", 4).equals("abc…"), "truncate debug");
        // Reply route honesty.
        check(Logic.replyRoute(true, true) == Logic.ReplyRoute.REMOTE_INPUT, "remoteinput route");
        check(Logic.replyRoute(false, true) == Logic.ReplyRoute.OPEN_CLAUDE_TO_SEND, "claude share route");
        check(Logic.replyRoute(false, false) == Logic.ReplyRoute.COPY_AND_OPEN, "copy route");
        check(Logic.sendButtonLabel(Logic.ReplyRoute.REMOTE_INPUT).equals("Send reply"), "send label");
        check(Logic.sendButtonLabel(Logic.ReplyRoute.OPEN_CLAUDE_TO_SEND)
                .equals("Open Muse to send"), "open claude label");
        // Easy app exclusion: toggle, undo, presets, ignore decision.
        java.util.Set<String> ex = Logic.toggleExcluded(null, "com.example.Noisy");
        check(Logic.isExcluded(ex, "com.example.noisy"), "exclude toggle on");
        ex = Logic.toggleExcluded(ex, "com.example.noisy");
        check(!Logic.isExcluded(ex, "com.example.noisy") && ex.isEmpty(), "exclude undo toggle off");
        check(Logic.ignoreReason(false, false, true, false, false, false, false, "msg", true)
                == Logic.IgnoreReason.EXCLUDED, "excluded ignored");
        check(Logic.presetBlocks(Logic.Kind.MUSIC, "com.spotify.music", "transport",
                false, true, false), "preset exclude music");
        check(!Logic.presetBlocks(Logic.Kind.MESSAGE, "com.whatsapp", "msg",
                false, true, false), "preset music keeps messages");
        check(Logic.presetBlocks(Logic.Kind.GENERAL, "com.android.systemui", "status",
                true, false, false), "preset exclude system");
        check(Logic.presetBlocks(Logic.Kind.DOWNLOAD, "com.example", "progress",
                false, false, true), "only messages blocks download");
        check(!Logic.presetBlocks(Logic.Kind.MUSE, "com.facebook.aura", null,
                false, false, true), "only messages keeps muse");
        check(!Logic.presetBlocks(Logic.Kind.TIMER, "com.example.clock", "alarm",
                false, false, true), "only messages keeps timer");
        check(Logic.ignoreReason(false, false, false, true, false, false, false, "transport", true)
                == Logic.IgnoreReason.PRESET, "preset ignored");

        // De-dupe / dismiss / snooze gate: same card must not pop up repeatedly.
        Logic.ItemGate gate = new Logic.ItemGate();
        check(gate.decide("k1", 1000, "Bag|Leave", true, 1000) == Logic.GateDecision.EXPAND,
                "gate first post expands");
        check(gate.decide("k1", 1000, "Bag|Leave", true, 2000) == Logic.GateDecision.UPDATE_ONLY,
                "gate identical repost does not re-expand");
        check(gate.decide("k1", 1000, "Bag|Leave", false, 3000) == Logic.GateDecision.UPDATE_ONLY,
                "gate active replay update only");
        check(gate.decide("k1", 2000, "Bag|Leave", true, 4000) == Logic.GateDecision.EXPAND,
                "gate new post time expands");
        check(gate.decide("k1", 2000, "Bag|Leave now", true, 5000) == Logic.GateDecision.EXPAND,
                "gate changed content expands");
        gate.markDismissed("k1", 2000);
        check(gate.decide("k1", 2000, "Bag|Leave now", true, 6000) == Logic.GateDecision.SUPPRESS,
                "gate dismissed suppressed");
        check(gate.isSuppressed("k1", 2000, 6000), "gate dismissed isSuppressed");
        check(gate.decide("k1", 3000, "Bag|Again", true, 7000) == Logic.GateDecision.EXPAND,
                "gate newer post after dismiss expands");
        gate.markSnoozed("k2", 10000);
        check(gate.decide("k2", 1000, "Hi", true, 9000) == Logic.GateDecision.SUPPRESS,
                "gate snoozed suppressed");
        check(gate.decide("k2", 1000, "Hi", true, 10001) == Logic.GateDecision.UPDATE_ONLY,
                "gate snooze expiry alone does not expand duplicate");
        gate.clearSnooze("k2");
        check(!gate.isSuppressed("k2", 1000, 9000), "gate clear snooze");
        gate.removed("k1");
        check(gate.decide("k1", 2000, "Bag|Leave now", true, 8000) == Logic.GateDecision.EXPAND,
                "gate removed then repost expands");
        check(Logic.isTestKey("test") && Logic.isTestKey("test-123") && !Logic.isTestKey("k1"),
                "test key detection");

        // Transient Muse working/status updates never become popup cards.
        check(Logic.isTransientStatus(Logic.Kind.MUSE, "com.facebook.aura",
                "Sparky is working on your request", "", null, true), "working status ignored");
        check(Logic.isTransientStatus(Logic.Kind.MUSE, "com.facebook.aura",
                "Muse", "Sparky is working on your request...", "status", true),
                "working status body ignored");
        check(Logic.isTransientStatus(Logic.Kind.MUSE, "com.facebook.aura",
                "Thinking...", "", null, false), "thinking status ignored");
        check(Logic.isTransientStatus(Logic.Kind.MUSE, "com.facebook.aura",
                "Processing your request", "", null, true), "processing status ignored");
        check(Logic.isTransientStatus(Logic.Kind.GENERAL, "com.example.assistant",
                "Still working", "", "status", true), "still working ongoing ignored");
        check(!Logic.isTransientStatus(Logic.Kind.MUSE, "com.facebook.aura",
                "Bag by the door", "Leave in 5 minutes", null, false),
                "real muse reminder kept");
        check(!Logic.isTransientStatus(Logic.Kind.MUSE, "com.facebook.aura",
                "Finished working on your request", "Bag by the door, leave in 5 minutes",
                null, false), "finished useful muse kept");
        check(Logic.ignoreReason(false, false, false, false, false, false, true,
                "status", true, true) == Logic.IgnoreReason.TRANSIENT_STATUS,
                "debug decision transient status");

        // Pill-first, tap-expand, stay-open behaviour.
        for (Logic.Kind kind : Logic.Kind.values()) {
            check(!Logic.shouldAutoExpandOnArrival(kind, false, false),
                    "arrival pill first " + kind);
            check(!Logic.shouldAutoExpandOnArrival(kind, true, false),
                    "ongoing arrival pill first " + kind);
        }
        check(!Logic.shouldAutoExpandOnArrival(Logic.Kind.MUSE, false, true),
                "test reminder pill first");
        check(!Logic.DEFAULT_AUTO_COLLAPSE, "auto-collapse default off");
        check(Logic.autoCollapseMs(true) == 0 && Logic.autoCollapseMs(false) == 0,
                "expanded popup stays open, no timer");

        // Per-display position calibration.
        check(Logic.displayBucket(360, 820) == Logic.DisplayBucket.COVER_PORTRAIT, "bucket cover portrait");
        check(Logic.displayBucket(820, 360) == Logic.DisplayBucket.COVER_LANDSCAPE, "bucket cover landscape");
        check(Logic.displayBucket(720, 900) == Logic.DisplayBucket.INNER_PORTRAIT, "bucket inner portrait");
        check(Logic.displayBucket(900, 720) == Logic.DisplayBucket.INNER_LANDSCAPE, "bucket inner landscape");
        check(Logic.clampOffsetX(260, 360) == 156, "clamp x cover reaches near edge");
        check(Logic.clampOffsetX(-260, 360) == -156, "clamp x cover left");
        check(Logic.clampOffsetX(80, 360) == 80, "clamp x inside unchanged");
        check(Logic.clampOffsetX(260, 900) == 260, "clamp x inner range");
        check(Logic.clampOffsetY(-5) == 0 && Logic.clampOffsetY(999) == 240, "clamp y range");
        check(Logic.clampSizePercent(10) == 70 && Logic.clampSizePercent(999) == 140, "clamp size");

        // Pill tap expand: single tap fires immediately on finger-up,
        // never waits for double-tap confirmation.
        check(Logic.gestureOnUp(1000, 1120, 2, 1, 0, false, false, false)
                == Logic.TapGesture.SINGLE_TAP, "single tap expand immediate");
        check(Logic.gestureOnUp(1000, 1399, 0, 0, 0, false, false, false)
                == Logic.TapGesture.SINGLE_TAP, "slow tap still single");
        check(Logic.gestureOnUp(1000, 1500, 0, 0, 0, false, false, false)
                == Logic.TapGesture.NONE, "held press is not tap on release");
        check(Logic.gestureOnUp(1000, 1120, 40, 0, 0, false, false, false)
                == Logic.TapGesture.NONE, "drag beyond slop is not tap");
        // First tap expands; second quick tap is double-tap reply action.
        check(Logic.gestureOnUp(1300, 1420, 1, 1, 1120, false, false, false)
                == Logic.TapGesture.DOUBLE_TAP, "second quick tap double");
        check(Logic.gestureOnUp(2000, 2120, 1, 1, 1120, false, false, false)
                == Logic.TapGesture.SINGLE_TAP, "later tap single again");
        check(Logic.isDoubleTap(1120, 1470) && !Logic.isDoubleTap(1120, 1471),
                "double tap window edge");
        // Long-press by timer suppresses tap on release.
        check(Logic.longPressDue(1000, 1450, 3, 2), "long press due");
        check(!Logic.longPressDue(1000, 1449, 0, 0), "long press not early");
        check(!Logic.longPressDue(1000, 1600, 40, 0), "long press cancelled by move");
        check(Logic.gestureOnUp(1000, 1600, 0, 0, 0, false, true, false)
                == Logic.TapGesture.NONE, "long press fired suppresses tap");
        // Swipe snooze / swipe down expand.
        check(Logic.swipeGesture(90, 0) == Logic.TapGesture.SWIPE_SNOOZE, "swipe right snooze");
        check(Logic.swipeGesture(-90, 0) == Logic.TapGesture.SWIPE_SNOOZE, "swipe left snooze");
        check(Logic.swipeGesture(0, -80) == Logic.TapGesture.SWIPE_SNOOZE, "swipe up snooze");
        check(Logic.swipeGesture(0, 80) == Logic.TapGesture.SWIPE_EXPAND, "swipe down expand");
        check(Logic.gestureOnUp(1000, 1200, 90, 0, 0, false, false, false)
                == Logic.TapGesture.SWIPE_SNOOZE, "swipe on up snoozes");
        check(Logic.gestureOnUp(1000, 1200, 90, 0, 0, false, false, true)
                == Logic.TapGesture.NONE, "swipe already fired once");
        // Drag calibration only in calibration mode.
        check(Logic.gestureOnUp(1000, 1800, 120, 40, 0, true, false, false)
                == Logic.TapGesture.DRAG_CALIBRATE, "drag calibrates in calibration");
        check(Logic.gestureOnUp(1000, 1800, 120, 40, 0, false, false, false)
                != Logic.TapGesture.DRAG_CALIBRATE, "no drag calibration outside mode");
        // Touch ring position maths: visual island stays where calibrated.
        check(Logic.windowYForVisualTopDp(0) == -12, "touch ring window above visual");
        check(Logic.visualTopForWindowYDp(-12) == 0, "touch ring visual restored");
        check(Logic.visualTopForWindowYDp(Logic.windowYForVisualTopDp(40)) == 40,
                "touch ring round trip");

        // Custom avatar: sampled decode, centre crop, EXIF, fallback.
        check(Logic.AVATAR_MAX_PX == 512, "avatar max px");
        check(Logic.avatarSampleSize(512, 512, 512) == 1, "avatar sample exact");
        check(Logic.avatarSampleSize(400, 400, 512) == 1, "avatar sample small no upscale decode");
        check(Logic.avatarSampleSize(4096, 4096, 512) == 8, "avatar sample huge square");
        check(Logic.avatarSampleSize(8000, 1000, 512) == 2, "avatar sample wide keeps short side");
        check(Logic.avatarSampleSize(1000, 8000, 512) == 2, "avatar sample tall keeps short side");
        check(Logic.avatarSampleSize(20000, 500, 512) == 8, "avatar sample panorama bounded");
        check(Logic.avatarSampleSize(0, 100, 512) == 1, "avatar sample invalid safe");
        int[] cropWide = Logic.avatarCentreCrop(800, 600);
        check(cropWide[0] == 100 && cropWide[1] == 0 && cropWide[2] == 600,
                "avatar centre crop wide");
        int[] cropTall = Logic.avatarCentreCrop(600, 800);
        check(cropTall[0] == 0 && cropTall[1] == 100 && cropTall[2] == 600,
                "avatar centre crop tall");
        int[] cropSquare = Logic.avatarCentreCrop(512, 512);
        check(cropSquare[0] == 0 && cropSquare[1] == 0 && cropSquare[2] == 512,
                "avatar centre crop square");
        check(Logic.avatarCentreCrop(0, 0)[2] == 0, "avatar crop invalid");
        check(Logic.avatarRotationDegrees(1) == 0, "exif normal no rotation");
        check(Logic.avatarRotationDegrees(3) == 180, "exif rotate 180");
        check(Logic.avatarRotationDegrees(6) == 90, "exif rotate 90");
        check(Logic.avatarRotationDegrees(8) == 270, "exif rotate 270");
        check(Logic.avatarRotationDegrees(5) == 90 && Logic.avatarMirrored(5),
                "exif transpose mirrored");
        check(Logic.avatarRotationDegrees(7) == 270 && Logic.avatarMirrored(7),
                "exif transverse mirrored");
        check(Logic.avatarMirrored(2) && Logic.avatarMirrored(4)
                && !Logic.avatarMirrored(1) && !Logic.avatarMirrored(6),
                "exif mirror set");
        check(Logic.avatarRotationDegrees(99) == 0 && !Logic.avatarMirrored(99),
                "exif unknown safe");
        check(Logic.shouldUseCustomAvatar(true, true, 1234), "custom avatar used");
        check(!Logic.shouldUseCustomAvatar(false, true, 1234),
                "custom avatar not chosen falls back");
        check(!Logic.shouldUseCustomAvatar(true, false, 0),
                "custom avatar missing file falls back");
        check(!Logic.shouldUseCustomAvatar(true, true, 0),
                "custom avatar empty file falls back");
        System.out.println("LogicTest: " + passed + " passed");
    }
}
