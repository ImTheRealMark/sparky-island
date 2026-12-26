package com.sparky.island;

import android.content.Context;
import android.content.SharedPreferences;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Local-only settings. Notification text is never stored here. */
public final class Prefs {
    private final SharedPreferences sp;
    public Prefs(Context c) { sp = c.getSharedPreferences("sparky_island", Context.MODE_PRIVATE); }

    public boolean autoColour() { return sp.getBoolean("auto_colour", true); }
    public void setAutoColour(boolean v) { sp.edit().putBoolean("auto_colour", v).apply(); }
    public int manualColour() { return sp.getInt("manual_colour", 1); }
    public void setManualColour(int v) { sp.edit().putInt("manual_colour", v).apply(); }
    public int colourIndex() {
        return autoColour() ? Logic.colourIndexForDate(LocalDate.now())
                : Math.max(0, Math.min(Logic.COLOURS.length - 1, manualColour()));
    }
    public int colour() { return Logic.COLOURS[colourIndex()]; }

    public Logic.GestureAction longPressAction() {
        return "keyboard".equals(sp.getString("long_press", "voice"))
                ? Logic.GestureAction.KEYBOARD : Logic.GestureAction.VOICE;
    }
    public void setLongPressAction(Logic.GestureAction a) {
        sp.edit().putString("long_press", a == Logic.GestureAction.KEYBOARD ? "keyboard" : "voice").apply();
    }
    public Logic.GestureAction doubleTapAction() { return Logic.other(longPressAction()); }

    public boolean speakMuse() { return sp.getBoolean("speak_muse", false); }
    public void setSpeakMuse(boolean v) { sp.edit().putBoolean("speak_muse", v).apply(); }

    // ---- Custom avatar ----
    // Only a flag + version live here. The image itself is a private file
    // in app storage (AvatarStore); no URI, path or account is stored.
    // Version bumps on every change so cached bitmaps reload.
    public boolean customAvatarChosen() {
        return sp.getBoolean("custom_avatar", false);
    }
    public int customAvatarVersion() {
        return sp.getInt("custom_avatar_version", 0);
    }
    public void setCustomAvatarChosen(boolean v) {
        sp.edit().putBoolean("custom_avatar", v)
                .putInt("custom_avatar_version", customAvatarVersion() + 1)
                .apply();
    }

    // ---- Companion redesign (26 Dec 2026): master switch + Quick Customization ----
    // IslandService should read these (e.g. on ACTION_REFRESH / onCreate) and
    // honour them; MainActivity writes them and sends ACTION_REFRESH when the
    // island is running. Defaults preserve the pre-redesign behaviour, except
    // Popup behaviour is pill-first, tap to expand, then stay open until
    // the user acts. Any legacy auto-collapse value is ignored/removed.
    /** Master switch: false means the user paused the island (do not auto-start). */
    public static final String KEY_ISLAND_ENABLED = "island_enabled";
    /** Pill/expanded card wraps the camera punch-hole cutout. */
    public static final String KEY_WRAP_CAMERA_CUTOUT = "wrap_camera_cutout";
    /** Music pill/expanded card shows the equalizer/visualizer. */
    public static final String KEY_MUSIC_VISUALIZER = "music_visualizer";
    /** Legacy key kept only so old installs can have it removed. */
    public static final String KEY_AUTO_COLLAPSE = "auto_collapse";
    public static final long AUTO_COLLAPSE_MS = 0L;

    public boolean islandEnabled() { return sp.getBoolean(KEY_ISLAND_ENABLED, true); }
    public void setIslandEnabled(boolean v) { sp.edit().putBoolean(KEY_ISLAND_ENABLED, v).apply(); }

    public boolean wrapCameraCutout() { return sp.getBoolean(KEY_WRAP_CAMERA_CUTOUT, true); }
    public void setWrapCameraCutout(boolean v) {
        sp.edit().putBoolean(KEY_WRAP_CAMERA_CUTOUT, v).apply();
    }

    public boolean musicVisualizer() { return sp.getBoolean(KEY_MUSIC_VISUALIZER, true); }
    public void setMusicVisualizer(boolean v) {
        sp.edit().putBoolean(KEY_MUSIC_VISUALIZER, v).apply();
    }

    public boolean autoCollapse() {
        if (sp.contains(KEY_AUTO_COLLAPSE)) {
            sp.edit().remove(KEY_AUTO_COLLAPSE).apply();
        }
        return Logic.DEFAULT_AUTO_COLLAPSE;
    }
    public void setAutoCollapse(boolean v) {
        // Stay-open is the product behaviour; do not persist a timer.
        sp.edit().remove(KEY_AUTO_COLLAPSE).apply();
    }
    /** Always 0: expanded popups stay open until the user clicks. */
    public long autoCollapseMs() { return Logic.autoCollapseMs(autoCollapse()); }

