package com.sparky.island;

import android.app.Notification;
import android.app.Person;
import android.app.RemoteInput;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.os.Parcelable;
import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;
import android.speech.tts.TextToSpeech;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.TreeSet;

/**
 * Reads notifications on-device and hands them to the in-memory island.
 * Text is never saved to storage, logged or sent anywhere. The last
 * notification debug text is memory-only and shown in the app for the user
 * to copy if extraction misses. Optional speech is Muse-only, opt-in.
 */
public final class IslandNotificationListener extends NotificationListenerService {
    private TextToSpeech tts;
    private boolean ttsReady;
    private String lastSpoken = "";
    private static IslandNotificationListener instance;

    public static void dismiss(String key) {
        IslandNotificationListener l = instance;
        if (l == null || key == null) return;
        try {
            for (StatusBarNotification sbn : l.getActiveNotifications()) {
                if (key.equals(sbn.getKey()) && sbn.isClearable()) l.cancelNotification(key);
            }
        } catch (RuntimeException ignored) {}
    }

    @Override public void onCreate() { super.onCreate(); instance = this; }

    @Override public void onListenerConnected() {
        try {
            StatusBarNotification[] active = getActiveNotifications();
            if (active == null) return;
            // Summaries first, children last, so the child is the latest card.
            Arrays.sort(active, (a, b) -> Boolean.compare(isSummary(a), isSummary(b)));
            for (StatusBarNotification sbn : active) publish(sbn, false);
        } catch (RuntimeException ignored) {}
    }

    @Override public void onNotificationPosted(StatusBarNotification sbn) { publish(sbn, true); }

    @Override public void onNotificationRemoved(StatusBarNotification sbn) {
        if (sbn != null) IslandBus.removed(sbn.getKey());
    }

    private void publish(StatusBarNotification sbn, boolean expand) {
        if (sbn == null || sbn.getNotification() == null) return;
        Notification n = sbn.getNotification();
        boolean own = getPackageName().equals(sbn.getPackageName());
        Prefs prefs = new Prefs(this);
        String app = appLabel(sbn.getPackageName());
        if (!own) prefs.recordSeenApp(sbn.getPackageName(), app);
        Logic.Raw raw = rawFrom(sbn, app);
        Logic.Content content = Logic.extractContent(raw);
        Logic.Kind kind = Logic.classify(sbn.getPackageName(), n.category,
                content.headline, content.body);
        boolean excluded = !own && prefs.isExcluded(sbn.getPackageName());
        boolean presetBlocked = !own && Logic.presetBlocks(kind, sbn.getPackageName(),
                n.category, prefs.excludeSystem(), prefs.excludeMusic(),
                prefs.onlyMessagesReminders());
        boolean summary = isSummary(sbn);
        boolean hasChild = summary && hasGroupChild(sbn);
        boolean transientStatus = Logic.isTransientStatus(kind, sbn.getPackageName(),
                content.headline, content.body, n.category, sbn.isOngoing());
        Logic.IgnoreReason ignore = Logic.ignoreReason(own, false, excluded, presetBlocked,
                summary, hasChild, sbn.isOngoing(), n.category, content.detailKnown,
                transientStatus);
        IslandBus.setLastDebug(debugText(sbn, app, raw, content, ignore, hasChild), !own);
        if (ignore != Logic.IgnoreReason.NONE) return;

        if (!summary) IslandBus.removeGroupSummaries(sbn.getGroupKey());
        Bundle ex = n.extras == null ? Bundle.EMPTY : n.extras;
        int progress = ex.getInt(Notification.EXTRA_PROGRESS, -1);
        int progressMax = ex.getInt(Notification.EXTRA_PROGRESS_MAX, 0);
        IslandBus.Item item = new IslandBus.Item(sbn.getKey(), sbn.getPackageName(),
                app, content, kind, sbn, progress, progressMax);
        item.postTime = sbn.getPostTime();
        item.groupKey = sbn.getGroupKey() == null ? "" : sbn.getGroupKey();
        item.groupSummary = summary;
        // Pill first for every arrival, including Muse, reminders,
        // messages and calls. Mark taps the pill to expand the popup.
        IslandBus.post(item, expand && shouldExpand(sbn, kind));
        if (expand && kind == Logic.Kind.MUSE && prefs.speakMuse() && content.detailKnown) {
            speak(content.headline, content.body);
        }
    }

    private boolean isSummary(StatusBarNotification sbn) {
        return sbn != null && sbn.getNotification() != null
                && (sbn.getNotification().flags & Notification.FLAG_GROUP_SUMMARY) != 0;
    }

