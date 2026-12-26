package com.sparky.island;

import android.service.notification.StatusBarNotification;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;

/**
 * In-memory bridge between the notification listener and the overlay.
 * Holds at most 20 notifications, never writes text to storage or logs,
 * and is cleared when the island stops.
 */
public final class IslandBus {
    private IslandBus() {}

    public interface Listener {
        void onItem(Item item, boolean expand);
        void onRemoved(String key);
    }

    public static final class Item {
        public final String key;
        public final String pkg;
        public final String appLabel;
        public final String title;
        public final String text;
        public final Logic.Kind kind;
        public final StatusBarNotification sbn; // null for synthetic alerts/test
        public final int progress;      // -1 unknown
        public final int progressMax;
        public final String headline;   // useful content first (sender/reminder/message)
        public final String body;
        public final String context;
        public final boolean detailKnown;
        public String groupKey = "";
        public boolean groupSummary;
        public Item(String key, String pkg, String appLabel, String title, String text,
                    Logic.Kind kind, StatusBarNotification sbn, int progress, int progressMax) {
            this.key = key; this.pkg = pkg; this.appLabel = appLabel;
            this.title = title == null ? "" : title; this.text = text == null ? "" : text;
            this.kind = kind; this.sbn = sbn; this.progress = progress; this.progressMax = progressMax;
            Logic.Content c = Logic.extractContent(appLabel, title, "", text, "", "", "", "", "", "");
            this.headline = c.headline; this.body = c.body; this.context = c.context;
            this.detailKnown = c.detailKnown;
        }
        public Item(String key, String pkg, String appLabel, Logic.Content content, Logic.Kind kind,
                    StatusBarNotification sbn, int progress, int progressMax) {
            this.key = key; this.pkg = pkg; this.appLabel = appLabel;
            this.title = content.headline; this.text = content.body;
            this.kind = kind; this.sbn = sbn; this.progress = progress; this.progressMax = progressMax;
            this.headline = content.headline; this.body = content.body;
            this.context = content.context; this.detailKnown = content.detailKnown;
        }
    }

    private static final ArrayDeque<Item> ITEMS = new ArrayDeque<>();
    private static Listener listener;
    private static volatile String lastDebug = "";
    private static volatile boolean lastDebugExternal;

    public static synchronized void setListener(Listener l) { listener = l; }

    public static synchronized void post(Item item, boolean expand) {
        ITEMS.removeIf(i -> i.key.equals(item.key));
        ITEMS.addFirst(item);
        while (ITEMS.size() > 20) ITEMS.removeLast();
        Listener l = listener;
        if (l != null) l.onItem(item, expand);
    }

    public static synchronized void removed(String key) {
        ITEMS.removeIf(i -> i.key.equals(key));
        Listener l = listener;
        if (l != null) l.onRemoved(key);
    }

    /** Remove without notifying, for exclude-with-undo in the overlay. */
    public static synchronized void removeQuiet(String key) {
        ITEMS.removeIf(i -> i.key.equals(key));
    }
    public static synchronized Item latest() { return ITEMS.peekFirst(); }
    public static synchronized Item byKey(String key) {
        if (key == null) return null;
        for (Item i : ITEMS) if (i.key.equals(key)) return i;
        return null;
    }
    public static synchronized List<Item> snapshot() { return new ArrayList<>(ITEMS); }
    public static synchronized void clear() { ITEMS.clear(); }

    /** Remove a kept group summary once a real child notification arrives. */
    public static synchronized void removeGroupSummaries(String groupKey) {
        if (groupKey == null || groupKey.isEmpty()) return;
        ITEMS.removeIf(i -> i.groupSummary && groupKey.equals(i.groupKey));
    }

    /**
     * Last-notification evidence for the in-app debug section. Memory only.
     * External notifications win over Sparky Island's own status notification,
     * so checking debug after a Muse alert does not show our own status.
     */
    public static void setLastDebug(String debug, boolean external) {
        if (debug == null || debug.isEmpty()) return;
        if (!external && lastDebugExternal && !lastDebug.isEmpty()) return;
        lastDebug = debug;
        lastDebugExternal = external;
    }
    public static String lastDebug() { return lastDebug; }
    public static void clearLastDebug() { lastDebug = ""; lastDebugExternal = false; }
}
