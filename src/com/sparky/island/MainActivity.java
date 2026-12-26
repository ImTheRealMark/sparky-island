package com.sparky.island;

import android.Manifest;
import android.app.Activity;
import android.app.ActivityManager;
import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.MediaStore;
import android.provider.Settings;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Companion app, flagship redesign (26 Dec 2026). Native views only, no
 * WebView. Studio background, obsidian cards, one emerald primary action per
 * view, progressive setup. Everything stays on-device: no internet
 * permission, no accessibility service, no polling or wake locks. State is
 * re-read on resume only.
 */
public final class MainActivity extends Activity {
    // Design tokens (design/redesign-spec.md).
    private static final int STUDIO = 0xFF05070A;
    private static final int OBSIDIAN = 0xFF0F141C;
    private static final int ELEVATED = 0xFF161D28;
    private static final int RECESSED = 0xFF0C1119;
    private static final int EMERALD = 0xFF22D38B;
    private static final int DEEP = 0xFF10B981;
    private static final int AMBER = 0xFFF59E0B;
    private static final int GLASS = 0x14FFFFFF;      // white 8%
    private static final int SPECULAR = 0x24FFFFFF;   // white 14%
    private static final int TEXT = 0xFFF2F6FB;
    private static final int SECONDARY = 0xFF9FB3C8;
    private static final int MUTED = 0xFF71839A;
    private static final int ON_EMERALD = 0xFF04120B;