    private boolean hasGroupChild(StatusBarNotification summary) {
        String group = summary.getGroupKey();
        if (group == null || group.isEmpty()) return false;
        try {
            for (StatusBarNotification other : getActiveNotifications()) {
                if (!other.getKey().equals(summary.getKey())
                        && group.equals(other.getGroupKey()) && !isSummary(other)
                        && other.getPackageName().equals(summary.getPackageName())) return true;
            }
        } catch (RuntimeException ignored) {}
        return false;
    }

    private boolean shouldExpand(StatusBarNotification sbn, Logic.Kind kind) {
        return Logic.shouldAutoExpandOnArrival(kind, sbn.isOngoing(), false);
    }

    /** Recover every text-bearing field from the notification and public version. */
    private Logic.Raw rawFrom(StatusBarNotification sbn, String app) {
        Notification n = sbn.getNotification();
        Logic.Raw r = new Logic.Raw();
        r.appLabel = app;
        fill(r, n, false);
        if (n.publicVersion != null && n.publicVersion != n) fill(r, n.publicVersion, true);
        if (n.actions != null) {
            for (Notification.Action a : n.actions) {
                if (a.title != null) r.actionTitles.add(str(a.title));
            }
        }
        return r;
    }

    private void fill(Logic.Raw r, Notification n, boolean pub) {
        Bundle ex = n.extras == null ? Bundle.EMPTY : n.extras;
        String title = str(ex.getCharSequence(Notification.EXTRA_TITLE));
        String titleBig = str(ex.getCharSequence(Notification.EXTRA_TITLE_BIG));
        String bigText = str(ex.getCharSequence(Notification.EXTRA_BIG_TEXT));
        String text = str(ex.getCharSequence(Notification.EXTRA_TEXT));
        String sub = str(ex.getCharSequence(Notification.EXTRA_SUB_TEXT));
        String summary = str(ex.getCharSequence(Notification.EXTRA_SUMMARY_TEXT));
        String info = str(ex.getCharSequence(Notification.EXTRA_INFO_TEXT));
        String convo = str(ex.getCharSequence(Notification.EXTRA_CONVERSATION_TITLE));
        String lines = textLines(ex);
        String[] msg = lastMessage(ex);
        String ticker = n.tickerText == null ? "" : str(n.tickerText);
        if (!pub) {
            r.title = title; r.titleBig = titleBig; r.bigText = bigText; r.text = text;
            r.subText = sub; r.summaryText = summary; r.infoText = info;
            r.conversationTitle = convo; r.textLines = lines;
            r.lastSender = msg[0]; r.lastMessage = msg[1]; r.ticker = ticker;
        } else {
            r.publicTitle = title; r.publicTitleBig = titleBig; r.publicBigText = bigText;
            r.publicText = text; r.publicSubText = sub; r.publicSummaryText = summary;
            r.publicInfoText = info; r.publicConversationTitle = convo;
            r.publicTextLines = lines; r.publicSender = msg[0];
            r.publicMessage = msg[1]; r.publicTicker = ticker;
        }
        scanCustomExtras(r, ex);
    }

    /**
     * Some apps stash the real text in custom extras. Collect text-like
     * CharSequence values only, never ids/tokens/urls.
     */
    private void scanCustomExtras(Logic.Raw r, Bundle ex) {
        for (String key : ex.keySet()) {
            String k = key.toLowerCase(Locale.UK);
            if (Logic.isSensitiveDebugKey(k) || k.contains("id") || k.contains("url")
                    || k.contains("uri") || k.contains("package") || k.contains("channel")
                    || k.contains("icon") || k.contains("bitmap")) continue;
            boolean titleLike = k.contains("title") || k.contains("subject")
                    || k.contains("headline") || k.contains("sender") || k.contains("author");
            boolean textLike = k.contains("text") || k.contains("message")
                    || k.contains("body") || k.contains("content") || k.contains("preview")
                    || k.contains("snippet") || k.contains("description");
            if (!titleLike && !textLike) continue;
            Object v;
            try { v = ex.get(key); } catch (RuntimeException e) { continue; }
            List<String> values = new ArrayList<>();
            collectStrings(v, values, 0);
            for (String value : values) {
                String clean = str(value);
                if (clean.length() < 2 || clean.length() > 2000) continue;
                if (titleLike && !r.customTitles.contains(clean)) r.customTitles.add(clean);
                if (textLike && !r.customTexts.contains(clean)) r.customTexts.add(clean);
            }
        }
    }