    // Separate saved position per display: front/cover and inner, each
    // portrait and landscape. Legacy narrow/wide values migrate once.
    public int offsetX(Logic.DisplayBucket b) {
        return sp.getInt("x_" + b.key, legacyX(b));
    }
    public int offsetY(Logic.DisplayBucket b) {
        return sp.getInt("y_" + b.key, legacyY(b));
    }
    public int sizePercent(Logic.DisplayBucket b) {
        return sp.getInt("size_" + b.key, legacySize(b));
    }
    public void setLayout(Logic.DisplayBucket b, int x, int y, int size) {
        sp.edit().putInt("x_" + b.key, x)
                .putInt("y_" + b.key, y)
                .putInt("size_" + b.key, size).apply();
    }
    public void resetLayout(Logic.DisplayBucket b) {
        sp.edit().remove("x_" + b.key).remove("y_" + b.key)
                .remove("size_" + b.key).apply();
    }
    private int legacyX(Logic.DisplayBucket b) {
        if (b == Logic.DisplayBucket.COVER_PORTRAIT) return sp.getInt("x_narrow", 0);
        if (b == Logic.DisplayBucket.INNER_LANDSCAPE) return sp.getInt("x_wide", 0);
        return 0;
    }
    private int legacyY(Logic.DisplayBucket b) {
        if (b == Logic.DisplayBucket.COVER_PORTRAIT) return sp.getInt("y_narrow", 8);
        if (b == Logic.DisplayBucket.INNER_LANDSCAPE) return sp.getInt("y_wide", 8);
        return 8;
    }
    private int legacySize(Logic.DisplayBucket b) {
        if (b == Logic.DisplayBucket.COVER_PORTRAIT) return sp.getInt("size_narrow", 100);
        if (b == Logic.DisplayBucket.INNER_LANDSCAPE) return sp.getInt("size_wide", 100);
        return 100;
    }
    // Back-compat helpers for any remaining wide/narrow callers.
    public int offsetX(boolean wide) {
        return offsetX(wide ? Logic.DisplayBucket.INNER_LANDSCAPE
                : Logic.DisplayBucket.COVER_PORTRAIT);
    }
    public int offsetY(boolean wide) {
        return offsetY(wide ? Logic.DisplayBucket.INNER_LANDSCAPE
                : Logic.DisplayBucket.COVER_PORTRAIT);
    }
    public int sizePercent(boolean wide) {
        return sizePercent(wide ? Logic.DisplayBucket.INNER_LANDSCAPE
                : Logic.DisplayBucket.COVER_PORTRAIT);
    }

    public String notes() { return sp.getString("notes", ""); }
    public void setNotes(String v) { sp.edit().putString("notes", v == null ? "" : v).apply(); }

    public String mutedPackagesRaw() { return sp.getString("muted_packages", ""); }
    public void setMutedPackagesRaw(String v) { sp.edit().putString("muted_packages", v == null ? "" : v).apply(); }
    public Set<String> mutedPackages() {
        Set<String> out = new HashSet<>();
        for (String s : mutedPackagesRaw().split("[,\\n]")) {
            String t = s.trim().toLowerCase(java.util.Locale.UK);
            if (!t.isEmpty()) out.add(t);
        }
        return out;
    }
    public boolean isMuted(String pkg) {
        return pkg != null && mutedPackages().contains(pkg.toLowerCase(java.util.Locale.UK));
    }

    // ---- Easy app exclusion ----
    // Excluded packages persist locally. Legacy text-rule mutes count as
    // excluded too, so old rules keep working in the new Apps list.
    public Set<String> excludedPackages() {
        Set<String> out = new HashSet<>();
        Set<String> stored = sp.getStringSet("excluded_packages", null);
        if (stored != null) for (String p : stored) out.add(p.toLowerCase(java.util.Locale.UK));
        out.addAll(mutedPackages());
        return out;
    }
    public boolean isExcluded(String pkg) {
        return Logic.isExcluded(excludedPackages(), pkg);
    }
    public void setExcluded(String pkg, boolean excluded) {
        if (pkg == null || pkg.isEmpty()) return;
        Set<String> next = Logic.toggleExcluded(excludedPackages(), pkg);
        // toggleExcluded flips; force the requested state.
        String key = pkg.toLowerCase(java.util.Locale.UK);
        if (excluded) next.add(key); else next.remove(key);
        sp.edit().putStringSet("excluded_packages", next)
                .putString("muted_packages", "").apply();
    }
    public void clearExcluded() {
        sp.edit().putStringSet("excluded_packages", new HashSet<>())
                .putString("muted_packages", "").apply();
    }
    public int excludedCount() { return excludedPackages().size(); }

    public boolean excludeSystem() { return sp.getBoolean("preset_exclude_system", false); }
    public boolean excludeMusic() { return sp.getBoolean("preset_exclude_music", false); }
    public boolean onlyMessagesReminders() { return sp.getBoolean("preset_only_messages", false); }
    public void setExcludeSystem(boolean v) { sp.edit().putBoolean("preset_exclude_system", v).apply(); }
    public void setExcludeMusic(boolean v) { sp.edit().putBoolean("preset_exclude_music", v).apply(); }
    public void setOnlyMessagesReminders(boolean v) { sp.edit().putBoolean("preset_only_messages", v).apply(); }
    public void clearPresets() {
        sp.edit().putBoolean("preset_exclude_system", false)
                .putBoolean("preset_exclude_music", false)
                .putBoolean("preset_only_messages", false).apply();
    }

    /** Apps seen in notifications, most recent first: package -> label. */
    public Map<String, String> seenApps() {
        Map<String, String> out = new LinkedHashMap<>();
        String raw = sp.getString("seen_apps", "");
        for (String line : raw.split("\n")) {
            String[] parts = line.split("\t", 2);
            if (parts.length == 2 && !parts[0].isEmpty()) out.put(parts[0], parts[1]);
        }
        return out;
    }
    public void recordSeenApp(String pkg, String label) {
        if (pkg == null || pkg.isEmpty()) return;
        Map<String, String> seen = seenApps();
        seen.remove(pkg);
        Map<String, String> next = new LinkedHashMap<>();
        next.put(pkg, label == null || label.isEmpty() ? pkg : label);
        next.putAll(seen);
        StringBuilder sb = new StringBuilder();
        int count = 0;
        for (Map.Entry<String, String> e : next.entrySet()) {
            if (count++ >= 80) break;
            if (sb.length() > 0) sb.append('\n');
            sb.append(e.getKey()).append('\t')
              .append(e.getValue().replace('\t', ' ').replace('\n', ' '));
        }
        sp.edit().putString("seen_apps", sb.toString()).apply();
    }
}