    private Prefs prefs;
    private ScrollView scrollView;
    private LinearLayout content;
    private View statusDot;
    private TextView statusText;
    private Switch masterSwitch;
    private boolean suppressMaster;
    private EditText notesEdit;
    private TextView debugView;
    private String preservedNotes;
    private String appSearchQuery = "";
    private LinearLayout appsList;
    private TextView appsCountLine;
    private String lastSignature = "";
    private boolean setupExpanded;
    private Logic.DisplayBucket editBucket;
    private boolean whyExpanded;
    private int pendingScrollY = -1;
    private static final int REQUEST_AVATAR_IMAGE = 4101;
    private boolean avatarImporting;

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        prefs = new Prefs(this);
        getWindow().setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(STUDIO));
        getWindow().setStatusBarColor(STUDIO);
        getWindow().setNavigationBarColor(STUDIO);
        buildUi();
    }

    @Override protected void onResume() {
        super.onResume();
        String now = statusSignature();
        if (!now.equals(lastSignature)) {
            rebuildPreserving();
        } else {
            refreshHero(isRunning());
        }
    }

    /** Permission + running state; a change on resume rebuilds the hierarchy. */
    private String statusSignature() {
        return overlayGranted() + "|" + notificationAccessGranted() + "|" + micGranted()
                + "|" + statusAlertGranted() + "|" + bluetoothGranted() + "|" + isRunning();
    }

    private void rebuildPreserving() {
        if (notesEdit != null) preservedNotes = notesEdit.getText().toString();
        if (scrollView != null) pendingScrollY = scrollView.getScrollY();
        buildUi();
    }

    // ------------------------------------------------------------------ UI

    private void buildUi() {
        lastSignature = statusSignature();
        boolean running = isRunning();
        int widthDp = widthDp();
        // Cap the column on Fold-open / landscape so cards stay readable.
        int sidePad = widthDp > 680 ? Math.max(18, (widthDp - 640) / 2) : 18;

        scrollView = new ScrollView(this);
        scrollView.setBackgroundColor(STUDIO);
        scrollView.setFillViewport(true);
        scrollView.setClipToPadding(false);
        scrollView.setOnApplyWindowInsetsListener((v, insets) -> {
            v.setPadding(0, insets.getSystemWindowInsetTop(), 0,
                    insets.getSystemWindowInsetBottom());
            return insets;
        });
        content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(sidePad), dp(20), dp(sidePad), dp(36));
        scrollView.addView(content);

        buildHero(running, widthDp);
        buildSetup();
        buildQuickCustomization();
        buildAvatar();
        buildPositionSize();
        buildColour();
        buildGestures();
        buildApps();
        buildNotes();
        buildDebug();

        setContentView(scrollView);
        if (pendingScrollY >= 0) {
            final int y = pendingScrollY;
            pendingScrollY = -1;
            scrollView.post(() -> scrollView.scrollTo(0, y));
        }
    }

    /** Hero: avatar emblem, title, Running/Paused status, master toggle, quiet pills. */
    private void buildHero(boolean running, int widthDp) {
        LinearLayout hero = card();
        hero.setPadding(dp(20), dp(20), dp(20), dp(18));

        boolean compact = widthDp < 380
                || getResources().getConfiguration().fontScale > 1.15f;
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);

        // Avatar emblem in a rounded square with a weekly-colour glow edge.
        // Default Sparky, or the user's own chosen avatar image.
        int emblem = compact ? 64 : 84;
        LinearLayout emblemBox = new LinearLayout(this);
        emblemBox.setGravity(Gravity.CENTER);
        GradientDrawable emblemBg = new GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{ELEVATED, OBSIDIAN});
        emblemBg.setCornerRadius(dp(22));
        emblemBg.setStroke(Math.max(1, dp(1)),
                Color.argb(102, Color.red(accentColour()),
                        Color.green(accentColour()), Color.blue(accentColour())));
        emblemBox.setBackground(emblemBg);
        emblemBox.setElevation(dp(8));
        if (Build.VERSION.SDK_INT >= 28) {
            emblemBox.setOutlineAmbientShadowColor(accentColour());
            emblemBox.setOutlineSpotShadowColor(accentColour());
        }
        SparkyView sparky = new SparkyView(this);
        sparky.setColour(accentColour());
        sparky.setContentDescription(AvatarStore.hasCustom(this)
                ? "Your custom avatar" : "Sparky avatar");
        emblemBox.addView(sparky, new LinearLayout.LayoutParams(
                dp(emblem - 8), dp(emblem - 8)));
        row.addView(emblemBox, new LinearLayout.LayoutParams(dp(emblem), dp(emblem)));

        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        TextView title = new TextView(this);
        title.setText("Sparky Island");
        title.setTextColor(TEXT);
        title.setTextSize(compact ? 23 : 26);
        title.setTypeface(Typeface.create("sans-serif", Typeface.BOLD));
        title.setLetterSpacing(-0.01f);
        texts.addView(title);

        LinearLayout statusRow = new LinearLayout(this);
        statusRow.setOrientation(LinearLayout.HORIZONTAL);
        statusRow.setGravity(Gravity.CENTER_VERTICAL);
        statusRow.setPadding(0, dp(6), 0, 0);
        statusDot = new View(this);
        statusRow.addView(statusDot, new LinearLayout.LayoutParams(dp(9), dp(9)));
        statusText = new TextView(this);
        statusText.setTextSize(14);
        statusText.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        LinearLayout.LayoutParams statusLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        statusLp.leftMargin = dp(8);
        statusRow.addView(statusText, statusLp);
        texts.addView(statusRow);

        TextView sub = body("Tap the pill to reveal. Voice or type a reply "
                + "without opening the app.");
        sub.setTextSize(13);
        sub.setPadding(0, dp(6), 0, 0);
        texts.addView(sub);

        LinearLayout.LayoutParams textsLp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        textsLp.leftMargin = dp(16);
        textsLp.rightMargin = dp(8);
        row.addView(texts, textsLp);

        masterSwitch = styledSwitch();
        masterSwitch.setContentDescription("Sparky Island on or off");
        suppressMaster = true;
        masterSwitch.setChecked(running);
        suppressMaster = false;
        masterSwitch.setOnCheckedChangeListener((b, checked) -> {
            if (suppressMaster) return;
            onMasterToggle(checked);
        });
        row.addView(masterSwitch);
        hero.addView(row);

        LinearLayout actions = new LinearLayout(this);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams actionsLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        actionsLp.topMargin = dp(16);
        actions.setLayoutParams(actionsLp);
        Button test = quietPill("Test Reminder", R.drawable.ic_clock, v -> {
            if (!overlayGranted()) {
                toast("Allow display over other apps first");
                return;
            }
            prefs.setIslandEnabled(true);
            startIsland(IslandService.ACTION_TEST);
            refreshHero(true);
            syncMaster(true);
        });
        Button open = quietPill("Open Muse", R.drawable.ic_open, v -> openMuse());
        actions.addView(test, weighted(1f));
        actions.addView(open, weighted(1f));
        hero.addView(actions);

        TextView replyNote = body("Notifications arrive as a pill and do not auto-expand. "
                + "Tap the pill to open the popup; once open it stays open until you act. "
                + "Test Reminder also starts as a pill; one tap expands it straight away. Reply works from the overlay over other apps: expand "
                + "the card and tap Voice reply or Type reply. Message apps that offer a "
                + "direct reply send straight away. Muse has no direct send button for "
                + "other apps, so that button says Open Muse to send, and you press send "
                + "in Muse.");
        replyNote.setTextSize(13);
        replyNote.setTextColor(MUTED);
        replyNote.setPadding(0, dp(12), 0, 0);
        hero.addView(replyNote);

        content.addView(hero);
        refreshHero(running);
    }

    private void onMasterToggle(boolean checked) {
        if (checked) {
            if (!overlayGranted()) {
                toast("Allow display over other apps first, in Setup below");
                syncMaster(false);
                refreshHero(false);
                return;
            }
            prefs.setIslandEnabled(true);
            startIsland(IslandService.ACTION_START);
            refreshHero(true);
        } else {
            prefs.setIslandEnabled(false);
            stopService(new Intent(this, IslandService.class));
            refreshHero(false);
        }
        // Running state settles asynchronously; let onResume rebuild if it differs.
        lastSignature = statusSignature();
    }

    private void syncMaster(boolean checked) {
        if (masterSwitch == null) return;
        suppressMaster = true;
        masterSwitch.setChecked(checked);
        suppressMaster = false;
    }

    private void refreshHero(boolean running) {
        if (statusDot != null) {
            GradientDrawable dot = new GradientDrawable();
            dot.setShape(GradientDrawable.OVAL);
            dot.setColor(running ? EMERALD : AMBER);
            statusDot.setBackground(dot);
        }
        if (statusText != null) {
            statusText.setText(running ? "Running · On-Device" : "Paused · On-Device");
            statusText.setTextColor(running ? EMERALD : AMBER);
        }
    }

    private void openMuse() {
        Intent launch = getPackageManager().getLaunchIntentForPackage("com.facebook.aura");
        if (launch != null) startActivity(launch);
        else startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse("https://muse.ai")));
    }

    /**
     * Progressive setup: progress pill, completed rows recede, incomplete rows
     * are elevated with an emerald border and an Enable pill. When all four
     * are ready the rows collapse to one bar with Manage/Hide.
     */
    private void buildSetup() {
        boolean overlay = overlayGranted();
        boolean notifications = notificationAccessGranted();
        boolean statusAlert = statusAlertGranted();
        boolean mic = micGranted();
        int ready = (overlay ? 1 : 0) + (notifications ? 1 : 0)
                + (statusAlert ? 1 : 0) + (mic ? 1 : 0);
        boolean allReady = ready == 4;

        content.addView(sectionHeading("Setup", ready + " of 4 ready", allReady));

        LinearLayout setup = card();
        if (allReady && !setupExpanded) {
            setup.addView(allReadyBar());
        } else {
            setup.addView(permissionRow(R.drawable.ic_layers, "Overlay",
                    "Display over other apps. Draws the pill and card.", overlay, false, v ->
                    startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                            Uri.parse("package:" + getPackageName())))));
            setup.addView(permissionRow(R.drawable.ic_cmp_bell, "Notifications",
                    "Notification access. Reads notifications on this phone only.",
                    notifications, false, v ->
                    startActivity(new Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))));
            setup.addView(permissionRow(R.drawable.ic_stat_bolt, "Status alert",
                    Build.VERSION.SDK_INT >= 33
                            ? "Island status notification. Android requirement for a reliable overlay."
                            : "Not needed on this Android version.",
                    statusAlert, false, v -> {
                        if (Build.VERSION.SDK_INT >= 33) {
                            requestPermissions(
                                    new String[]{Manifest.permission.POST_NOTIFICATIONS}, 4);
                        } else {
                            toast("Not needed on this Android version");
                        }
                    }));
            setup.addView(permissionRow(R.drawable.ic_mic, "Microphone",
                    "Only while you voice-reply. Needed for voice replies.", mic, false, v ->
                    requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, 3)));
            if (allReady) {
                Button hide = quietPill("Hide", 0, v -> {
                    setupExpanded = false;
                    rebuildPreserving();
                });
                LinearLayout hideRow = new LinearLayout(this);
                hideRow.setGravity(Gravity.END);
                LinearLayout.LayoutParams hideLp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT);
                hideLp.topMargin = dp(10);
                hide.setLayoutParams(hideLp);
                hide.setPadding(dp(18), dp(6), dp(18), dp(6));
                hideRow.addView(hide);
                setup.addView(hideRow);
            }
        }

        // Optional, outside the 4-count, and quieter than a required Enable.
        setup.addView(permissionRow(R.drawable.ic_cmp_bluetooth, "Bluetooth audio alerts",
                "Optional. Headphones connected alerts.", bluetoothGranted(), true, v -> {
                    if (Build.VERSION.SDK_INT >= 31) {
                        requestPermissions(
                                new String[]{Manifest.permission.BLUETOOTH_CONNECT}, 5);
                    } else {
                        toast("Not needed on this Android version");
                    }
                }));

        setup.addView(divider(dp(16), dp(14)));
        buildPrivacy(setup);
        content.addView(setup);
    }

    private View allReadyBar() {
        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(dp(14), dp(12), dp(12), dp(12));
        bar.setBackground(rounded(RECESSED, 18, GLASS, 1));

        LinearLayout disc = iconDisc(R.drawable.ic_check, EMERALD, 0x1F22D38B, 40, 20);
        bar.addView(disc, new LinearLayout.LayoutParams(dp(40), dp(40)));

        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        TextView t = new TextView(this);
        t.setText("All permissions active");
        t.setTextColor(TEXT);
        t.setTextSize(15);
        t.setTypeface(Typeface.create("sans-serif", Typeface.BOLD));
        TextView sub = new TextView(this);
        sub.setText("Overlay, notifications, status alert, microphone");
        sub.setTextColor(MUTED);
        sub.setTextSize(12);
        sub.setPadding(0, dp(2), 0, 0);
        texts.addView(t);
        texts.addView(sub);
        LinearLayout.LayoutParams textsLp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        textsLp.leftMargin = dp(12);
        textsLp.rightMargin = dp(8);
        bar.addView(texts, textsLp);

        Button manage = quietPill("Manage", 0, v -> {
            setupExpanded = true;
            rebuildPreserving();
        });
        manage.setPadding(dp(16), dp(6), dp(16), dp(6));
        bar.addView(manage);
        return bar;
    }

    /**
     * One permission row. Granted rows recede (quiet, check + On). Missing
     * required rows are elevated with an emerald border and an emerald Enable
     * pill; a missing optional row stays quiet with a plain Enable pill.
     */
    private View permissionRow(int iconRes, String titleText, String subtitle,
            boolean granted, boolean optional, View.OnClickListener listener) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(12), dp(11), dp(12), dp(11));
        row.setClickable(true);
        row.setFocusable(true);
        if (granted) {
            row.setBackground(rounded(RECESSED, 18, GLASS, 1));
        } else if (optional) {
            row.setBackground(rounded(ELEVATED, 18, SPECULAR, 1));
        } else {
            row.setBackground(rounded(ELEVATED, 18, EMERALD, 1));
        }

        int discSize = granted ? 40 : 44;
        LinearLayout disc = granted
                ? iconDisc(iconRes, MUTED, 0xFF1A2432, discSize, 20)
                : iconDisc(iconRes, EMERALD, 0x1F22D38B, discSize, 22);
        row.addView(disc, new LinearLayout.LayoutParams(dp(discSize), dp(discSize)));

        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        TextView t = new TextView(this);
        t.setText(titleText);
        t.setTextColor(granted ? SECONDARY : TEXT);
        t.setTextSize(15);
        t.setTypeface(granted
                ? Typeface.create("sans-serif-medium", Typeface.NORMAL)
                : Typeface.create("sans-serif", Typeface.BOLD));
        TextView sub = new TextView(this);
        sub.setText(subtitle);
        sub.setTextColor(granted ? MUTED : SECONDARY);
        sub.setTextSize(13);
        sub.setLineSpacing(0, 1.15f);
        sub.setPadding(0, dp(2), 0, 0);
        texts.addView(t);
        texts.addView(sub);
        LinearLayout.LayoutParams textsLp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        textsLp.leftMargin = dp(12);
        textsLp.rightMargin = dp(8);
        row.addView(texts, textsLp);

        if (granted) {
            LinearLayout on = new LinearLayout(this);
            on.setOrientation(LinearLayout.HORIZONTAL);
            on.setGravity(Gravity.CENTER_VERTICAL);
            ImageView check = new ImageView(this);
            check.setImageResource(R.drawable.ic_check);
            check.setColorFilter(EMERALD);
            on.addView(check, new LinearLayout.LayoutParams(dp(16), dp(16)));
            TextView onText = new TextView(this);
            onText.setText("On");
            onText.setTextColor(SECONDARY);
            onText.setTextSize(13);
            onText.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
            LinearLayout.LayoutParams onLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT);
            onLp.leftMargin = dp(4);
            on.addView(onText, onLp);
            row.addView(on);
        } else {
            Button enable = optional
                    ? quietPill("Enable", 0, listener)
                    : primaryPill("Enable", listener);
            enable.setPadding(dp(16), dp(6), dp(16), dp(6));
            row.addView(enable);
        }

        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(8);
        row.setLayoutParams(lp);
        row.setOnClickListener(listener);
        row.setContentDescription(titleText + (granted ? ", on" : ", needs setup")
                + (optional ? ", optional" : ""));
        return row;
    }

    /** Privacy trust chips plus the Why these permissions accordion. */
    private void buildPrivacy(LinearLayout parent) {
        LinearLayout chips = new LinearLayout(this);
        chips.setOrientation(LinearLayout.HORIZONTAL);
        chips.addView(trustChip(R.drawable.ic_cmp_shield, "No Internet"), weighted(1f));
        chips.addView(trustChip(R.drawable.ic_cmp_lock, "On-Device Only"), weighted(1f));
        chips.addView(trustChip(R.drawable.ic_cmp_eye_off, "No Accessibility API"),
                weighted(1f));
        parent.addView(chips);

        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(dp(4), dp(14), dp(4), dp(6));
        header.setClickable(true);
        header.setFocusable(true);
        TextView label = new TextView(this);
        label.setText("Why these permissions");
        label.setTextColor(TEXT);
        label.setTextSize(14);
        label.setTypeface(Typeface.create("sans-serif", Typeface.BOLD));
        header.addView(label, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        ImageView chevron = new ImageView(this);
        chevron.setColorFilter(SECONDARY);
        chevron.setImageResource(whyExpanded
                ? R.drawable.ic_chevron_up : R.drawable.ic_chevron_down);
        header.addView(chevron, new LinearLayout.LayoutParams(dp(20), dp(20)));
        parent.addView(header);

        TextView whyBody = body("Overlay draws the island. Notification access lets it show "
                + "calls, messages, music and Muse alerts on-device. Microphone is only used "
                + "while you voice-reply. Status alert is Android's requirement for a "
                + "reliable overlay. Bluetooth is optional, for headphones connected alerts.\n\n"
                + "No internet permission, no account, no tracking. Accessibility is not "
                + "used, so Sparky cannot read your screen; the trade-off is it cannot "
                + "auto-hide inside chosen apps. The avatar picker uses Android's "
                + "photo picker, so no photo-library permission is needed and only "
                + "the one image you choose is copied, privately, onto this phone.\n\n"
                + "Notification text is held in memory only (last 20), never saved or "
                + "logged, and cleared when the island stops. Event-driven design: no "
                + "polling, wake locks, GPS or background network. Animation is brief "
                + "transitions and an occasional blink while the screen is on.");
        whyBody.setTextSize(13);
        whyBody.setPadding(dp(4), dp(2), dp(4), dp(2));
        whyBody.setVisibility(whyExpanded ? View.VISIBLE : View.GONE);
        parent.addView(whyBody);

        header.setContentDescription("Why these permissions, "
                + (whyExpanded ? "expanded" : "collapsed"));
        header.setOnClickListener(v -> {
            whyExpanded = !whyExpanded;
            whyBody.setVisibility(whyExpanded ? View.VISIBLE : View.GONE);
            chevron.setImageResource(whyExpanded
                    ? R.drawable.ic_chevron_up : R.drawable.ic_chevron_down);
            header.setContentDescription("Why these permissions, "
                    + (whyExpanded ? "expanded" : "collapsed"));
        });
    }

    private View trustChip(int iconRes, String label) {
        LinearLayout chip = new LinearLayout(this);
        chip.setOrientation(LinearLayout.HORIZONTAL);
        chip.setGravity(Gravity.CENTER);
        chip.setPadding(dp(6), dp(8), dp(6), dp(8));
        chip.setMinimumHeight(dp(40));
        chip.setBackground(rounded(ELEVATED, 999, GLASS, 1));
        ImageView icon = new ImageView(this);
        icon.setImageResource(iconRes);
        icon.setColorFilter(EMERALD);
        chip.addView(icon, new LinearLayout.LayoutParams(dp(15), dp(15)));
        TextView t = new TextView(this);
        t.setText(label);
        t.setTextColor(TEXT);
        t.setTextSize(12);
        t.setGravity(Gravity.CENTER);
        t.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        LinearLayout.LayoutParams tLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tLp.leftMargin = dp(5);
        chip.addView(t, tLp);
        chip.setContentDescription(label);
        return chip;
    }

    /** Quick Customization: persisted toggles the island reads via Prefs. */
    private void buildQuickCustomization() {
        content.addView(sectionHeading("Quick Customization", null, false));
        LinearLayout card = card();
        card.addView(toggleRow(R.drawable.ic_cmp_cutout, "Wrap camera cutout",
                "Pill and card wrap the punch-hole camera",
                prefs.wrapCameraCutout(), v -> {
                    prefs.setWrapCameraCutout(v);
                    refreshIfRunning();
                }));
        card.addView(divider(dp(16), dp(4)));
        card.addView(toggleRow(R.drawable.ic_music, "Music visualizer",
                "Equalizer bars on the music pill and card",
                prefs.musicVisualizer(), v -> {
                    prefs.setMusicVisualizer(v);
                    refreshIfRunning();
                }));
        card.addView(divider(dp(16), dp(4)));
        TextView stayOpen = body("Popup stays open: notifications arrive as a pill. "
                + "Tap the pill to expand; it stays open until you tap Done, "
                + "Snooze, X, Open, reply or collapse. No auto-collapse timer.");
        stayOpen.setTextSize(13);
        stayOpen.setTextColor(MUTED);
        stayOpen.setPadding(dp(2), dp(10), dp(2), dp(10));
        card.addView(stayOpen);
        content.addView(card);
    }

    /** Weekly/manual accent; emerald week uses the brighter flagship emerald. */
    private int accentColour() {
        int c = prefs.colour();
        return c == Logic.COLOURS[1] ? EMERALD : c;
    }

    /**
     * Avatar: default Sparky for everyone, or your own Muse avatar image.
     * There is no Muse avatar API and no internet permission, so the app
     * cannot fetch another person's avatar automatically. The system photo
     * picker reads only the one image chosen; a centre-cropped copy is
     * stored privately on this phone. Weekly colour glow/ring still
     * applies around a custom avatar.
     */
    private void buildAvatar() {
        boolean custom = AvatarStore.hasCustom(this);
        content.addView(sectionHeading("Avatar",
                custom ? "Custom" : "Default Sparky", custom));
        LinearLayout card = card();

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        SparkyView preview = new SparkyView(this);
        preview.setColour(accentColour());
        preview.setContentDescription(custom
                ? "Current avatar preview, your custom image"
                : "Current avatar preview, default Sparky");
        row.addView(preview, new LinearLayout.LayoutParams(dp(72), dp(72)));

        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        TextView title = new TextView(this);
        title.setText(custom ? "Your avatar" : "Sparky avatar");
        title.setTextColor(TEXT);
        title.setTextSize(15);
        title.setTypeface(Typeface.create("sans-serif", Typeface.BOLD));
        texts.addView(title);
        TextView explain = body("Default is Sparky. Choose your own Muse "
                + "avatar image or screenshot and it is used in the pill, "
                + "popup and here, with the weekly colour glow around it. "
                + "Stored only on this phone. No internet, no account, and "
                + "no photo-library permission: Android's picker shares only "
                + "the one image you pick. Centre-cropped to a circle, so "
                + "pick an image with the face in the middle.");
        explain.setTextSize(13);
        texts.addView(explain);
        LinearLayout.LayoutParams textsLp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        textsLp.leftMargin = dp(14);
        row.addView(texts, textsLp);
        card.addView(row);

        LinearLayout actions = new LinearLayout(this);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams actionsLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        actionsLp.topMargin = dp(14);
        actions.setLayoutParams(actionsLp);
        Button choose = primaryPill(avatarImporting
                ? "Importing..." : "Choose avatar image",
                v -> chooseAvatarImage());
        choose.setEnabled(!avatarImporting);
        if (avatarImporting) choose.setAlpha(0.6f);
        Button reset = quietPill("Reset to Sparky", 0, v -> {
            if (avatarImporting) {
                toast("Wait for the avatar import to finish");
                return;
            }
            if (!AvatarStore.hasCustom(this)) {
                toast("Already using Sparky");
                return;
            }
            AvatarStore.reset(this);
            refreshIfRunning();
            rebuildPreserving();
            toast("Avatar reset to Sparky");
        });
        reset.setEnabled(!avatarImporting);
        if (avatarImporting) reset.setAlpha(0.6f);
        actions.addView(choose, weighted(1.4f));
        actions.addView(reset, weighted(1f));
        card.addView(actions);
        content.addView(card);
    }

    /**
     * System Photo Picker on Android 13+, document picker before that.
     * Neither needs a storage/media permission; the result grants access
     * to the single selected image only.
     */
    private void chooseAvatarImage() {
        if (avatarImporting) return;
        Intent pick;
        if (Build.VERSION.SDK_INT >= 33) {
            pick = new Intent(MediaStore.ACTION_PICK_IMAGES);
            pick.setType("image/*");
        } else {
            pick = documentPickerIntent();
        }
        try {
            startActivityForResult(pick, REQUEST_AVATAR_IMAGE);
        } catch (ActivityNotFoundException e) {
            try {
                startActivityForResult(documentPickerIntent(),
                        REQUEST_AVATAR_IMAGE);
            } catch (ActivityNotFoundException e2) {
                toast("No image picker found on this phone");
            }
        }
    }

    private Intent documentPickerIntent() {
        Intent pick = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        pick.addCategory(Intent.CATEGORY_OPENABLE);
        pick.setType("image/*");
        return pick;
    }

    @Override protected void onActivityResult(int requestCode, int resultCode,
            Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != REQUEST_AVATAR_IMAGE) return;
        Uri uri = data == null ? null : data.getData();
        if (resultCode != RESULT_OK || uri == null) return; // cancelled: keep current
        avatarImporting = true;
        rebuildPreserving();
        // Decode/crop off the UI thread; one short job, no polling.
        new Thread(() -> {
            boolean ok = AvatarStore.importFromUri(
                    getApplicationContext(), uri);
            runOnUiThread(() -> {
                avatarImporting = false;
                if (isFinishing() || isDestroyed()) return;
                if (ok) {
                    refreshIfRunning();
                    rebuildPreserving();
                    toast("Avatar updated. It stays on this phone only.");
                } else {
                    rebuildPreserving();
                    toast("That image could not be used. "
                            + "Keeping " + (AvatarStore.hasCustom(this)
                                    ? "your current avatar." : "Sparky."));
                }
            });
        }, "avatar-import").start();
    }

    private interface ToggleSetter { void set(boolean value); }

    private View toggleRow(int iconRes, String titleText, String subtitle,
            boolean checked, ToggleSetter setter) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(2), dp(10), dp(2), dp(10));
        row.addView(iconDisc(iconRes, EMERALD, ELEVATED, 40, 20),
                new LinearLayout.LayoutParams(dp(40), dp(40)));
        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        TextView t = new TextView(this);
        t.setText(titleText);
        t.setTextColor(TEXT);
        t.setTextSize(15);
        t.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        texts.addView(t);
        if (subtitle != null && !subtitle.isEmpty()) {
            TextView sub = new TextView(this);
            sub.setText(subtitle);
            sub.setTextColor(MUTED);
            sub.setTextSize(13);
            sub.setLineSpacing(0, 1.15f);
            sub.setPadding(0, dp(2), 0, 0);
            texts.addView(sub);
        }
        LinearLayout.LayoutParams textsLp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        textsLp.leftMargin = dp(12);
        textsLp.rightMargin = dp(8);
        row.addView(texts, textsLp);
        Switch sw = styledSwitch();
        sw.setContentDescription(titleText);
        sw.setChecked(checked);
        sw.setOnCheckedChangeListener((b, v) -> setter.set(v));
        row.addView(sw);
        return row;
    }

    // ------------------------------------------------- existing settings below

    private Logic.DisplayBucket currentBucket() {
        android.util.DisplayMetrics dm = getResources().getDisplayMetrics();
        return Logic.displayBucket(Math.round(dm.widthPixels / dm.density),
                Math.round(dm.heightPixels / dm.density));
    }

    private void buildPositionSize() {
        content.addView(sectionHeading("Position and size", null, false));
        LinearLayout card = card();
        Logic.DisplayBucket current = currentBucket();
        if (editBucket == null) editBucket = current;
        TextView note = body("Front screen and inner screen positions are saved "
                + "separately, portrait and landscape too. You are on: "
                + current.label + ". Editing: " + editBucket.label + ".");
        note.setPadding(0, 0, 0, dp(8));
        card.addView(note);
        // Bucket selector: Front / Inner, portrait / landscape.
        Logic.DisplayBucket[] buckets = Logic.DisplayBucket.values();
        for (int rowStart = 0; rowStart < buckets.length; rowStart += 2) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            for (int i = rowStart; i < Math.min(rowStart + 2, buckets.length); i++) {
                final Logic.DisplayBucket b = buckets[i];
                Button btn = quietPill(b.label.replace(" screen", ""), 0, v -> {
                    editBucket = b;
                    rebuildPreserving();
                });
                if (b == editBucket) {
                    btn.setBackground(rounded(EMERALD, 999, EMERALD, 1));
                    btn.setTextColor(ON_EMERALD);
                }
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                        0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
                if (i > rowStart) lp.leftMargin = dp(8);
                lp.bottomMargin = dp(8);
                btn.setLayoutParams(lp);
                row.addView(btn);
            }
            card.addView(row);
        }
        final Logic.DisplayBucket bucket = editBucket;
        SeekBar x = slider(card, "Left / right", prefs.offsetX(bucket) + Logic.OFFSET_X_RANGE,
                Logic.OFFSET_X_RANGE * 2, p -> String.valueOf(p - Logic.OFFSET_X_RANGE));
        SeekBar y = slider(card, "Down from top", prefs.offsetY(bucket),
                Logic.OFFSET_Y_MAX, p -> String.valueOf(p));
        SeekBar size = slider(card, "Size", prefs.sizePercent(bucket) - 70, 70,
                p -> (p + 70) + "%");
        LinearLayout actions = new LinearLayout(this);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams actionsLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        actionsLp.topMargin = dp(12);
        actions.setLayoutParams(actionsLp);
        Button apply = quietPill("Apply", 0, v -> {
            prefs.setLayout(bucket, x.getProgress() - Logic.OFFSET_X_RANGE,
                    y.getProgress(), size.getProgress() + 70);
            refreshIfRunning();
            toast("Saved for " + bucket.label);
        });
        Button drag = quietPill("Drag pill to position", 0, v -> {
            if (!isRunning()) {
                toast("Turn Sparky Island on first");
                return;
            }
            if (bucket != currentBucket()) {
                toast("Open on " + bucket.label + " to drag there");
                return;
            }
            startIsland(IslandService.ACTION_CALIBRATE);
            toast("Drag the card to the camera hole, then Save");
        });
        Button reset = quietPill("Reset", 0, v -> {
            prefs.resetLayout(bucket);
            refreshIfRunning();
            rebuildPreserving();
            toast("Reset " + bucket.label);
        });
        LinearLayout.LayoutParams aLp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        apply.setLayoutParams(aLp);
        LinearLayout.LayoutParams dLp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.6f);
        dLp.leftMargin = dp(8);
        drag.setLayoutParams(dLp);
        LinearLayout.LayoutParams rLp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        rLp.leftMargin = dp(8);
        reset.setLayoutParams(rLp);
        actions.addView(apply);
        actions.addView(drag);
        actions.addView(reset);
        card.addView(actions);
        content.addView(card);
    }

    private interface SliderValue { String format(int progress); }

    private SeekBar slider(LinearLayout parent, String label, int progress, int max,
            SliderValue value) {
        TextView t = new TextView(this);
        t.setTextColor(SECONDARY);
        t.setTextSize(14);
        t.setPadding(0, dp(10), 0, 0);
        parent.addView(t);
        SeekBar s = new SeekBar(this);
        s.setMax(max);
        s.setProgress(Math.max(0, Math.min(max, progress)));
        s.setProgressTintList(ColorStateList.valueOf(EMERALD));
        s.setThumbTintList(ColorStateList.valueOf(EMERALD));
        s.setProgressBackgroundTintList(ColorStateList.valueOf(0xFF2A3648));
        s.setContentDescription(label);
        t.setText(label + " · " + value.format(s.getProgress()));
        s.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            public void onProgressChanged(SeekBar bar, int p, boolean fromUser) {
                t.setText(label + " · " + value.format(p));
            }
            public void onStartTrackingTouch(SeekBar bar) {}
            public void onStopTrackingTouch(SeekBar bar) {}
        });
        parent.addView(s);
        return s;
    }

    private void buildColour() {
        content.addView(sectionHeading("Colour", null, false));
        LinearLayout card = card();
        card.addView(toggleRow(R.drawable.ic_stat_bolt, "Auto weekly rotation",
                "Changes Monday. This week: " + Logic.COLOUR_NAMES[prefs.colourIndex()]
                        + ". Bold colours only, no pink or pastel.",
                prefs.autoColour(), v -> {
                    prefs.setAutoColour(v);
                    refreshIfRunning();
                    rebuildPreserving();
                }));
        // Swatches wrap 4 + 3 so they never clip on the cover screen.
        int perRow = 4;
        for (int start = 0; start < Logic.COLOURS.length; start += perRow) {
            LinearLayout swatches = new LinearLayout(this);
            swatches.setOrientation(LinearLayout.HORIZONTAL);
            swatches.setGravity(Gravity.CENTER);
            LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT);
            rowLp.topMargin = dp(6);
            swatches.setLayoutParams(rowLp);
            for (int i = start; i < Math.min(start + perRow, Logic.COLOURS.length); i++) {
                final int index = i;
                boolean selected = prefs.colourIndex() == i;
                Button s = new Button(this);
                s.setText("");
                if (selected) {
                    s.setCompoundDrawablesWithIntrinsicBounds(
                            R.drawable.ic_check, 0, 0, 0);
                    s.setCompoundDrawableTintList(ColorStateList.valueOf(Color.WHITE));
                }
                GradientDrawable d = new GradientDrawable();
                d.setShape(GradientDrawable.OVAL);
                d.setColor(Logic.COLOURS[i]);
                if (selected) d.setStroke(Math.max(1, dp(2)), Color.WHITE);
                else d.setStroke(Math.max(1, dp(1)), SPECULAR);
                s.setBackground(d);
                s.setContentDescription(Logic.COLOUR_NAMES[i]
                        + (selected ? ", selected" : ""));
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(48), dp(48));
                lp.setMargins(dp(6), dp(4), dp(6), dp(4));
                s.setLayoutParams(lp);
                s.setOnClickListener(v -> {
                    prefs.setAutoColour(false);
                    prefs.setManualColour(index);
                    refreshIfRunning();
                    rebuildPreserving();
                });
                swatches.addView(s);
            }
            card.addView(swatches);
        }
        TextView hint = body("Tap a colour to override the weekly rotation.");
        hint.setTextSize(13);
        hint.setTextColor(MUTED);
        hint.setGravity(Gravity.CENTER);
        card.addView(hint);
        content.addView(card);
    }

    private void buildGestures() {
        content.addView(sectionHeading("Gestures and voice", null, false));
        LinearLayout card = card();
        boolean longVoice = prefs.longPressAction() == Logic.GestureAction.VOICE;
        TextView map = body("Tap pill: expand immediately / tap card: collapse\n"
                + "Swipe away: snooze 10 minutes\n"
                + "Long-press: " + (longVoice ? "voice" : "keyboard") + "\n"
                + "Double-tap: " + (longVoice ? "keyboard" : "voice"));
        map.setPadding(0, 0, 0, dp(4));
        card.addView(map);
        Button swap = quietPill(longVoice
                ? "Swap: long-press keyboard, double-tap voice"
                : "Swap: long-press voice, double-tap keyboard", 0, v -> {
            prefs.setLongPressAction(Logic.other(prefs.longPressAction()));
            rebuildPreserving();
        });
        swap.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        card.addView(swap);
        card.addView(divider(dp(14), dp(4)));
        card.addView(toggleRow(R.drawable.ic_mic, "Speak Muse notifications aloud",
                "Off by default. When on, only Muse notification text is spoken "
                        + "with Android text-to-speech.",
                prefs.speakMuse(), v -> prefs.setSpeakMuse(v)));
        content.addView(card);
    }

    private void buildApps() {
        content.addView(sectionHeading("Apps", null, false));
        LinearLayout card = card();
        appsCountLine = new TextView(this);
        appsCountLine.setTextColor(TEXT);
        appsCountLine.setTextSize(15);
        appsCountLine.setTypeface(Typeface.create("sans-serif", Typeface.BOLD));
        card.addView(appsCountLine);
        TextView note = body("Tap Exclude and that app stops showing in the pill. "
                + "Recent notification apps are first. No broad app-list permission is used.");
        note.setTextSize(13);
        card.addView(note);
        card.addView(toggleRow(R.drawable.ic_layers, "Exclude system/status", null,
                prefs.excludeSystem(), v -> {
                    prefs.setExcludeSystem(v);
                    refreshAppsCount();
                }));
        card.addView(divider(dp(6), dp(2)));
        card.addView(toggleRow(R.drawable.ic_music, "Exclude music", null,
                prefs.excludeMusic(), v -> {
                    prefs.setExcludeMusic(v);
                    refreshAppsCount();
                }));
        card.addView(divider(dp(6), dp(2)));
        card.addView(toggleRow(R.drawable.ic_mail, "Only messages and reminders", null,
                prefs.onlyMessagesReminders(), v -> {
                    prefs.setOnlyMessagesReminders(v);
                    refreshAppsCount();
                }));

        EditText search = edit(appSearchQuery, "Search apps");
        search.setSingleLine(true);
        search.setContentDescription("Search apps");
        search.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            public void onTextChanged(CharSequence s, int a, int b, int c) {}
            public void afterTextChanged(Editable e) {
                appSearchQuery = e.toString();
                rebuildAppsList();
            }
        });
        LinearLayout.LayoutParams searchLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        searchLp.topMargin = dp(12);
        search.setLayoutParams(searchLp);
        card.addView(search);

        LinearLayout buttons = new LinearLayout(this);
        buttons.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams buttonsLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        buttonsLp.topMargin = dp(10);
        buttons.setLayoutParams(buttonsLp);
        buttons.addView(quietPill("Show all", 0, v -> {
            prefs.clearExcluded();
            rebuildAppsList();
            toast("All apps will show again");
        }), weighted(1f));
        buttons.addView(quietPill("Reset", 0, v -> {
            prefs.clearExcluded();
            prefs.clearPresets();
            rebuildPreserving();
            toast("App exclusions and presets reset");
        }), weighted(1f));
        card.addView(buttons);

        appsList = new LinearLayout(this);
        appsList.setOrientation(LinearLayout.VERTICAL);
        card.addView(appsList);
        content.addView(card);
        rebuildAppsList();
    }

    private void refreshAppsCount() {
        if (appsCountLine == null) return;
        int n = prefs.excludedCount();
        appsCountLine.setText(n == 0 ? "No apps excluded"
                : n + (n == 1 ? " app excluded" : " apps excluded"));
    }

    /** Seen notification apps first, then launchable apps. No QUERY_ALL_PACKAGES. */
    private void rebuildAppsList() {
        if (appsList == null) return;
        refreshAppsCount();
        appsList.removeAllViews();
        Map<String, String> merged = new LinkedHashMap<>(prefs.seenApps());
        try {
            Intent launch = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
            List<ResolveInfo> resolved = getPackageManager().queryIntentActivities(launch, 0);
            List<String[]> launchable = new ArrayList<>();
            for (ResolveInfo ri : resolved) {
                if (ri.activityInfo == null) continue;
                String pkg = ri.activityInfo.packageName;
                if (pkg == null || pkg.equals(getPackageName()) || merged.containsKey(pkg)) continue;
                CharSequence label = ri.loadLabel(getPackageManager());
                launchable.add(new String[]{pkg, label == null ? pkg : label.toString()});
            }
            launchable.sort((a, b) -> a[1].compareToIgnoreCase(b[1]));
            for (String[] e : launchable) merged.put(e[0], e[1]);
        } catch (RuntimeException ignored) {}
        String query = appSearchQuery.trim().toLowerCase(java.util.Locale.UK);
        List<Map.Entry<String, String>> entries = new ArrayList<>(merged.entrySet());
        entries.sort((a, b) -> {
            boolean ae = prefs.isExcluded(a.getKey()), be = prefs.isExcluded(b.getKey());
            if (ae != be) return ae ? -1 : 1;
            return 0; // keep seen-first / alphabetical order otherwise
        });
        int shown = 0;
        for (Map.Entry<String, String> e : entries) {
            String pkg = e.getKey(), name = e.getValue();
            if (!query.isEmpty()
                    && !name.toLowerCase(java.util.Locale.UK).contains(query)
                    && !pkg.toLowerCase(java.util.Locale.UK).contains(query)) continue;
            if (shown >= 60) break;
            appsList.addView(appRow(pkg, name));
            shown++;
        }
        if (shown == 0) {
            appsList.addView(body(query.isEmpty()
                    ? "No apps seen yet. When a notification arrives, its app appears here."
                    : "No apps match that search."));
        } else if (entries.size() > shown && query.isEmpty()) {
            appsList.addView(body("Showing first " + shown + ". Search to find more."));
        }
    }

    private View appRow(String pkg, String name) {
        boolean excluded = prefs.isExcluded(pkg);
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(12), dp(9), dp(12), dp(9));
        row.setBackground(excluded
                ? rounded(RECESSED, 18, GLASS, 1)
                : rounded(ELEVATED, 18, GLASS, 1));
        ImageView icon = new ImageView(this);
        try {
            Drawable d = getPackageManager().getApplicationIcon(pkg);
            icon.setImageDrawable(d);
        } catch (PackageManager.NameNotFoundException | RuntimeException e) {
            icon.setImageResource(R.drawable.ic_stat_bolt);
            icon.setColorFilter(EMERALD);
        }
        if (excluded) icon.setAlpha(0.55f);
        row.addView(icon, new LinearLayout.LayoutParams(dp(40), dp(40)));
        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        TextView t = new TextView(this);
        t.setText(name);
        t.setTextColor(excluded ? MUTED : TEXT);
        t.setTextSize(15);
        t.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        t.setSingleLine(true);
        t.setEllipsize(TextUtils.TruncateAt.END);
        TextView sub = new TextView(this);
        sub.setText(pkg);
        sub.setTextColor(MUTED);
        sub.setTextSize(11);
        sub.setSingleLine(true);
        sub.setEllipsize(TextUtils.TruncateAt.END);
        sub.setPadding(0, dp(2), 0, 0);
        texts.addView(t);
        texts.addView(sub);
        LinearLayout.LayoutParams textsLp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        textsLp.leftMargin = dp(12);
        textsLp.rightMargin = dp(8);
        row.addView(texts, textsLp);
        // Quiet either way: a long excluded list must not become a wall of
        // emerald primary pills. Emerald text marks the re-include action.
        Button toggle = quietPill(excluded ? "Show" : "Exclude", 0, v -> {
            prefs.setExcluded(pkg, !excluded);
            rebuildAppsList();
        });
        if (excluded) toggle.setTextColor(EMERALD);
        toggle.setMinWidth(dp(86));
        toggle.setMinimumWidth(dp(86));
        toggle.setPadding(dp(12), dp(6), dp(12), dp(6));
        toggle.setContentDescription((excluded ? "Show " : "Exclude ") + name);
        row.addView(toggle);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(8);
        row.setLayoutParams(lp);
        return row;
    }

    private void buildNotes() {
        content.addView(sectionHeading("Notes", null, false));
        LinearLayout card = card();
        EditText notes = edit(preservedNotes != null ? preservedNotes : prefs.notes(),
                "Quick notes, stored only on this phone");
        notesEdit = notes;
        notes.setMinLines(3);
        notes.setGravity(Gravity.TOP | Gravity.START);
        notes.setContentDescription("Quick notes");
        card.addView(notes);
        Button save = quietPill("Save notes", 0, v -> {
            prefs.setNotes(notes.getText().toString());
            preservedNotes = notes.getText().toString();
            toast("Notes saved on this phone");
        });
        LinearLayout.LayoutParams saveLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        saveLp.topMargin = dp(10);
        save.setLayoutParams(saveLp);
        card.addView(save);
        content.addView(card);
    }

    private void buildDebug() {
        content.addView(sectionHeading("Last notification debug", null, false));
        LinearLayout card = card();
        TextView note = body("If a card ever says no message text was included, "
                + "trigger the notification again, then copy this and send it to Sparky. "
                + "Warning: it can contain the notification message text. "
                + "It is held in memory only and never sent anywhere by the app.");
        note.setTextSize(13);
        note.setPadding(0, 0, 0, dp(10));
        card.addView(note);
        debugView = new TextView(this);
        debugView.setText(debugText());
        debugView.setTypeface(Typeface.MONOSPACE);
        debugView.setTextSize(11);
        debugView.setTextIsSelectable(true);
        debugView.setTextColor(SECONDARY);
        debugView.setBackground(rounded(STUDIO, 16, GLASS, 1));
        debugView.setPadding(dp(12), dp(10), dp(12), dp(10));
        card.addView(debugView);
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rowLp.topMargin = dp(10);
        row.setLayoutParams(rowLp);
        row.addView(quietPill("Refresh", 0, v -> debugView.setText(debugText())),
                weighted(1f));
        row.addView(quietPill("Copy debug", 0, v -> {
            ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm != null) {
                cm.setPrimaryClip(ClipData.newPlainText(
                        "Sparky Island notification debug", debugText()));
                Toast.makeText(this, "Debug copied. It may contain message text.",
                        Toast.LENGTH_LONG).show();
            }
        }), weighted(1.3f));
        row.addView(quietPill("Clear", 0, v -> {
            IslandBus.clearLastDebug();
            debugView.setText(debugText());
        }), weighted(1f));
        card.addView(row);
        Button testExpand = quietPill("Test Expand", R.drawable.ic_chevron_up, v -> {
            if (!overlayGranted()) {
                toast("Allow display over other apps first");
                return;
            }
            prefs.setIslandEnabled(true);
            startIsland(IslandService.ACTION_TEST_EXPAND);
            refreshHero(true);
            syncMaster(true);
            toast("Expanding popup. Tap pill once to collapse, again to expand.");
        });
        LinearLayout.LayoutParams teLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        teLp.topMargin = dp(10);
        testExpand.setLayoutParams(teLp);
        card.addView(testExpand);
        content.addView(card);
    }

    // ------------------------------------------------------------- state

    private boolean overlayGranted() { return Settings.canDrawOverlays(this); }

    private boolean micGranted() {
        return checkSelfPermission(Manifest.permission.RECORD_AUDIO)
                == PackageManager.PERMISSION_GRANTED;
    }

    private boolean statusAlertGranted() {
        return Build.VERSION.SDK_INT < 33
                || checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                        == PackageManager.PERMISSION_GRANTED;
    }

    private boolean bluetoothGranted() {
        return Build.VERSION.SDK_INT < 31
                || checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT)
                        == PackageManager.PERMISSION_GRANTED;
    }

    private boolean notificationAccessGranted() {
        String flat = Settings.Secure.getString(
                getContentResolver(), "enabled_notification_listeners");
        if (flat == null) return false;
        ComponentName mine = new ComponentName(this, IslandNotificationListener.class);
        for (String part : flat.split(":")) {
            if (mine.equals(ComponentName.unflattenFromString(part))) return true;
        }
        return false;
    }

    /** Own-service check only (all Android returns since API 26). No polling. */
    @SuppressWarnings("deprecation")
    private boolean isRunning() {
        try {
            ActivityManager am = (ActivityManager) getSystemService(Context.ACTIVITY_SERVICE);
            if (am == null) return false;
            for (ActivityManager.RunningServiceInfo info
                    : am.getRunningServices(Integer.MAX_VALUE)) {
                if (info.service != null
                        && IslandService.class.getName().equals(info.service.getClassName())) {
                    return true;
                }
            }
        } catch (RuntimeException ignored) {}
        return false;
    }

    private void startIsland(String action) {
        if (!overlayGranted()) {
            toast("Allow display over other apps first");
            return;
        }
        startForegroundService(new Intent(this, IslandService.class).setAction(action));
    }

    /** Settings changes refresh a running island; they never start a paused one. */
    private void refreshIfRunning() {
        if (isRunning()) startIsland(IslandService.ACTION_REFRESH);
    }

    private boolean wideProfile() { return currentBucket().inner(); }

    private int widthDp() {
        android.util.DisplayMetrics dm = getResources().getDisplayMetrics();
        return Math.round(dm.widthPixels / dm.density);
    }

    private String debugText() {
        String d = IslandBus.lastDebug();
        String tap = IslandBus.lastTapDebug();
        String base = d == null || d.isEmpty()
                ? "No notification captured yet. Trigger a Muse message, then tap Refresh."
                : d;
        return base + "\n\nLast pill tap: "
                + (tap == null || tap.isEmpty() ? "none yet" : tap);
    }

    private void toast(String text) {
        Toast.makeText(this, text, Toast.LENGTH_SHORT).show();
    }

    // ------------------------------------------------------------- pieces

    private LinearLayout card() {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setPadding(dp(16), dp(16), dp(16), dp(16));
        c.setElevation(dp(2));
        c.setBackground(rounded(OBSIDIAN, 24, GLASS, 1));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(14);
        c.setLayoutParams(lp);
        return c;
    }

    /** Section title, with an optional progress pill on the right. */
    private View sectionHeading(String text, String pillText, boolean pillReady) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(4), dp(14), dp(4), dp(10));
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextColor(TEXT);
        t.setTextSize(17);
        t.setTypeface(Typeface.create("sans-serif", Typeface.BOLD));
        t.setLetterSpacing(-0.01f);
        row.addView(t, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        if (pillText != null) {
            TextView pill = new TextView(this);
            pill.setText(pillText);
            pill.setTextSize(12);
            pill.setTypeface(Typeface.create("sans-serif", Typeface.BOLD));
            pill.setGravity(Gravity.CENTER);
            pill.setSingleLine(true);
            pill.setPadding(dp(12), dp(6), dp(12), dp(6));
            pill.setTextColor(pillReady ? EMERALD : AMBER);
            pill.setBackground(rounded(pillReady ? 0x1F22D38B : 0x1FF59E0B, 999,
                    pillReady ? 0x5522D38B : 0x55F59E0B, 1));
            row.addView(pill);
        }
        return row;
    }

    private TextView body(String text) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextColor(SECONDARY);
        t.setTextSize(14);
        t.setLineSpacing(0, 1.2f);
        t.setPadding(0, dp(6), 0, dp(6));
        return t;
    }

    private View divider(int topMargin, int bottomMargin) {
        View v = new View(this);
        v.setBackgroundColor(GLASS);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, dp(1)));
        lp.topMargin = dp(topMargin);
        lp.bottomMargin = dp(bottomMargin);
        v.setLayoutParams(lp);
        return v;
    }

    private LinearLayout iconDisc(int iconRes, int iconColour, int discColour,
            int discDp, int iconDp) {
        LinearLayout disc = new LinearLayout(this);
        disc.setGravity(Gravity.CENTER);
        GradientDrawable bg = new GradientDrawable();
        bg.setShape(GradientDrawable.OVAL);
        bg.setColor(discColour);
        disc.setBackground(bg);
        ImageView icon = new ImageView(this);
        icon.setImageResource(iconRes);
        icon.setColorFilter(iconColour);
        disc.addView(icon, new LinearLayout.LayoutParams(dp(iconDp), dp(iconDp)));
        disc.setMinimumWidth(dp(discDp));
        disc.setMinimumHeight(dp(discDp));
        return disc;
    }

    /** The one emerald primary action in a view (Enable, Show). */
    private Button primaryPill(String text, View.OnClickListener listener) {
        Button b = basePill(text, listener);
        b.setTextColor(ON_EMERALD);
        b.setBackground(rounded(EMERALD, 999, 0, 0));
        b.setElevation(dp(3));
        return b;
    }

    /** Quiet pill: elevated fill, glass border, optional leading vector icon. */
    private Button quietPill(String text, int iconRes, View.OnClickListener listener) {
        Button b = basePill(text, listener);
        b.setTextColor(TEXT);
        b.setBackground(rounded(ELEVATED, 999, SPECULAR, 1));
        if (iconRes != 0) {
            b.setCompoundDrawablesWithIntrinsicBounds(iconRes, 0, 0, 0);
            b.setCompoundDrawablePadding(dp(7));
            b.setCompoundDrawableTintList(ColorStateList.valueOf(EMERALD));
        }
        return b;
    }

    private Button basePill(String text, View.OnClickListener listener) {
        Button b = new Button(this);
        b.setText(text);
        b.setAllCaps(false);
        b.setTextSize(14);
        b.setTypeface(Typeface.create("sans-serif", Typeface.BOLD));
        b.setGravity(Gravity.CENTER);
        b.setMinHeight(dp(48));
        b.setMinimumHeight(dp(48));
        b.setPadding(dp(16), dp(8), dp(16), dp(8));
        b.setStateListAnimator(null);
        b.setOnClickListener(listener);
        return b;
    }

    private Switch styledSwitch() {
        Switch sw = new Switch(this);
        sw.setShowText(false);
        sw.setMinHeight(dp(48));
        sw.setMinimumHeight(dp(48));
        int[][] states = {{android.R.attr.state_checked}, {}};
        sw.setThumbTintList(new ColorStateList(states,
                new int[]{Color.WHITE, SECONDARY}));
        sw.setTrackTintList(new ColorStateList(states,
                new int[]{DEEP, 0xFF2A3648}));
        return sw;
    }

    private EditText edit(String value, String hint) {
        EditText e = new EditText(this);
        e.setText(value);
        e.setHint(hint);
        e.setTextSize(15);
        e.setTextColor(TEXT);
        e.setHintTextColor(MUTED);
        e.setBackground(rounded(ELEVATED, 16, GLASS, 1));
        e.setPadding(dp(14), dp(12), dp(14), dp(12));
        e.setMinHeight(dp(52));
        return e;
    }

    private GradientDrawable rounded(int colour, int radiusDp, int strokeColour,
            int strokeDp) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(colour);
        d.setCornerRadius(dp(radiusDp));
        if (strokeDp > 0) d.setStroke(Math.max(1, dp(strokeDp)), strokeColour);
        return d;
    }

    private LinearLayout.LayoutParams weighted(float weight) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, weight);
        lp.leftMargin = dp(3);
        lp.rightMargin = dp(3);
        return lp;
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }
}