    private void collectStrings(Object v, List<String> out, int depth) {
        if (v == null || depth > 2) return;
        if (v instanceof CharSequence) { out.add(v.toString()); return; }
        if (v instanceof CharSequence[]) {
            for (CharSequence cs : (CharSequence[]) v) if (cs != null) out.add(cs.toString());
            return;
        }
        if (v instanceof String[]) { out.addAll(Arrays.asList((String[]) v)); return; }
        if (v instanceof Bundle) {
            Bundle b = (Bundle) v;
            for (String key : b.keySet()) {
                String k = key.toLowerCase(Locale.UK);
                if (Logic.isSensitiveDebugKey(k) || k.contains("id") || k.contains("uri")) continue;
                try { collectStrings(b.get(key), out, depth + 1); } catch (RuntimeException ignored) {}
            }
            return;
        }
        if (v instanceof Parcelable[]) {
            for (Parcelable parcel : (Parcelable[]) v) {
                if (parcel instanceof Bundle) collectStrings(parcel, out, depth + 1);
            }
        }
    }

    /** MessagingStyle current + historic messages, with manual bundle fallback. */
    private static String[] lastMessage(Bundle ex) {
        String[] current = messagesFrom(ex.getParcelableArray(Notification.EXTRA_MESSAGES));
        if (!current[1].isEmpty()) return current;
        String[] historic = messagesFrom(ex.getParcelableArray(Notification.EXTRA_HISTORIC_MESSAGES));
        if (!historic[1].isEmpty()) return historic;
        // Person extras can at least name the sender.
        String sender = personName(ex.getParcelable(Notification.EXTRA_MESSAGING_PERSON));
        if (sender.isEmpty()) {
            try {
                Parcelable[] people = ex.getParcelableArray(Notification.EXTRA_PEOPLE_LIST);
                if (people != null) {
                    for (Parcelable parcel : people) {
                        sender = personName(parcel);
                        if (!sender.isEmpty()) break;
                    }
                }
            } catch (RuntimeException ignored) {}
        }
        return new String[]{sender, ""};
    }

    private static String[] messagesFrom(Parcelable[] raw) {
        if (raw == null || raw.length == 0) return new String[]{"", ""};
        try {
            List<Notification.MessagingStyle.Message> msgs =
                    Notification.MessagingStyle.Message.getMessagesFromBundleArray(raw);
            for (int i = msgs.size() - 1; i >= 0; i--) {
                String text = str(msgs.get(i).getText());
                if (text.isEmpty()) continue;
                String sender = personName(msgs.get(i).getSenderPerson());
                if (sender.isEmpty()) sender = str(msgs.get(i).getSender());
                Bundle data = msgs.get(i).getExtras();
                if (text.isEmpty() && data != null) text = str(data.getCharSequence("text"));
                return new String[]{sender, text};
            }
        } catch (RuntimeException ignored) {}
        // Manual fallback: message bundles carry text/sender keys directly.
        for (int i = raw.length - 1; i >= 0; i--) {
            if (!(raw[i] instanceof Bundle)) continue;
            Bundle b = (Bundle) raw[i];
            String text = firstStr(b, "text", "android.text", "message", "body");
            if (text.isEmpty()) continue;
            String sender = firstStr(b, "sender", "android.sender", "author", "name");
            if (sender.isEmpty()) sender = personName(b.getParcelable("sender_person"));
            return new String[]{sender, text};
        }
        return new String[]{"", ""};
    }

    private static String personName(Object parcel) {
        if (parcel instanceof Person) {
            Person person = (Person) parcel;
            return person.getName() == null ? "" : str(person.getName());
        }
        return "";
    }

    private static String firstStr(Bundle b, String... keys) {
        for (String key : keys) {
            String v = str(b.getCharSequence(key));
            if (!v.isEmpty()) return v;
            Object raw = null;
            try { raw = b.get(key); } catch (RuntimeException ignored) {}
            if (raw instanceof CharSequence && !str((CharSequence) raw).isEmpty()) {
                return str((CharSequence) raw);
            }
        }
        return "";
    }

    private static String textLines(Bundle ex) {
        try {
            CharSequence[] lines = ex.getCharSequenceArray(Notification.EXTRA_TEXT_LINES);
            if (lines == null || lines.length == 0) return "";
            StringBuilder sb = new StringBuilder();
            for (CharSequence line : lines) {
                String t = str(line);
                if (!t.isEmpty()) { if (sb.length() > 0) sb.append('\n'); sb.append(t); }
            }
            return sb.toString();
        } catch (RuntimeException ignored) { return ""; }
    }

    // ---- Last notification debug (memory only, copyable in the app) ----

    private String debugText(StatusBarNotification sbn, String app, Logic.Raw r,
            Logic.Content content, Logic.IgnoreReason ignore, boolean hasChild) {
        Notification n = sbn.getNotification();
        StringBuilder sb = new StringBuilder();
        sb.append("Sparky Island last notification debug\n");
        sb.append("time=").append(new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.UK)
                .format(new Date())).append('\n');
        sb.append("package=").append(sbn.getPackageName()).append(" app=").append(app).append('\n');
        sb.append("decision=").append(ignore == Logic.IgnoreReason.NONE
                ? "shown as card" : "ignored: " + ignore.name()).append('\n');
        sb.append("extracted headline=").append(q(content.headline))
                .append(" body=").append(q(content.body))
                .append(" detailKnown=").append(content.detailKnown).append('\n');
        sb.append("category=").append(n.category)
                .append(" channel=").append(n.getChannelId())
                .append(" template=").append(extraStr(n, Notification.EXTRA_TEMPLATE)).append('\n');
        sb.append("flags=0x").append(Integer.toHexString(n.flags))
                .append(" groupSummary=").append(isSummary(sbn))
                .append(" hasGroupChild=").append(hasChild)
                .append(" ongoing=").append(sbn.isOngoing())
                .append(" clearable=").append(sbn.isClearable())
                .append(" visibility=").append(n.visibility).append('\n');
        sb.append("group=").append(n.getGroup()).append(" groupKey=").append(sbn.getGroupKey())
                .append(" shortcut=").append(n.getShortcutId()).append('\n');
        sb.append("contentIntent=").append(n.contentIntent != null)
                .append(" deleteIntent=").append(n.deleteIntent != null)
                .append(" fullScreenIntent=").append(n.fullScreenIntent != null)
                .append(" bubble=").append(n.getBubbleMetadata() != null)
                .append(" remoteViews=").append(n.contentView != null || n.bigContentView != null
                        || n.headsUpContentView != null).append('\n');
        sb.append("title=").append(q(r.title)).append(" titleBig=").append(q(r.titleBig)).append('\n');
        sb.append("text=").append(q(r.text)).append(" bigText=").append(q(r.bigText)).append('\n');
        sb.append("subText=").append(q(r.subText)).append(" summary=").append(q(r.summaryText))
                .append(" info=").append(q(r.infoText)).append('\n');
        sb.append("conversation=").append(q(r.conversationTitle))
                .append(" sender=").append(q(r.lastSender))
                .append(" message=").append(q(r.lastMessage)).append('\n');
        sb.append("textLines=").append(q(r.textLines)).append(" ticker=").append(q(r.ticker)).append('\n');
        sb.append("publicVersion=").append(n.publicVersion != null).append('\n');
        if (n.publicVersion != null) {
            sb.append("public title=").append(q(r.publicTitle))
                    .append(" text=").append(q(r.publicText))
                    .append(" bigText=").append(q(r.publicBigText)).append('\n');
            sb.append("public sub=").append(q(r.publicSubText))
                    .append(" summary=").append(q(r.publicSummaryText))
                    .append(" info=").append(q(r.publicInfoText))
                    .append(" conversation=").append(q(r.publicConversationTitle))
                    .append(" sender=").append(q(r.publicSender))
                    .append(" message=").append(q(r.publicMessage))
                    .append(" lines=").append(q(r.publicTextLines))
                    .append(" ticker=").append(q(r.publicTicker)).append('\n');
        }
        sb.append("customTitles=").append(r.customTitles).append('\n');
        sb.append("customTexts=").append(truncateList(r.customTexts)).append('\n');
        sb.append("actions=").append(actionsDebug(n)).append('\n');
        sb.append("extras:\n").append(extrasDebug(n.extras));
        if (n.publicVersion != null && n.publicVersion.extras != null) {
            sb.append("public extras:\n").append(extrasDebug(n.publicVersion.extras));
        }
        return sb.toString();
    }

    private String actionsDebug(Notification n) {
        if (n.actions == null || n.actions.length == 0) return "[]";
        StringBuilder sb = new StringBuilder("[");
        for (Notification.Action a : n.actions) {
            if (sb.length() > 1) sb.append(", ");
            sb.append(q(a.title == null ? "" : a.title.toString()));
            sb.append(" intent=").append(a.actionIntent != null);
            if (a.getRemoteInputs() != null) {
                for (RemoteInput ri : a.getRemoteInputs()) {
                    sb.append(" remoteInput label=").append(q(
                            ri.getLabel() == null ? "" : ri.getLabel().toString()));
                    if (ri.getChoices() != null) sb.append(" choices=").append(ri.getChoices().length);
                }
            }
        }
        return sb.append(']').toString();
    }

    private String extrasDebug(Bundle ex) {
        if (ex == null || ex.isEmpty()) return "  (none)\n";
        StringBuilder sb = new StringBuilder();
        for (String key : new TreeSet<>(ex.keySet())) {
            Object v;
            try { v = ex.get(key); } catch (RuntimeException e) { v = "<unreadable>"; }
            sb.append("  ").append(key).append(" = ");
            if (Logic.isSensitiveDebugKey(key)) sb.append("[redacted]");
            else sb.append(valueDebug(v, 0));
            sb.append('\n');
        }
        return sb.toString();
    }

    private String valueDebug(Object v, int depth) {
        if (v == null) return "null";
        String type = v.getClass().getSimpleName();
        if (v instanceof CharSequence) return type + " " + q(v.toString());
        if (v instanceof CharSequence[] || v instanceof String[]) {
            Object[] arr = (Object[]) v;
            StringBuilder sb = new StringBuilder(type).append(" [");
            for (int i = 0; i < arr.length && i < 6; i++) {
                if (i > 0) sb.append(", ");
                sb.append(q(String.valueOf(arr[i])));
            }
            if (arr.length > 6) sb.append(", …");
            return sb.append(']').toString();
        }
        if (v instanceof Bundle && depth < 2) {
            Bundle b = (Bundle) v;
            StringBuilder sb = new StringBuilder("Bundle {");
            boolean first = true;
            for (String key : new TreeSet<>(b.keySet())) {
                if (!first) sb.append(", ");
                first = false;
                sb.append(key).append('=');
                if (Logic.isSensitiveDebugKey(key)) sb.append("[redacted]");
                else {
                    Object inner = null;
                    try { inner = b.get(key); } catch (RuntimeException ignored) {}
                    sb.append(valueDebug(inner, depth + 1));
                }
            }
            return sb.append('}').toString();
        }
        if (v instanceof Parcelable[]) {
            Parcelable[] arr = (Parcelable[]) v;
            StringBuilder sb = new StringBuilder(type).append(" len=").append(arr.length).append(" [");
            for (int i = 0; i < arr.length && i < 4; i++) {
                if (i > 0) sb.append(", ");
                sb.append(valueDebug(arr[i], depth + 1));
            }
            if (arr.length > 4) sb.append(", …");
            return sb.append(']').toString();
        }
        if (v instanceof Person) return "Person name=" + q(personName(v));
        if (v instanceof Number || v instanceof Boolean) return type + " " + v;
        return type;
    }

    private static String extraStr(Notification n, String key) {
        if (n.extras == null) return "";
        Object v = null;
        try { v = n.extras.get(key); } catch (RuntimeException ignored) {}
        return v == null ? "" : Logic.truncateDebug(String.valueOf(v), 120);
    }

    private static String q(String v) {
        return "\"" + Logic.truncateDebug(v == null ? "" : v, 240) + "\"";
    }

    private static List<String> truncateList(List<String> values) {
        List<String> out = new ArrayList<>();
        for (String v : values) out.add(Logic.truncateDebug(v, 160));
        return out;
    }

    private String appLabel(String pkg) {
        try {
            PackageManager pm = getPackageManager();
            ApplicationInfo ai = pm.getApplicationInfo(pkg, 0);
            CharSequence label = pm.getApplicationLabel(ai);
            return label == null ? pkg : label.toString();
        } catch (PackageManager.NameNotFoundException e) {
            return pkg;
        }
    }

    private void speak(String title, String text) {
        String say = (title + ". " + text).trim();
        if (say.length() < 3 || say.equals(lastSpoken)) return;
        lastSpoken = say;
        if (say.length() > 320) say = say.substring(0, 320);
        final String utterance = say;
        if (tts == null) {
            tts = new TextToSpeech(getApplicationContext(), status -> {
                ttsReady = status == TextToSpeech.SUCCESS;
                if (ttsReady) {
                    tts.setLanguage(Locale.UK);
                    tts.speak(utterance, TextToSpeech.QUEUE_FLUSH, null, "sparky-island");
                }
            });
        } else if (ttsReady) {
            tts.speak(utterance, TextToSpeech.QUEUE_FLUSH, null, "sparky-island");
        }
    }

    @Override public void onDestroy() {
        if (instance == this) instance = null;
        if (tts != null) { tts.stop(); tts.shutdown(); tts = null; }
        super.onDestroy();
    }

    private static String str(CharSequence cs) { return cs == null ? "" : cs.toString().trim(); }
    private static String str(String s) { return s == null ? "" : s.trim(); }
}
