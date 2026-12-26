package com.sparky.island;

import android.Manifest;
import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.RemoteInput;
import android.app.Service;
import android.bluetooth.BluetoothA2dp;
import android.bluetooth.BluetoothProfile;
import android.content.BroadcastReceiver;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.content.pm.ServiceInfo;
import android.graphics.Color;
import android.graphics.Outline;
import android.graphics.PixelFormat;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.Icon;
import android.net.wifi.WifiManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.provider.Settings;
import android.speech.RecognitionListener;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.TextUtils;
import android.text.style.ForegroundColorSpan;
import android.text.style.StyleSpan;
import android.view.HapticFeedbackConstants;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.view.WindowManager;
import android.view.animation.PathInterpolator;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import java.util.ArrayList;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Native morphing island overlay. One pure-black (#000000) island absorbs
 * the punch-hole camera and morphs width/height/corner-radius between
 * states with a 460ms spring (cubic-bezier 0.22,1,0.36,1), animating the
 * overlay window layout params. No WebView.
 *
 * Event-driven only: notifications, system broadcasts and touches. No
 * polling, wake locks, network or GPS. Breathing dot, music equalizer and
 * avatar blink run only while screen-on, visible and in the relevant
 * state; everything stops on screen-off/hide. A foreground service is
 * used because Android otherwise kills overlay windows.
 *
 * Companion toggles via Prefs: wrapCameraCutout, musicVisualizer and
 * stay-open behaviour has no collapse timer. Weekly/manual colour tints the
 * primary button and borders as an accent; emerald #22D38B is the default.
 */
public final class IslandService extends Service implements IslandBus.Listener {
    public static final String ACTION_START = "com.sparky.island.START";
    public static final String ACTION_STOP = "com.sparky.island.STOP";
    public static final String ACTION_REFRESH = "com.sparky.island.REFRESH";
    public static final String ACTION_TEST = "com.sparky.island.TEST";
    public static final String ACTION_CALIBRATE = "com.sparky.island.CALIBRATE";
    public static final String ACTION_TEST_EXPAND = "com.sparky.island.TEST_EXPAND";
    private static final String CHANNEL = "sparky_island";
    private static final long SNOOZE_MS = 10 * 60 * 1000L;
    private static final long MORPH_MS = 460L;

    // Design tokens (redesign spec).
    private static final int BLACK = 0xFF000000;
    private static final int OBSIDIAN = 0xFF0F141C;
    private static final int ELEVATED = 0xFF161D28;
    private static final int DARK_PILL = 0xFF1B1B1D;
    private static final int DOCK = 0xFF10151E;
    private static final int EMERALD = 0xFF22D38B;
    private static final int AMBER = 0xFFF59E0B;
    private static final int TEXT = 0xFFFFFFFF;
    private static final int TEXT_GREY = 0xFFA7B0BE;
    private static final int TEXT_DIM = 0xFF7C8798;
    private static final int GLASS_BORDER = 0x14FFFFFF;   // white ~8%
    private static final int ISLAND_BORDER = 0x12FFFFFF;  // white ~7%

    private enum State { IDLE, PILL, MUSIC_PILL, EXPANDED, VOICE, MUSIC, TOAST }

    private WindowManager wm;
    private FrameLayout root;
    private FrameLayout island;
    private GradientDrawable islandBg;
    private float islandRadiusPx;
    private LinearLayout pill;
    private SparkyView sparky;
    private TextView pillLabel;
    private TextView pillChip;
    private WaveformView pillEqualizer;
    private ImageView pillMusicIcon;
    private View breathingDot;
    private ScrollView expandedScroll;
    private LinearLayout expandedContent;
    private ScrollView musicScroll;
    private LinearLayout musicContent;
    private ScrollView voiceScroll;
    private LinearLayout voiceContent;
    private LinearLayout toastBox;
    private TextView toastLabel;
    private ImageView toastIcon;

    // Expanded live-update refs.
    private TextView expHeadline, expBody, expSource, expChip;
    private ProgressBar expProgress;
    // Music live-update refs.
    private TextView musicTitle, musicArtist, musicTimeNow, musicTimeTotal;
    private ProgressBar musicProgress;
    private ImageView musicPlayBtn;
    private Notification.Action musicPrev, musicPlay, musicNext;
    private boolean musicPlaying;
    // Voice refs.
    private TextView replyContext, replyStatus, replyState;
    private EditText replyInput;
    private TextView replySendButton, replyEditButton;
    private WaveformView waveform;
    private SpeechRecognizer recognizer;
    private boolean replyOpen;
    private boolean voiceMode;
    private boolean calibrateMode;
    private int calibrateStartX, calibrateStartY;
    private float calibrateTouchX, calibrateTouchY;

    private Notification foregroundNotification;
    private WindowManager.LayoutParams params;
    private Prefs prefs;
    private boolean initialised;
    private State state = State.IDLE;
    private boolean screenOn = true;
    private State stateBeforeScreenOff = State.IDLE;
    private boolean replyWasOpenBeforeScreenOff;
    private boolean excludedMode;
    private IslandBus.Item current;
    private IslandBus.Item pendingItem;
    private ValueAnimator morphAnimator;
    private ValueAnimator breathingAnimator;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private BroadcastReceiver alerts;
    private Runnable blinkLoop;
    private Runnable snoozeReturn;
    private Runnable autoCollapse;
    private Runnable toastReturn;
    // Custom pill touch state. No GestureDetector: its single-tap
    // confirmation waits for the double-tap timeout, which made tap-to-
    // expand feel broken and turned a second tap into double-tap reply.
    private long touchDownMs;
    private float touchDownRawX, touchDownRawY;
    private boolean touchDown;
    private boolean longPressFired;
    private boolean swipeFired;
    private long lastTapUpMs;
    private Runnable longPressTimer;

    @Override public IBinder onBind(Intent intent) { return null; }

    @Override public void onCreate() {
        super.onCreate();
        prefs = new Prefs(this);
        if (!prefs.islandEnabled()) {
            // Master toggle off: refuse to run, including boot restarts.
            // Companion sets enabled=true before explicit Start/Test.
            // startForeground first: callers use startForegroundService,
            // which requires it even when stopping immediately.
            startInForeground();
            stopSelf();
            return;
        }
        initialised = true;
        wm = (WindowManager) getSystemService(WINDOW_SERVICE);
        startInForeground();
        buildWindow();
        IslandBus.setListener(this);
        registerAlerts();
        IslandBus.Item latest = IslandBus.latest();
        // Restart/boot: pill only, never resurrect test/alert cards expanded.
        if (latest != null && !latest.isTest() && latest.kind != Logic.Kind.ALERT) {
            showItem(latest, false);
        }
        startBlink();
    }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        String action = intent == null ? ACTION_START : intent.getAction();
        if (ACTION_STOP.equals(action) || !prefs.islandEnabled()) {
            stopSelf(); return START_NOT_STICKY;
        }
        if (ACTION_CALIBRATE.equals(action)) {
            startCalibration();
        }
        if (ACTION_REFRESH.equals(action)) {
            applyLayout();
            refreshColours();
            updatePill();
            morphTo(state, false);
        }
        if (ACTION_TEST_EXPAND.equals(action)) {
            // Explicit settings button: prove expand rendering directly,
            // bypassing touch. Arrival behaviour is unchanged (pill first).
            clearStaleFlags();
            if (current != null && !IslandBus.isSuppressed(current)) {
                expandCurrent();
            } else {
                long now = System.currentTimeMillis();
                IslandBus.Item test = new IslandBus.Item("test-" + now, getPackageName(),
                        "Sparky Island", "Bag by the door", "Leave in 5 minutes",
                        Logic.Kind.MUSE, null, -1, 0);
                test.postTime = now;
                IslandBus.post(test, false);
                handler.post(() -> {
                    current = test;
                    updatePill();
                    expandCurrent();
                });
            }
            handler.post(() -> IslandBus.setLastTapDebug(
                    "Test Expand button -> EXPAND state=" + state));
        }
        if (ACTION_TEST.equals(action)) {
            // Single-shot: duplicate test intents while a test card is
            // active are ignored. Each explicit tap after dismissal gets a
            // fresh key/post time and shows exactly once.
            IslandBus.Item active = IslandBus.latest();
            if (active == null || !active.isTest()) {
                long now = System.currentTimeMillis();
                IslandBus.Item test = new IslandBus.Item("test-" + now, getPackageName(),
                        "Sparky Island", "Bag by the door", "Leave in 5 minutes",
                        Logic.Kind.MUSE, null, -1, 0);
                test.postTime = now;
                IslandBus.post(test, Logic.shouldAutoExpandOnArrival(
                        Logic.Kind.MUSE, false, true));
            }
        }
        return START_STICKY;
    }

    private void startInForeground() {
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (nm.getNotificationChannel(CHANNEL) == null) {
            NotificationChannel ch = new NotificationChannel(CHANNEL, "Sparky Island",
                    NotificationManager.IMPORTANCE_LOW);
            ch.setDescription("Keeps the Sparky island visible");
            nm.createNotificationChannel(ch);
        }
        Intent open = new Intent(this, MainActivity.class);
        PendingIntent pi = PendingIntent.getActivity(this, 1, open,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Intent reply = new Intent(this, ReplyActivity.class);
        reply.putExtra(ReplyActivity.EXTRA_MODE, "voice");
        PendingIntent replyPi = PendingIntent.getActivity(this, 2, reply,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Notification n = new Notification.Builder(this, CHANNEL)
                .setContentTitle("Sparky Island is on")
                .setContentText("Tap Sparky to reply, or use the Reply button here")
                .setSmallIcon(R.drawable.ic_stat_bolt)
                .setContentIntent(pi)
                .addAction(new Notification.Action.Builder(
                        Icon.createWithResource(this, R.drawable.ic_stat_bolt), "Reply", replyPi).build())
                .setOngoing(true)
                .build();
        foregroundNotification = n;
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(42, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
        } else {
            startForeground(42, n);
        }
    }

    // ---- Accent / companion toggles ----

    /** Emerald by default; weekly/manual colour tints primary + border. */
    private int accent() {
        int c = prefs.colour();
        return c == Logic.COLOURS[1] ? EMERALD : c;
    }

    private int onAccent() {
        int c = accent();
        double lum = (0.299 * Color.red(c) + 0.587 * Color.green(c)
                + 0.114 * Color.blue(c)) / 255.0;
        return lum > 0.45 ? BLACK : TEXT;
    }

    private boolean wrapCamera() { return prefs.wrapCameraCutout(); }
    private boolean musicVisualizer() { return prefs.musicVisualizer(); }

    // ---- Window / island construction ----

    private void buildWindow() {
        root = new FrameLayout(this);
        // Invisible 12dp touch ring around the island: the whole pill
        // surface plus a margin is tappable, even at the screen edge /
        // camera hole. Visual position is corrected in applyLayout().
        int touchPad = dp(Logic.TOUCH_PAD_DP);
        root.setPadding(touchPad, touchPad, touchPad, touchPad);
        root.setFocusableInTouchMode(true);
        root.setOnKeyListener((v, keyCode, event) -> {
            if (keyCode == KeyEvent.KEYCODE_BACK && event.getAction() == KeyEvent.ACTION_UP) {
                if (replyOpen) { closeReply(); return true; }
                if (isExpandedState()) { collapse(); return true; }
            }
            return false;
        });

        island = new FrameLayout(this);
        islandBg = new GradientDrawable();
        islandBg.setColor(BLACK);
        islandBg.setStroke(Math.max(1, dp(1) / 2), ISLAND_BORDER);
        island.setBackground(islandBg);
        island.setElevation(dp(8));
        island.setClipToOutline(true);
        island.setOutlineProvider(new ViewOutlineProvider() {
            @Override public void getOutline(View view, Outline outline) {
                outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(),
                        islandRadiusPx);
            }
        });
        island.setClickable(true);
        island.setFocusable(false);
        island.setContentDescription("Sparky island. Tap to reveal, "
                + "long-press to reply by voice, double-tap to type.");
        FrameLayout.LayoutParams islandLp = new FrameLayout.LayoutParams(dp(118), dp(36));
        islandLp.gravity = Gravity.TOP | Gravity.CENTER_HORIZONTAL;
        root.addView(island, islandLp);
        islandRadiusPx = dp(18);

        buildPill();
        expandedScroll = scrollWrap();
        expandedContent = (LinearLayout) expandedScroll.getChildAt(0);
        musicScroll = scrollWrap();
        musicContent = (LinearLayout) musicScroll.getChildAt(0);
        buildVoice();
        buildToast();
        island.addView(pill, matchParent());
        island.addView(expandedScroll, matchParent());
        island.addView(musicScroll, matchParent());
        island.addView(voiceScroll, matchParent());
        island.addView(toastBox, matchParent());
        expandedScroll.setVisibility(View.GONE);
        musicScroll.setVisibility(View.GONE);
        voiceScroll.setVisibility(View.GONE);
        toastBox.setVisibility(View.GONE);

        params = new WindowManager.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                // Touchable on purpose: never FLAG_NOT_TOUCHABLE.
                // NOT_TOUCH_MODAL lets touches outside the island window
                // pass through to the app underneath.
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                        | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                PixelFormat.TRANSLUCENT);
        params.gravity = Gravity.TOP | Gravity.CENTER_HORIZONTAL;
        applyLayout();
        refreshColours();
        attachGestures();
        updatePill();
        if (Settings.canDrawOverlays(this)) {
            wm.addView(root, params);
        } else {
            Toast.makeText(this, "Sparky Island needs display-over-apps permission",
                    Toast.LENGTH_LONG).show();
            stopSelf();
        }
    }

    private FrameLayout.LayoutParams matchParent() {
        return new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
    }

    private ScrollView scrollWrap() {
        ScrollView sv = new ScrollView(this);
        sv.setFillViewport(true);
        sv.setVerticalScrollBarEnabled(false);
        sv.setOverScrollMode(View.OVER_SCROLL_NEVER);
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        // 16dp sides; top padding clears the punch-hole camera row so the
        // header sits below it, matching the prototype.
        content.setPadding(dp(20), dp(30), dp(20), dp(20));
        sv.addView(content, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return sv;
    }

    /**
     * Pill: avatar left, headline immediately beside it, chip/equalizer/dot
     * far right. No camera spacer: pushing text to the right half clipped
     * long headlines. The black pill still absorbs the punch-hole visually
     * because it is centred on it; text ellipsizes inside its own weighted
     * slot and can never run under the chip or off the edge.
     */
    private void buildPill() {
        pill = new LinearLayout(this);
        pill.setOrientation(LinearLayout.HORIZONTAL);
        // Hard-left group: avatar + headline start at the left padding.
        // Any spare width sits after the headline, before the chip.
        pill.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        pill.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        pill.setPadding(dp(4), dp(4), dp(8), dp(4));
        // Whole pill surface is the tap target. Children never consume.
        pill.setClickable(true);
        pill.setFocusable(false);
        sparky = new SparkyView(this);
        sparky.setClickable(false);
        sparky.setFocusable(false);
        pill.addView(sparky, new LinearLayout.LayoutParams(dp(28), dp(28)));
        pillLabel = label(13, TEXT);
        pillLabel.setTypeface(Typeface.DEFAULT_BOLD);
        pillLabel.setSingleLine(true);
        pillLabel.setEllipsize(TextUtils.TruncateAt.END);
        pillLabel.setGravity(Gravity.CENTER_VERTICAL | Gravity.START);
        pillLabel.setTextAlignment(View.TEXT_ALIGNMENT_TEXT_START);
        pillLabel.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        pillLabel.setTextDirection(View.TEXT_DIRECTION_LTR);
        pillLabel.setPadding(0, 0, 0, 0);
        pillLabel.setMinWidth(0);
        pillLabel.setMinimumWidth(0);
        pillLabel.setIncludeFontPadding(false);
        LinearLayout.LayoutParams labelLp = new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        labelLp.leftMargin = dp(6); // small gap immediately after avatar
        labelLp.gravity = Gravity.START | Gravity.CENTER_VERTICAL;
        pill.addView(pillLabel, labelLp);
        pillLabel.setClickable(false);
        pillLabel.setFocusable(false);
        pillChip = label(11, AMBER);
        pillChip.setClickable(false);
        pillChip.setFocusable(false);
        pillChip.setTypeface(Typeface.DEFAULT_BOLD);
        pillChip.setSingleLine(true);
        pillChip.setPadding(dp(7), dp(2), dp(7), dp(2));
        pillChip.setBackground(chipBg(0x2EF59E0B, 0x66F59E0B));
        LinearLayout.LayoutParams chipLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        chipLp.leftMargin = dp(6);
        pill.addView(pillChip, chipLp);
        pillEqualizer = new WaveformView(this);
        pillEqualizer.setClickable(false);
        pillEqualizer.setFocusable(false);
        pillEqualizer.setBars(4);
        LinearLayout.LayoutParams eqLp = new LinearLayout.LayoutParams(dp(26), dp(17));
        eqLp.leftMargin = dp(7);
        pill.addView(pillEqualizer, eqLp);
        pillMusicIcon = new ImageView(this);
        pillMusicIcon.setClickable(false);
        pillMusicIcon.setFocusable(false);
        pillMusicIcon.setImageResource(R.drawable.ic_music);
        pillMusicIcon.setColorFilter(EMERALD);
        LinearLayout.LayoutParams miLp = new LinearLayout.LayoutParams(dp(18), dp(18));
        miLp.leftMargin = dp(7);
        pill.addView(pillMusicIcon, miLp);
        breathingDot = new View(this);
        breathingDot.setClickable(false);
        breathingDot.setFocusable(false);
        breathingDot.setContentDescription("Sparky is on");
        LinearLayout.LayoutParams dotLp = new LinearLayout.LayoutParams(dp(8), dp(8));
        dotLp.leftMargin = dp(6);
        dotLp.rightMargin = dp(4);
        pill.addView(breathingDot, dotLp);
    }

    private void buildToast() {
        toastBox = new LinearLayout(this);
        toastBox.setOrientation(LinearLayout.HORIZONTAL);
        toastBox.setGravity(Gravity.CENTER);
        toastBox.setPadding(dp(14), dp(4), dp(14), dp(4));
        toastIcon = new ImageView(this);
        toastIcon.setImageResource(R.drawable.ic_check);
        toastIcon.setColorFilter(EMERALD);
        toastBox.addView(toastIcon, new LinearLayout.LayoutParams(dp(17), dp(17)));
        toastLabel = label(13, TEXT);
        toastLabel.setTypeface(Typeface.DEFAULT_BOLD);
        toastLabel.setSingleLine(true);
        toastLabel.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.leftMargin = dp(7);
        toastBox.addView(toastLabel, lp);
    }

    // ---- Sizing and morph ----

    private boolean isExpandedState() {
        return state == State.EXPANDED || state == State.MUSIC || state == State.VOICE;
    }

    private View viewFor(State s) {
        switch (s) {
            case EXPANDED: return expandedScroll;
            case MUSIC: return musicScroll;
            case VOICE: return voiceScroll;
            case TOAST: return toastBox;
            default: return pill;
        }
    }

    private LinearLayout contentFor(State s) {
        switch (s) {
            case EXPANDED: return expandedContent;
            case MUSIC: return musicContent;
            case VOICE: return voiceContent;
            case TOAST: return toastBox;
            default: return pill;
        }
    }

    private Logic.DisplayBucket displayBucket() {
        android.util.DisplayMetrics dm = getResources().getDisplayMetrics();
        return Logic.displayBucket(Math.round(dm.widthPixels / dm.density),
                Math.round(dm.heightPixels / dm.density));
    }

    private boolean wideProfile() { return displayBucket().inner(); }

    /**
     * Target size for a state: spec size scaled by the user's size setting,
     * clamped to the screen (Fold portrait/landscape), and grown to fit
     * measured content so large text wraps instead of clipping. Height is
     * capped to the screen; scrollable content handles the rest.
     */
    private int[] targetSize(State s) {
        android.util.DisplayMetrics dm = getResources().getDisplayMetrics();
        float density = dm.density;
        int screenWDp = (int) (dm.widthPixels / density);
        int screenHDp = (int) (dm.heightPixels / density);
        float scale = prefs.sizePercent(displayBucket()) / 100f;
        int specW, specH;
        switch (s) {
            case IDLE: specW = 118; specH = 42; break;
            case MUSIC_PILL: specW = 248; specH = 44; break;
            case EXPANDED: specW = 356; specH = 344; break;
            case VOICE: specW = 356; specH = 330; break;
            case MUSIC: specW = 356; specH = 230; break;
            case TOAST: specW = 214; specH = 42; break;
            default: specW = 264; specH = 44; break; // reminder pill
        }
        int widthDp = Math.round(specW * scale);
        if ((s == State.PILL || s == State.MUSIC_PILL) && pillLabel != null
                && pillLabel.getVisibility() == View.VISIBLE) {
            // Grow the pill for long headlines (then ellipsize inside the
            // weighted label slot) instead of clipping at a fixed width.
            float textDp = pillLabel.getPaint().measureText(
                    pillLabel.getText() == null ? "" : pillLabel.getText().toString())
                    / density;
            int extrasDp = 4 + 28 + 6 + 8; // left pad, avatar, gap, right pad
            if (pillChip != null && pillChip.getVisibility() == View.VISIBLE) {
                extrasDp += 6 + Math.round(pillChip.getPaint().measureText(
                        pillChip.getText().toString()) / density) + 14;
            }
            if (pillEqualizer != null && pillEqualizer.getVisibility() == View.VISIBLE) {
                extrasDp += 7 + 26;
            }
            if (pillMusicIcon != null && pillMusicIcon.getVisibility() == View.VISIBLE) {
                extrasDp += 7 + 18;
            }
            int wanted = Math.round((extrasDp + textDp) * scale);
            widthDp = Math.max(widthDp, Math.min(wanted, 332));
        }
        if (s == State.TOAST && toastBox != null) {
            toastBox.measure(
                    View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED),
                    View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
            widthDp = Math.max(widthDp,
                    Math.round(toastBox.getMeasuredWidth() / density));
        }
        widthDp = Math.max(96, Math.min(widthDp, screenWDp - 20));
        int widthPx = dp(widthDp);
        // Measure real content at this width (large text, long headlines).
        LinearLayout content = contentFor(s);
        int measuredH = 0;
        if (content != null) {
            content.measure(
                    View.MeasureSpec.makeMeasureSpec(widthPx, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
            measuredH = content.getMeasuredHeight();
        }
        int heightPx = Math.max(dp(Math.round(specH * scale)), measuredH);
        int maxH = dp((int) (screenHDp * (screenWDp > screenHDp ? 0.88f : 0.76f)));
        heightPx = Math.min(heightPx, Math.max(dp(120), maxH));
        return new int[]{widthPx, heightPx};
    }

    private float targetRadius(State s, int heightPx) {
        if (s == State.EXPANDED || s == State.VOICE || s == State.MUSIC) {
            return Math.min(dp(36), heightPx / 2f);
        }
        return heightPx / 2f;
    }

    /** Morph the island to a state: 460ms spring on size + radius, crossfade content. */
    private void morphTo(State next, boolean animate) {
        if (island == null) return;
        State previous = state;
        state = next;
        cancelAutoCollapse();
        int[] size = targetSize(next);
        final int toW = size[0], toH = size[1];
        final float toR = targetRadius(next, toH);
        View nextView = viewFor(next);
        View prevView = viewFor(previous);
        // Border: emerald/accent in voice, quiet glass otherwise.
        int border = next == State.VOICE
                ? Color.argb(150, Color.red(accent()), Color.green(accent()), Color.blue(accent()))
                : ISLAND_BORDER;
        islandBg.setStroke(Math.max(1, dp(1) / 2), border);
        syncAmbientAnimations();

        if (morphAnimator != null) { morphAnimator.cancel(); morphAnimator = null; }
        FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) island.getLayoutParams();
        if (!animate || !screenOn || (lp.width == toW && lp.height == toH && previous == next)) {
            lp.width = toW; lp.height = toH;
            islandRadiusPx = toR;
            islandBg.setCornerRadius(toR);
            island.setLayoutParams(lp);
            island.invalidateOutline();
            showOnly(nextView);
            if (root.getParent() != null) wm.updateViewLayout(root, params);
            scheduleAutoCollapse();
            return;
        }
        final int fromW = lp.width > 0 ? lp.width : toW;
        final int fromH = lp.height > 0 ? lp.height : toH;
        final float fromR = islandRadiusPx;
        nextView.setVisibility(View.VISIBLE);
        nextView.setAlpha(prevView == nextView ? 1f : 0f);
        nextView.setTranslationY(prevView == nextView ? 0f : dp(8));
        nextView.setScaleX(prevView == nextView ? 1f : 0.985f);
        nextView.setScaleY(prevView == nextView ? 1f : 0.985f);
        if (prevView != nextView) prevView.setVisibility(View.VISIBLE);
        morphAnimator = ValueAnimator.ofFloat(0f, 1f);
        morphAnimator.setDuration(MORPH_MS);
        morphAnimator.setInterpolator(new PathInterpolator(0.22f, 1f, 0.36f, 1f));
        morphAnimator.addUpdateListener(a -> {
            float f = (float) a.getAnimatedValue();
            FrameLayout.LayoutParams p = (FrameLayout.LayoutParams) island.getLayoutParams();
            p.width = Math.round(fromW + (toW - fromW) * f);
            p.height = Math.round(fromH + (toH - fromH) * f);
            islandRadiusPx = fromR + (toR - fromR) * f;
            islandBg.setCornerRadius(islandRadiusPx);
            island.setLayoutParams(p);
            island.invalidateOutline();
            // Content crossfades in the second half, once there is room.
            if (prevView != nextView) {
                float fade = Math.max(0f, Math.min(1f, (f - 0.12f) / 0.68f));
                nextView.setAlpha(fade);
                nextView.setTranslationY(dp(8) * (1f - fade));
                float scale = 0.985f + 0.015f * fade;
                nextView.setScaleX(scale);
                nextView.setScaleY(scale);
                prevView.setAlpha(1f - fade);
            } else {
                nextView.setAlpha(1f);
            }
            if (root.getParent() != null) {
                try { wm.updateViewLayout(root, params); } catch (RuntimeException ignored) {}
            }
        });
        morphAnimator.addListener(new AnimatorListenerAdapter() {
            @Override public void onAnimationEnd(Animator animation) {
                morphAnimator = null;
                showOnly(nextView);
                scheduleAutoCollapse();
            }
            @Override public void onAnimationCancel(Animator animation) {
                morphAnimator = null;
            }
        });
        morphAnimator.start();
    }

    private void showOnly(View keep) {
        for (View v : new View[]{pill, expandedScroll, musicScroll, voiceScroll, toastBox}) {
            if (v == null) continue;
            v.setAlpha(1f);
            v.setTranslationY(0f);
            v.setScaleX(1f);
            v.setScaleY(1f);
            v.setVisibility(v == keep ? View.VISIBLE : View.GONE);
        }
        syncAmbientAnimations();
    }

    private void applyLayout() {
        if (params == null) return;
        Logic.DisplayBucket bucket = displayBucket();
        android.util.DisplayMetrics dm = getResources().getDisplayMetrics();
        int screenWDp = Math.round(dm.widthPixels / dm.density);
        // Centre can reach a punch-hole near the edge; pill may extend
        // off-screen (FLAG_LAYOUT_NO_LIMITS), centre stays tappable.
        params.x = dp(Logic.clampOffsetX(prefs.offsetX(bucket), screenWDp));
        int visualTopDp = Logic.clampOffsetY(prefs.offsetY(bucket))
                + (wrapCamera() ? 0 : 40);
        // Window top sits one touch-ring above the visual island top.
        params.y = dp(Logic.windowYForVisualTopDp(visualTopDp));
        int topPad = wrapCamera() ? dp(30) : dp(20);
        for (LinearLayout c : new LinearLayout[]{expandedContent, musicContent, voiceContent}) {
            if (c != null && c.getPaddingTop() != topPad) {
                c.setPadding(dp(20), topPad, dp(20), dp(20));
            }
        }
        if (root != null && root.getParent() != null) wm.updateViewLayout(root, params);
    }

    private void refreshColours() {
        int accent = accent();
        // Avatar may have been picked/reset in settings: reload the pill
        // emblem; expanded/music/voice headers rebuild below with fresh
        // SparkyViews. Weekly accent glow/ring applies either way.
        AvatarStore.invalidate();
        if (sparky != null) {
            sparky.reloadAvatar();
            sparky.setColour(accent);
        }
        if (pillEqualizer != null) pillEqualizer.setColour(accent);
        if (pillMusicIcon != null) pillMusicIcon.setColorFilter(accent);
        if (toastIcon != null) toastIcon.setColorFilter(accent);
        if (breathingDot != null) {
            GradientDrawable dot = new GradientDrawable();
            dot.setShape(GradientDrawable.OVAL);
            dot.setColor(accent);
            breathingDot.setBackground(dot);
        }
        if (waveform != null) waveform.setColour(accent);
        if (replyState != null) replyState.setTextColor(accent);
        if (replySendButton != null) stylePrimary(replySendButton);
        // Rebuild dynamic card content so buttons pick up the new accent,
        // without losing an open reply transcript.
        if (current != null && !excludedMode) {
            if (current.kind == Logic.Kind.MUSIC) buildMusic(current);
            else buildExpanded(current);
        }
    }

    // ---- Ambient animation gating (battery) ----

    /** Breathing dot / equalizer run only screen-on, visible, right state. */
    private void syncAmbientAnimations() {
        boolean visible = screenOn && root != null && root.getVisibility() == View.VISIBLE;
        boolean idle = visible && state == State.IDLE;
        if (idle && breathingAnimator == null && breathingDot != null) {
            breathingAnimator = ValueAnimator.ofFloat(0.35f, 1f);
            breathingAnimator.setDuration(1600);
            breathingAnimator.setRepeatMode(ValueAnimator.REVERSE);
            breathingAnimator.setRepeatCount(ValueAnimator.INFINITE);
            breathingAnimator.addUpdateListener(a -> {
                float f = (float) a.getAnimatedValue();
                breathingDot.setAlpha(f);
                float s = 0.8f + 0.35f * f;
                breathingDot.setScaleX(s);
                breathingDot.setScaleY(s);
            });
            breathingAnimator.start();
        } else if (!idle && breathingAnimator != null) {
            breathingAnimator.cancel();
            breathingAnimator = null;
            if (breathingDot != null) { breathingDot.setAlpha(1f); breathingDot.setScaleX(1f); breathingDot.setScaleY(1f); }
        }
        if (pillEqualizer != null) {
            pillEqualizer.setActive(visible && state == State.MUSIC_PILL
                    && musicPlaying && musicVisualizer());
        }
    }

    private void stopAmbientAnimations() {
        if (breathingAnimator != null) { breathingAnimator.cancel(); breathingAnimator = null; }
        if (pillEqualizer != null) pillEqualizer.setActive(false);
        if (waveform != null) waveform.setActive(false);
        if (blinkLoop != null) handler.removeCallbacks(blinkLoop);
    }

    // ---- Stay open until the user clicks ----

    private void scheduleAutoCollapse() {
        // Deliberately no timer. Once Mark taps the pill to expand, the
        // popup stays open until Done/Snooze/X/Open/reply/collapse.
        cancelAutoCollapse();
    }

    private void cancelAutoCollapse() {
        if (autoCollapse != null) { handler.removeCallbacks(autoCollapse); autoCollapse = null; }
    }

    /** Touch never starts a collapse timer; popup stays until user action. */
    private void noteInteraction() {
        cancelAutoCollapse();
    }


    // ---- Drag-to-position calibration (per display bucket) ----

    private void startCalibration() {
        calibrateMode = true;
        cancelAutoCollapse();
        expandedContent.removeAllViews();
        LinearLayout header = row(0);
        SparkyView avatar = new SparkyView(this);
        avatar.setColour(accent());
        avatar.setClickable(false);
        header.addView(avatar, new LinearLayout.LayoutParams(dp(44), dp(44)));
        TextView title = label(17, TEXT);
        title.setTypeface(medium());
        title.setText("Position · " + displayBucket().label);
        LinearLayout.LayoutParams tLp = new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        tLp.leftMargin = dp(12);
        header.addView(title, tLp);
        expandedContent.addView(header);
        TextView body = label(15, TEXT_GREY);
        body.setLineSpacing(0, 1.3f);
        body.setText("Drag this card so the pill centre sits on the camera hole, "
                + "then tap Save. Front and inner screens are saved separately.");
        LinearLayout.LayoutParams bLp = matchWrapLp();
        bLp.topMargin = dp(14);
        expandedContent.addView(body, bLp);
        LinearLayout buttons = row(dp(16));
        TextView save = primaryButton("Save", R.drawable.ic_check);
        save.setOnClickListener(v -> finishCalibration(true));
        TextView reset = darkButton("Reset", 0);
        reset.setOnClickListener(v -> {
            prefs.resetLayout(displayBucket());
            applyLayout();
            finishCalibration(false);
        });
        TextView cancel = darkButton("Cancel", 0);
        cancel.setOnClickListener(v -> finishCalibration(false));
        buttons.addView(save, weightedH(1f, 0, 52));
        buttons.addView(reset, weightedH(1f, dp(10), 52));
        buttons.addView(cancel, weightedH(1f, dp(10), 52));
        expandedContent.addView(buttons);
        morphTo(State.EXPANDED, true);
    }

    private void finishCalibration(boolean save) {
        if (save) {
            android.util.DisplayMetrics dm = getResources().getDisplayMetrics();
            int screenWDp = Math.round(dm.widthPixels / dm.density);
            int xDp = Logic.clampOffsetX(Math.round(params.x / dm.density), screenWDp);
            int yDp = Logic.clampOffsetY(Logic.visualTopForWindowYDp(
                    Math.round(params.y / dm.density))
                    - (wrapCamera() ? 0 : 40));
            Logic.DisplayBucket bucket = displayBucket();
            prefs.setLayout(bucket, xDp, yDp, prefs.sizePercent(bucket));
            Toast.makeText(this, "Saved for " + bucket.label, Toast.LENGTH_SHORT).show();
        }
        calibrateMode = false;
        applyLayout();
        morphTo(pillStateFor(current), true);
        updatePill();
    }

    private boolean handleCalibrateTouch(MotionEvent event) {
        if (!calibrateMode) return false;
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                calibrateStartX = params.x;
                calibrateStartY = params.y;
                calibrateTouchX = event.getRawX();
                calibrateTouchY = event.getRawY();
                return true;
            case MotionEvent.ACTION_MOVE:
                android.util.DisplayMetrics dm = getResources().getDisplayMetrics();
                int screenWDp = Math.round(dm.widthPixels / dm.density);
                int xDp = Logic.clampOffsetX(Math.round(
                        (calibrateStartX + event.getRawX() - calibrateTouchX) / dm.density),
                        screenWDp);
                int visualTopDp = Logic.clampOffsetY(Logic.visualTopForWindowYDp(
                        Math.round((calibrateStartY + event.getRawY()
                                - calibrateTouchY) / dm.density))
                        - (wrapCamera() ? 0 : 40))
                        + (wrapCamera() ? 0 : 40);
                params.x = dp(xDp);
                params.y = dp(Logic.windowYForVisualTopDp(visualTopDp));
                if (root.getParent() != null) wm.updateViewLayout(root, params);
                return true;
            default:
                return true;
        }
    }

    // ---- Gestures: immediate tap, long-press, double-tap, swipe ----

    /**
     * Custom touch handling for the whole island surface.
     *
     * Root cause of "won't let me expand it": GestureDetector
     * onSingleTapConfirmed waits out the double-tap timeout before
     * expanding, so the pill felt dead; tapping again inside that window
     * was classified as double-tap (reply) and never expanded. Here a
     * single tap expands immediately on finger-up, with pressed feedback
     * on finger-down. A second quick tap then triggers the remapped
     * double-tap reply action, long-press fires by timer while held, and
     * swipe snoozes from pill states. Buttons inside the expanded card
     * are clickable children and keep their own clicks; scrolling the
     * card cancels the gesture instead of snoozing.
     */
    private void attachGestures() {
        View.OnTouchListener touch = (v, event) -> handleIslandTouch(v, event);
        pill.setOnTouchListener(touch);
        toastBox.setOnTouchListener(touch);
        expandedContent.setOnTouchListener(touch);
        musicContent.setOnTouchListener(touch);
        island.setOnTouchListener(touch);
        // Root carries the invisible touch ring around the island.
        root.setOnTouchListener(touch);
    }

    /** Stale flags must never block tap-to-expand. */
    private void clearStaleFlags() {
        if (replyOpen && state != State.VOICE) {
            replyOpen = false;
            stopRecognizer();
            setWindowFocusable(false);
        }
        if (calibrateMode && state != State.EXPANDED) calibrateMode = false;
    }

    private void setPressedFeedback(boolean pressed) {
        if (island == null) return;
        island.animate().cancel();
        island.animate()
                .scaleX(pressed ? 0.97f : 1f)
                .scaleY(pressed ? 0.97f : 1f)
                .alpha(pressed ? 0.92f : 1f)
                .setDuration(pressed ? 80 : 140)
                .start();
        int border = pressed ? accent()
                : (state == State.VOICE
                        ? Color.argb(150, Color.red(accent()),
                                Color.green(accent()), Color.blue(accent()))
                        : ISLAND_BORDER);
        islandBg.setStroke(Math.max(1, dp(pressed ? 2 : 1) / (pressed ? 1 : 2)), border);
    }

    private void recordTap(String decision, float dxDp, float dyDp, long durationMs) {
        IslandBus.setLastTapDebug(decision + " state=" + state
                + " kind=" + (current == null ? "none" : current.kind)
                + " dx=" + Math.round(dxDp) + "dp dy=" + Math.round(dyDp)
                + "dp dur=" + durationMs + "ms replyOpen=" + replyOpen
                + " calibrate=" + calibrateMode);
    }

    private boolean handleIslandTouch(View v, MotionEvent event) {
        clearStaleFlags();
        float density = getResources().getDisplayMetrics().density;
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN: {
                noteInteraction();
                touchDown = true;
                longPressFired = false;
                swipeFired = false;
                touchDownMs = event.getEventTime();
                touchDownRawX = event.getRawX();
                touchDownRawY = event.getRawY();
                if (calibrateMode && v != pill) {
                    handleCalibrateTouch(event);
                    recordTap("CALIBRATE_DOWN", 0, 0, 0);
                    return true;
                }
                if (replyOpen && state == State.VOICE) {
                    recordTap("IGNORED_REPLY_OPEN", 0, 0, 0);
                    return true;
                }
                setPressedFeedback(true);
                if (longPressTimer != null) handler.removeCallbacks(longPressTimer);
                longPressTimer = () -> {
                    if (!touchDown || longPressFired || swipeFired) return;
                    if (replyOpen && state == State.VOICE) return;
                    longPressFired = true;
                    setPressedFeedback(false);
                    island.performHapticFeedback(
                            HapticFeedbackConstants.LONG_PRESS);
                    recordTap("LONG_PRESS -> " + prefs.longPressAction(),
                            0, 0, Logic.LONG_PRESS_MS);
                    openReply(prefs.longPressAction());
                };
                handler.postDelayed(longPressTimer, Logic.LONG_PRESS_MS);
                return true;
            }
            case MotionEvent.ACTION_MOVE: {
                if (!touchDown) return true;
                float dxDp = (event.getRawX() - touchDownRawX) / density;
                float dyDp = (event.getRawY() - touchDownRawY) / density;
                if (calibrateMode && v != pill) {
                    handleCalibrateTouch(event);
                    return true;
                }
                if (Math.hypot(dxDp, dyDp) > Logic.TAP_SLOP_DP) {
                    if (longPressTimer != null) {
                        handler.removeCallbacks(longPressTimer);
                    }
                    setPressedFeedback(false);
                }
                // Swipe only from pill/toast/idle: never while scrolling
                // or interacting with the expanded card.
                if (!swipeFired && !longPressFired && !isExpandedState()
                        && !(replyOpen && state == State.VOICE)) {
                    Logic.TapGesture swipe = Logic.swipeGesture(dxDp, dyDp);
                    if (swipe == Logic.TapGesture.SWIPE_SNOOZE) {
                        swipeFired = true;
                        recordTap("SWIPE_SNOOZE", dxDp, dyDp,
                                event.getEventTime() - touchDownMs);
                        snooze();
                    } else if (swipe == Logic.TapGesture.SWIPE_EXPAND) {
                        swipeFired = true;
                        recordTap("SWIPE_EXPAND", dxDp, dyDp,
                                event.getEventTime() - touchDownMs);
                        expandCurrent();
                    }
                }
                return true;
            }
            case MotionEvent.ACTION_UP: {
                if (longPressTimer != null) handler.removeCallbacks(longPressTimer);
                setPressedFeedback(false);
                float dxDp = (event.getRawX() - touchDownRawX) / density;
                float dyDp = (event.getRawY() - touchDownRawY) / density;
                long duration = event.getEventTime() - touchDownMs;
                boolean wasDown = touchDown;
                touchDown = false;
                if (!wasDown) return true;
                if (calibrateMode && v != pill) {
                    handleCalibrateTouch(event);
                    recordTap("DRAG_CALIBRATE", dxDp, dyDp, duration);
                    return true;
                }
                if (replyOpen && state == State.VOICE) {
                    recordTap("IGNORED_REPLY_OPEN", dxDp, dyDp, duration);
                    return true;
                }
                Logic.TapGesture gesture = Logic.gestureOnUp(touchDownMs,
                        event.getEventTime(), dxDp, dyDp, lastTapUpMs,
                        false, longPressFired, swipeFired);
                switch (gesture) {
                    case SINGLE_TAP:
                        lastTapUpMs = event.getEventTime();
                        if (state == State.TOAST) {
                            cancelToastReturn();
                            recordTap("SINGLE_TAP -> EXPAND (toast)",
                                    dxDp, dyDp, duration);
                            if (current != null) expandCurrent();
                            else showToast("No new notifications",
                                    R.drawable.ic_check, State.IDLE);
                        } else if (isExpandedState()) {
                            recordTap("SINGLE_TAP -> COLLAPSE",
                                    dxDp, dyDp, duration);
                            collapse();
                        } else {
                            recordTap("SINGLE_TAP -> EXPAND",
                                    dxDp, dyDp, duration);
                            expandCurrent();
                        }
                        break;
                    case DOUBLE_TAP:
                        lastTapUpMs = 0;
                        recordTap("DOUBLE_TAP -> " + prefs.doubleTapAction(),
                                dxDp, dyDp, duration);
                        openReply(prefs.doubleTapAction());
                        break;
                    case SWIPE_SNOOZE:
                        if (!isExpandedState()) {
                            recordTap("SWIPE_SNOOZE", dxDp, dyDp, duration);
                            snooze();
                        } else {
                            recordTap("SWIPE_IGNORED_EXPANDED",
                                    dxDp, dyDp, duration);
                        }
                        break;
                    case SWIPE_EXPAND:
                        recordTap("SWIPE_EXPAND", dxDp, dyDp, duration);
                        if (!isExpandedState()) expandCurrent();
                        break;
                    default:
                        recordTap("NONE (" + gesture + ")", dxDp, dyDp, duration);
                        break;
                }
                return true;
            }
            case MotionEvent.ACTION_CANCEL:
            default:
                if (longPressTimer != null) handler.removeCallbacks(longPressTimer);
                touchDown = false;
                setPressedFeedback(false);
                return true;
        }
    }

    private void expandCurrent() {
        if (current != null && IslandBus.isSuppressed(current)) {
            current = IslandBus.latest();
        }
        if (current == null) {
            // Idle tap: show a quiet hint toast, stay honest and small.
            showToast("No new notifications", R.drawable.ic_check, State.IDLE);
            return;
        }
        excludedMode = false;
        if (current.kind == Logic.Kind.MUSIC) {
            buildMusic(current);
            morphTo(State.MUSIC, true);
        } else {
            buildExpanded(current);
            morphTo(State.EXPANDED, true);
        }
    }

    private void collapse() {
        if (replyOpen) closeReply();
        cancelAutoCollapse();
        if (excludedMode) { finishExcluded(); return; }
        if (current != null && IslandBus.isSuppressed(current)) {
            current = IslandBus.latest();
        }
        // If a newer item arrived while expanded, pill shows that one.
        IslandBus.Item latest = IslandBus.latest();
        if (latest != null && (current == null || !latest.key.equals(current.key))
                && latest.kind != Logic.Kind.ALERT) {
            current = latest;
            if (current.kind == Logic.Kind.MUSIC) buildMusic(current);
            else buildExpanded(current);
        }
        morphTo(pillStateFor(current), true);
        updatePill();
    }

    private State pillStateFor(IslandBus.Item item) {
        if (item == null) return State.IDLE;
        if (item.kind == Logic.Kind.MUSIC) return State.MUSIC_PILL;
        return State.PILL;
    }

    private void snooze() {
        if (current == null) { collapse(); return; }
        final IslandBus.Item item = current;
        if (snoozeReturn != null) handler.removeCallbacks(snoozeReturn);
        if (item.isTest()) {
            // Test card is single-shot: snooze dismisses it for good.
            IslandBus.dismiss(item);
            current = IslandBus.latest();
            showToast("Snoozed", R.drawable.ic_clock, pillStateFor(current));
            updatePill();
            return;
        }
        IslandBus.snooze(item, System.currentTimeMillis() + SNOOZE_MS);
        current = IslandBus.latest();
        snoozeReturn = () -> {
            IslandBus.clearSnooze(item.key);
            IslandBus.Item back = IslandBus.byKey(item.key);
            if (back != null && !IslandBus.isSuppressed(back)) showItem(back, false);
        };
        handler.postDelayed(snoozeReturn, SNOOZE_MS);
        showToast("Snoozed 10m", R.drawable.ic_clock, pillStateFor(current));
        updatePill();
    }

    /** X on a test card dismisses it; X on a real card collapses to pill. */
    private void closeExpanded(IslandBus.Item item) {
        if (item != null && item.isTest()) {
            if (snoozeReturn != null) handler.removeCallbacks(snoozeReturn);
            IslandBus.dismiss(item);
            current = IslandBus.latest();
            morphTo(pillStateFor(current), true);
            updatePill();
        } else {
            collapse();
        }
    }

    private void showToast(String text, int iconRes, State returnState) {
        cancelToastReturn();
        cancelAutoCollapse();
        toastLabel.setText(text);
        toastIcon.setImageResource(iconRes);
        toastIcon.setColorFilter(accent());
        morphTo(State.TOAST, true);
        toastReturn = () -> {
            if (state != State.TOAST) return;
            if (current != null && current.kind == Logic.Kind.ALERT
                    && returnState == State.IDLE) {
                IslandBus.dismiss(current);
                current = IslandBus.latest();
                morphTo(pillStateFor(current), true);
            } else if (current == null
                    && (returnState == State.PILL || returnState == State.MUSIC_PILL)) {
                morphTo(State.IDLE, true);
            } else {
                morphTo(returnState, true);
            }
            updatePill();
        };
        handler.postDelayed(toastReturn, 2600);
    }

    private void cancelToastReturn() {
        if (toastReturn != null) { handler.removeCallbacks(toastReturn); toastReturn = null; }
    }

    // ---- Pill content ----

    private void updatePill() {
        if (pillLabel == null) return;
        boolean idle = current == null;
        boolean music = !idle && current.kind == Logic.Kind.MUSIC;
        pillLabel.setVisibility(idle ? View.GONE : View.VISIBLE);
        breathingDot.setVisibility(idle ? View.VISIBLE : View.GONE);
        pillEqualizer.setVisibility(music && musicVisualizer() ? View.VISIBLE : View.GONE);
        pillMusicIcon.setVisibility(music && !musicVisualizer() ? View.VISIBLE : View.GONE);
        if (idle) {
            pillChip.setVisibility(View.GONE);
            sparky.setAlert(false);
            pill.setContentDescription("Sparky island, idle. Tap for status, "
                    + "long-press to reply by voice, double-tap to type.");
        } else {
            pillLabel.setText(current.headline);
            String chip = shortTimeChip(current);
            pillChip.setText(chip);
            pillChip.setVisibility(!music && !chip.isEmpty() ? View.VISIBLE : View.GONE);
            sparky.setAlert(!isExpandedState());
            pill.setContentDescription(current.headline
                    + ". Tap to reveal, long-press to reply by voice, double-tap to type.");
        }
        syncAmbientAnimations();
    }

    // ---- Time chip parsing (only when a time is actually known) ----

    private static final Pattern LEAVE_IN = Pattern.compile(
            "(?i)\\bleave in\\s+(\\d+)\\s*(m|min|mins|minutes|h|hr|hrs|hours)\\b");
    private static final Pattern IN_TIME = Pattern.compile(
            "(?i)\\bin\\s+(\\d+)\\s*(m|min|mins|minutes|h|hr|hrs|hours)\\b");
    private static final Pattern AT_TIME = Pattern.compile(
            "(?i)\\bat\\s+(\\d{1,2}:\\d{2})\\b");

    private String timeText(IslandBus.Item item) {
        return item.headline + ". " + item.body;
    }

    private String unitShort(String unit) {
        return unit.toLowerCase(Locale.UK).startsWith("h") ? "h" : "m";
    }

    /** "Leave in 5m" / "In 5m" / "14:30", or "" when no time is known. */
    private String longTimeChip(IslandBus.Item item) {
        String t = timeText(item);
        Matcher m = LEAVE_IN.matcher(t);
        if (m.find()) return "Leave in " + m.group(1) + unitShort(m.group(2));
        m = IN_TIME.matcher(t);
        if (m.find()) return "In " + m.group(1) + unitShort(m.group(2));
        m = AT_TIME.matcher(t);
        if (m.find()) return m.group(1);
        return "";
    }

    /** Header chip under the source line: "● in 5m" / "● 14:30", or "". */
    private String headerTimeChip(IslandBus.Item item) {
        String t = timeText(item);
        Matcher m = LEAVE_IN.matcher(t);
        if (m.find()) return "\u25CF in " + m.group(1) + unitShort(m.group(2));
        m = IN_TIME.matcher(t);
        if (m.find()) return "\u25CF in " + m.group(1) + unitShort(m.group(2));
        m = AT_TIME.matcher(t);
        if (m.find()) return "\u25CF " + m.group(1);
        return "";
    }

    /** Pill-sized chip: "5m" / "14:30", or "". */
    private String shortTimeChip(IslandBus.Item item) {
        String t = timeText(item);
        Matcher m = LEAVE_IN.matcher(t);
        if (m.find()) return m.group(1) + unitShort(m.group(2));
        m = IN_TIME.matcher(t);
        if (m.find()) return m.group(1) + unitShort(m.group(2));
        m = AT_TIME.matcher(t);
        if (m.find()) return m.group(1);
        return "";
    }

    private String kindLabel(IslandBus.Item item) {
        return item.kind == Logic.Kind.MUSE ? "Reminder" : item.kind.label;
    }

    private String sourceLabel(IslandBus.Item item) {
        if (item.kind == Logic.Kind.MUSE) return "Muse";
        if (!item.context.isEmpty()) return item.context;
        return item.appLabel.isEmpty() ? kindLabel(item) : item.appLabel;
    }

    // ---- Expanded reminder / general card ----

    private void buildExpanded(IslandBus.Item item) {
        expandedContent.removeAllViews();
        String timeChip = headerTimeChip(item);
        String source = sourceLabel(item);
        String kind = kindLabel(item);

        // Header matching Mark's example: large circular emblem left, two
        // lines beside it (source, amber time pill below), Open pill and
        // circular X on the right. No chevron, no top-right amber chip.
        LinearLayout header = row(0);
        SparkyView avatar = new SparkyView(this);
        avatar.setColour(accent());
        avatar.setClickable(false);
        header.addView(avatar, new LinearLayout.LayoutParams(dp(56), dp(56)));

        LinearLayout headerText = new LinearLayout(this);
        headerText.setOrientation(LinearLayout.VERTICAL);
        headerText.setGravity(Gravity.CENTER_VERTICAL);
        expSource = label(16, 0xFFD7DEE8);
        expSource.setTypeface(medium());
        expSource.setSingleLine(true);
        expSource.setEllipsize(TextUtils.TruncateAt.END);
        expSource.setIncludeFontPadding(false);
        expSource.setText(source + " \u00B7 " + kind);
        headerText.addView(expSource);
        expChip = label(13, timeChip.isEmpty() ? TEXT_GREY : AMBER);
        expChip.setTypeface(medium());
        expChip.setIncludeFontPadding(false);
        expChip.setSingleLine(true);
        expChip.setText(timeChip.isEmpty() ? kind : timeChip);
        expChip.setPadding(dp(10), dp(4), dp(10), dp(4));
        expChip.setBackground(timeChip.isEmpty()
                ? chipBg(DARK_PILL, GLASS_BORDER)
                : chipBg(0x33F59E0B, 0x33F59E0B));
        LinearLayout.LayoutParams chipLp = wrapLp();
        chipLp.topMargin = dp(6);
        headerText.addView(expChip, chipLp);
        LinearLayout.LayoutParams htLp = new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        htLp.leftMargin = dp(14);
        header.addView(headerText, htLp);

        TextView open = darkButton("Open", 0);
        open.setTextSize(15);
        open.setMinHeight(dp(44));
        open.setMinimumHeight(dp(44));
        open.setPadding(dp(18), dp(8), dp(14), dp(8));
        open.setCompoundDrawablesWithIntrinsicBounds(0, 0, R.drawable.ic_open, 0);
        open.setCompoundDrawablePadding(dp(6));
        open.setCompoundDrawableTintList(
                android.content.res.ColorStateList.valueOf(TEXT));
        open.setContentDescription(item.kind == Logic.Kind.MUSE ? "Open Muse" : "Open");
        open.setOnClickListener(v -> openItem(item));
        LinearLayout.LayoutParams openLp = wrapLp();
        openLp.leftMargin = dp(10);
        header.addView(open, openLp);

        ImageView closeBtn = circleIcon(R.drawable.ic_close, "Close");
        closeBtn.setPadding(dp(12), dp(12), dp(12), dp(12));
        LinearLayout.LayoutParams closeLp = new LinearLayout.LayoutParams(dp(44), dp(44));
        closeLp.leftMargin = dp(10);
        closeBtn.setOnClickListener(v -> closeExpanded(item));
        header.addView(closeBtn, closeLp);

        // Quiet exclude route: long-press header/avatar/source.
        if (!getPackageName().equals(item.pkg)) {
            expSource.setOnLongClickListener(v -> { excludeCurrent(item); return true; });
            avatar.setOnLongClickListener(v -> { excludeCurrent(item); return true; });
            header.setOnLongClickListener(v -> { excludeCurrent(item); return true; });
            header.setContentDescription("Long-press to exclude " + item.appLabel);
        }
        expandedContent.addView(header);

        expHeadline = label(26, TEXT);
        expHeadline.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        expHeadline.setLetterSpacing(-0.02f);
        expHeadline.setIncludeFontPadding(false);
        expHeadline.setLineSpacing(0, 1.08f);
        expHeadline.setText(item.headline);
        LinearLayout.LayoutParams headLp = matchWrapLp();
        headLp.topMargin = dp(24);
        expandedContent.addView(expHeadline, headLp);
        expBody = label(16, TEXT_GREY);
        expBody.setIncludeFontPadding(false);
        expBody.setLineSpacing(0, 1.3f);
        expBody.setText(item.body);
        expBody.setVisibility(item.body.isEmpty() ? View.GONE : View.VISIBLE);
        LinearLayout.LayoutParams bodyLp = matchWrapLp();
        bodyLp.topMargin = dp(6);
        expandedContent.addView(expBody, bodyLp);

        expProgress = progressBar();
        LinearLayout.LayoutParams progLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(6));
        progLp.topMargin = dp(14);
        expandedContent.addView(expProgress, progLp);
        updateProgress(expProgress, item);

        // Source-app actions (answer/decline etc), secondary, capped at 3.
        // RemoteInput reply actions are covered by the reply dock.
        LinearLayout actionRow = sourceActionRow(item, null);
        if (actionRow != null) expandedContent.addView(actionRow);

        // Done and Snooze equal width, tall pills. Open lives in the header.
        LinearLayout mainRow = row(dp(22));
        TextView done = primaryButton("Done", R.drawable.ic_check);
        done.setTextSize(16);
        done.setOnClickListener(v -> {
            if (snoozeReturn != null) handler.removeCallbacks(snoozeReturn);
            IslandBus.dismiss(item);
            IslandNotificationListener.dismiss(item.key);
            current = IslandBus.latest();
            morphTo(pillStateFor(current), true);
            updatePill();
        });
        TextView snooze = darkButton("Snooze", R.drawable.ic_clock);
        snooze.setTextSize(16);
        snooze.setOnClickListener(v -> snooze());
        snooze.setContentDescription("Snooze 10 minutes");
        mainRow.addView(done, weightedH(1f, 0, 56));
        mainRow.addView(snooze, weightedH(1f, dp(12), 56));
        expandedContent.addView(mainRow);

        expandedContent.addView(replyDock(item));
    }

    private LinearLayout replyDock(IslandBus.Item item) {
        LinearLayout dock = new LinearLayout(this);
        dock.setOrientation(LinearLayout.HORIZONTAL);
        dock.setGravity(Gravity.CENTER_VERTICAL);
        dock.setPadding(dp(18), dp(8), dp(8), dp(8));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0xFF151515);
        bg.setCornerRadius(dp(999));
        bg.setStroke(Math.max(1, dp(1) / 2), 0x14FFFFFF);
        dock.setBackground(bg);
        LinearLayout.LayoutParams dockLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(64));
        dockLp.topMargin = dp(14);
        dock.setLayoutParams(dockLp);

        ImageView keyboard = new ImageView(this);
        keyboard.setImageResource(R.drawable.ic_keyboard);
        keyboard.setColorFilter(TEXT_GREY);
        keyboard.setPadding(dp(4), dp(4), dp(4), dp(4));
        keyboard.setClickable(true);
        keyboard.setFocusable(true);
        keyboard.setContentDescription("Type a reply");
        keyboard.setOnClickListener(v -> openReply(Logic.GestureAction.KEYBOARD));
        dock.addView(keyboard, new LinearLayout.LayoutParams(dp(28), dp(28)));

        TextView prompt = label(16, TEXT_GREY);
        prompt.setText(item.kind == Logic.Kind.MUSE ? "Reply to Muse..." : "Reply...");
        prompt.setSingleLine(true);
        prompt.setEllipsize(TextUtils.TruncateAt.END);
        prompt.setIncludeFontPadding(false);
        prompt.setClickable(true);
        prompt.setContentDescription("Type a reply");
        prompt.setOnClickListener(v -> openReply(Logic.GestureAction.KEYBOARD));
        LinearLayout.LayoutParams promptLp = new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        promptLp.leftMargin = dp(12);
        dock.addView(prompt, promptLp);

        ImageView mic = new ImageView(this);
        mic.setImageResource(R.drawable.ic_mic);
        mic.setColorFilter(accent());
        mic.setPadding(dp(13), dp(13), dp(13), dp(13));
        GradientDrawable micBg = new GradientDrawable();
        micBg.setShape(GradientDrawable.OVAL);
        micBg.setColor(0xFF101A15);
        micBg.setStroke(Math.max(1, dp(1)), Color.argb(220,
                Color.red(accent()), Color.green(accent()), Color.blue(accent())));
        mic.setBackground(micBg);
        mic.setElevation(dp(4));
        mic.setClickable(true);
        mic.setFocusable(true);
        mic.setContentDescription("Reply by voice");
        mic.setOnClickListener(v -> openReply(Logic.GestureAction.VOICE));
        dock.addView(mic, new LinearLayout.LayoutParams(dp(48), dp(48)));
        return dock;
    }

    /** Secondary source actions; skipTitles (lowercase contains) are handled elsewhere. */
    private LinearLayout sourceActionRow(IslandBus.Item item, String[] skipContains) {
        if (item.sbn == null || item.sbn.getNotification().actions == null) return null;
        LinearLayout actionRow = row(dp(12));
        int added = 0;
        for (Notification.Action action : item.sbn.getNotification().actions) {
            if (added >= 3 || action.title == null || action.actionIntent == null) continue;
            boolean isReply = action.getRemoteInputs() != null
                    && action.getRemoteInputs().length > 0;
            if (isReply) continue;
            String title = action.title.toString();
            if (skipContains != null) {
                String low = title.toLowerCase(Locale.UK);
                boolean skip = false;
                for (String s : skipContains) if (low.contains(s)) { skip = true; break; }
                if (skip) continue;
            }
            TextView b = darkButton(title, 0);
            b.setTextSize(13);
            b.setMinHeight(dp(42));
            b.setMinimumHeight(dp(42));
            final PendingIntent pi = action.actionIntent;
            b.setOnClickListener(v -> {
                try { pi.send(); } catch (PendingIntent.CanceledException ignored) {}
                noteInteraction();
                collapse();
            });
            actionRow.addView(b, weighted(1f, added == 0 ? 0 : dp(8)));
            added++;
        }
        return added > 0 ? actionRow : null;
    }

    private void excludeCurrent(IslandBus.Item item) {
        if (item == null || getPackageName().equals(item.pkg)) return;
        prefs.setExcluded(item.pkg, true);
        prefs.recordSeenApp(item.pkg, item.appLabel);
        IslandBus.removeQuiet(item.key);
        current = item;
        excludedMode = true;
        expandedContent.removeAllViews();
        LinearLayout header = row(0);
        SparkyView avatar = new SparkyView(this);
        avatar.setColour(accent());
        avatar.setClickable(false);
        header.addView(avatar, new LinearLayout.LayoutParams(dp(44), dp(44)));
        TextView source = label(15, TEXT_GREY);
        source.setTypeface(medium());
        source.setText("Excluded · " + item.appLabel);
        source.setSingleLine(true);
        source.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams srcLp = new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        srcLp.leftMargin = dp(8);
        header.addView(source, srcLp);
        ImageView collapseBtn = circleIcon(R.drawable.ic_close, "Close");
        collapseBtn.setPadding(dp(12), dp(12), dp(12), dp(12));
        collapseBtn.setOnClickListener(v -> collapse());
        header.addView(collapseBtn, new LinearLayout.LayoutParams(dp(44), dp(44)));
        expandedContent.addView(header);
        TextView headline = label(24, TEXT);
        headline.setTypeface(medium());
        headline.setIncludeFontPadding(false);
        headline.setText("Excluded " + item.appLabel);
        LinearLayout.LayoutParams headLp = matchWrapLp();
        headLp.topMargin = dp(18);
        expandedContent.addView(headline, headLp);
        TextView body = label(14, TEXT_GREY);
        body.setIncludeFontPadding(false);
        body.setLineSpacing(0, 1.25f);
        body.setText("No pill, card or quick reply from this app. "
                + "Change it any time in Sparky Island, Apps.");
        LinearLayout.LayoutParams bodyLp = matchWrapLp();
        bodyLp.topMargin = dp(4);
        expandedContent.addView(body, bodyLp);
        LinearLayout row = row(dp(14));
        TextView undo = primaryButton("Undo", R.drawable.ic_check);
        undo.setOnClickListener(v -> {
            prefs.setExcluded(item.pkg, false);
            excludedMode = false;
            IslandBus.allowRepost(item);
            IslandBus.post(item, true);
        });
        TextView done = darkButton("Done", 0);
        done.setOnClickListener(v -> collapse());
        row.addView(undo, weighted(1.2f, 0));
        row.addView(done, weighted(1f, dp(8)));
        expandedContent.addView(row);
        morphTo(State.EXPANDED, true);
        updatePill();
    }

    private void finishExcluded() {
        excludedMode = false;
        IslandBus.Item next = IslandBus.latest();
        current = next;
        morphTo(pillStateFor(current), true);
        updatePill();
    }

    // ---- Music expanded ----

    private void buildMusic(IslandBus.Item item) {
        musicContent.removeAllViews();
        musicPrev = musicPlay = musicNext = null;
        musicPlaying = false;
        if (item.sbn != null && item.sbn.getNotification().actions != null) {
            for (Notification.Action action : item.sbn.getNotification().actions) {
                if (action.title == null || action.actionIntent == null) continue;
                String t = action.title.toString().toLowerCase(Locale.UK);
                if (t.contains("prev") || t.contains("previous") || t.contains("rewind")) {
                    musicPrev = action;
                } else if (t.contains("next") || t.contains("skip")) {
                    musicNext = action;
                } else if (t.contains("pause")) {
                    musicPlay = action;
                    musicPlaying = true;
                } else if (t.contains("play") || t.contains("resume")) {
                    musicPlay = action;
                    musicPlaying = false;
                }
            }
        }
        LinearLayout header = row(0);
        // Album tile from the notification large icon when present,
        // otherwise Sparky's avatar. Never a blank box.
        FrameLayout tile = new FrameLayout(this);
        GradientDrawable tileBg = new GradientDrawable();
        tileBg.setColor(ELEVATED);
        tileBg.setCornerRadius(dp(14));
        tileBg.setStroke(Math.max(1, dp(1) / 2), GLASS_BORDER);
        tile.setBackground(tileBg);
        tile.setClipToOutline(true);
        tile.setOutlineProvider(new ViewOutlineProvider() {
            @Override public void getOutline(View view, Outline outline) {
                outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), dp(14));
            }
        });
        Drawable art = albumArt(item);
        if (art != null) {
            ImageView artView = new ImageView(this);
            artView.setImageDrawable(art);
            artView.setScaleType(ImageView.ScaleType.CENTER_CROP);
            tile.addView(artView, matchParent());
        } else {
            SparkyView avatar = new SparkyView(this);
            avatar.setColour(accent());
            avatar.setClickable(false);
            tile.addView(avatar, matchParent());
        }
        header.addView(tile, new LinearLayout.LayoutParams(dp(56), dp(56)));
        LinearLayout titles = new LinearLayout(this);
        titles.setOrientation(LinearLayout.VERTICAL);
        titles.setGravity(Gravity.CENTER_VERTICAL);
        musicTitle = label(17, TEXT);
        musicTitle.setTypeface(Typeface.DEFAULT_BOLD);
        musicTitle.setSingleLine(true);
        musicTitle.setEllipsize(TextUtils.TruncateAt.END);
        musicTitle.setText(item.headline);
        musicArtist = label(14, TEXT_GREY);
        musicArtist.setSingleLine(true);
        musicArtist.setEllipsize(TextUtils.TruncateAt.END);
        musicArtist.setText(item.body.isEmpty() ? sourceLabel(item) : item.body);
        titles.addView(musicTitle);
        titles.addView(musicArtist);
        LinearLayout.LayoutParams titlesLp = new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        titlesLp.leftMargin = dp(12);
        header.addView(titles, titlesLp);
        ImageView collapseBtn = circleIcon(R.drawable.ic_close, "Close");
        collapseBtn.setPadding(dp(12), dp(12), dp(12), dp(12));
        collapseBtn.setOnClickListener(v -> collapse());
        LinearLayout.LayoutParams colLp = new LinearLayout.LayoutParams(dp(44), dp(44));
        colLp.leftMargin = dp(8);
        header.addView(collapseBtn, colLp);
        musicContent.addView(header);

        musicProgress = progressBar();
        LinearLayout.LayoutParams progLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(6));
        progLp.topMargin = dp(12);
        musicContent.addView(musicProgress, progLp);
        LinearLayout times = row(dp(6));
        musicTimeNow = label(11, TEXT_DIM);
        musicTimeTotal = label(11, TEXT_DIM);
        times.addView(musicTimeNow, wrapLp());
        View spacer = new View(this);
        times.addView(spacer, new LinearLayout.LayoutParams(0, dp(1), 1f));
        times.addView(musicTimeTotal, wrapLp());
        musicContent.addView(times);
        updateMusicProgress(item);

        // Transport from the notification's own actions where available.
        LinearLayout transport = row(dp(6));
        transport.setGravity(Gravity.CENTER);
        ImageView prev = transportButton(R.drawable.ic_prev, "Previous track", musicPrev);
        musicPlayBtn = transportButton(
                musicPlaying ? R.drawable.ic_pause : R.drawable.ic_play,
                musicPlaying ? "Pause" : "Play", musicPlay);
        // Play/pause is the one accent control in this view.
        GradientDrawable playBg = new GradientDrawable();
        playBg.setShape(GradientDrawable.OVAL);
        playBg.setColor(accent());
        musicPlayBtn.setBackground(playBg);
        musicPlayBtn.setColorFilter(onAccent());
        ImageView next = transportButton(R.drawable.ic_next, "Next track", musicNext);
        transport.addView(prev, new LinearLayout.LayoutParams(dp(52), dp(52)));
        LinearLayout.LayoutParams playLp = new LinearLayout.LayoutParams(dp(58), dp(58));
        playLp.leftMargin = dp(18);
        playLp.rightMargin = dp(18);
        transport.addView(musicPlayBtn, playLp);
        transport.addView(next, new LinearLayout.LayoutParams(dp(52), dp(52)));
        musicContent.addView(transport);

        LinearLayout extras = sourceActionRow(item,
                new String[]{"prev", "previous", "rewind", "next", "skip",
                        "play", "pause", "resume"});
        if (extras != null) musicContent.addView(extras);
        syncAmbientAnimations();
    }

    private Drawable albumArt(IslandBus.Item item) {
        try {
            if (item.sbn == null) return null;
            Icon icon = item.sbn.getNotification().getLargeIcon();
            if (icon == null) return null;
            return icon.loadDrawable(this);
        } catch (RuntimeException e) {
            return null;
        }
    }

    private ImageView transportButton(int iconRes, String desc, Notification.Action action) {
        ImageView b = new ImageView(this);
        b.setImageResource(iconRes);
        b.setColorFilter(TEXT);
        b.setPadding(dp(12), dp(12), dp(12), dp(12));
        GradientDrawable bg = new GradientDrawable();
        bg.setShape(GradientDrawable.OVAL);
        bg.setColor(DARK_PILL);
        bg.setStroke(Math.max(1, dp(1) / 2), GLASS_BORDER);
        b.setBackground(bg);
        b.setContentDescription(desc);
        if (action != null && action.actionIntent != null) {
            b.setClickable(true);
            b.setFocusable(true);
            final PendingIntent pi = action.actionIntent;
            b.setOnClickListener(v -> {
                try { pi.send(); } catch (PendingIntent.CanceledException ignored) {}
                noteInteraction();
            });
        } else {
            b.setAlpha(0.35f);
            b.setContentDescription(desc + " unavailable");
        }
        return b;
    }

    private void updateMusicProgress(IslandBus.Item item) {
        if (musicProgress == null) return;
        updateProgress(musicProgress, item);
        if (item.progress >= 0 && item.progressMax > 0) {
            musicTimeNow.setText(formatTime(item.progress));
            musicTimeTotal.setText(formatTime(item.progressMax));
        } else {
            musicTimeNow.setText("0:00");
            musicTimeTotal.setText("--:--");
        }
    }

    private String formatTime(int seconds) {
        if (seconds < 0) seconds = 0;
        return String.format(Locale.UK, "%d:%02d", seconds / 60, seconds % 60);
    }

    private ProgressBar progressBar() {
        ProgressBar bar = new ProgressBar(this, null,
                android.R.attr.progressBarStyleHorizontal);
        bar.setProgressTintList(android.content.res.ColorStateList.valueOf(accent()));
        bar.setProgressBackgroundTintList(
                android.content.res.ColorStateList.valueOf(ELEVATED));
        bar.setVisibility(View.GONE);
        return bar;
    }

    private void updateProgress(ProgressBar bar, IslandBus.Item item) {
        if (bar == null) return;
        if (item.progress >= 0 && item.progressMax > 0) {
            bar.setVisibility(View.VISIBLE);
            bar.setMax(item.progressMax);
            bar.setProgress(Math.min(item.progress, item.progressMax));
        } else {
            bar.setVisibility(View.GONE);
        }
    }

    // ---- Voice / type reply ----

    private void buildVoice() {
        voiceScroll = scrollWrap();
        voiceContent = (LinearLayout) voiceScroll.getChildAt(0);
        LinearLayout header = row(0);
        replyContext = label(16, TEXT_GREY);
        replyContext.setIncludeFontPadding(false);
        replyContext.setMaxLines(2);
        replyContext.setEllipsize(TextUtils.TruncateAt.END);
        header.addView(replyContext, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        ImageView close = circleIcon(R.drawable.ic_close, "Close reply");
        close.setPadding(dp(12), dp(12), dp(12), dp(12));
        close.setOnClickListener(v -> closeReply());
        LinearLayout.LayoutParams closeLp = new LinearLayout.LayoutParams(dp(44), dp(44));
        closeLp.leftMargin = dp(10);
        header.addView(close, closeLp);
        voiceContent.addView(header);

        LinearLayout waveRow = row(dp(28));
        waveform = new WaveformView(this);
        waveform.setBars(7);
        waveform.setColour(accent());
        waveRow.addView(waveform, new LinearLayout.LayoutParams(dp(92), dp(44)));
        replyState = label(16, accent());
        replyState.setTypeface(medium());
        replyState.setIncludeFontPadding(false);
        replyState.setSingleLine(true);
        replyState.setEllipsize(TextUtils.TruncateAt.END);
        replyState.setGravity(Gravity.END);
        waveRow.addView(replyState, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView respeak = darkButton("Re-speak", 0);
        respeak.setTextSize(14);
        respeak.setMinHeight(dp(40));
        respeak.setMinimumHeight(dp(40));
        respeak.setPadding(dp(14), dp(6), dp(14), dp(6));
        respeak.setOnClickListener(v -> startVoiceInOverlay());
        LinearLayout.LayoutParams rsLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rsLp.leftMargin = dp(10);
        waveRow.addView(respeak, rsLp);
        voiceContent.addView(waveRow);

        // Transcript card: slate, rounded, editable.
        replyInput = new EditText(this);
        replyInput.setHint("Your reply will appear here");
        replyInput.setTextColor(TEXT);
        replyInput.setHintTextColor(TEXT_DIM);
        replyInput.setTextSize(16);
        replyInput.setTypeface(Typeface.create("sans-serif", Typeface.NORMAL));
        replyInput.setIncludeFontPadding(false);
        replyInput.setMinLines(1);
        replyInput.setMaxLines(4);
        replyInput.setGravity(Gravity.CENTER_VERTICAL);
        GradientDrawable inputBg = new GradientDrawable();
        inputBg.setColor(DOCK);
        inputBg.setCornerRadius(dp(22));
        inputBg.setStroke(Math.max(1, dp(1) / 2), GLASS_BORDER);
        replyInput.setBackground(inputBg);
        replyInput.setPadding(dp(18), dp(14), dp(18), dp(14));
        LinearLayout.LayoutParams ip = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        ip.topMargin = dp(22);
        ip.height = dp(64);
        voiceContent.addView(replyInput, ip);

        replyStatus = label(12, TEXT_DIM);
        replyStatus.setVisibility(View.GONE);
        LinearLayout.LayoutParams stLp = matchWrapLp();
        stLp.topMargin = dp(8);
        voiceContent.addView(replyStatus, stLp);

        // Edit Text / Voice toggle left, one primary right (wider, wraps).
        LinearLayout buttons = row(dp(18));
        replyEditButton = darkButton("Edit Text", 0);
        replyEditButton.setOnClickListener(v -> {
            if (voiceMode) switchToTyping();
            else startVoiceInOverlay();
        });
        replySendButton = primaryButton("Open Muse to send", R.drawable.ic_open);
        replySendButton.setOnClickListener(v -> sendFromPanel());
        replyEditButton.setTextSize(15);
        replySendButton.setTextSize(15);
        replyEditButton.setMinHeight(dp(52));
        replyEditButton.setMinimumHeight(dp(52));
        replySendButton.setMinHeight(dp(52));
        replySendButton.setMinimumHeight(dp(52));
        replyEditButton.setPadding(dp(20), dp(8), dp(20), dp(8));
        replySendButton.setPadding(dp(20), dp(8), dp(20), dp(8));
        buttons.addView(replyEditButton, wrapLp());
        View spacer = new View(this);
        buttons.addView(spacer, new LinearLayout.LayoutParams(0, dp(1), 1f));
        buttons.addView(replySendButton, wrapLp());
        voiceContent.addView(buttons);
    }

    private void setReplyStatus(String text) {
        replyStatus.setText(text == null ? "" : text);
        replyStatus.setVisibility(text == null || text.isEmpty() ? View.GONE : View.VISIBLE);
        if (state == State.VOICE) morphTo(State.VOICE, true);
    }

    private void openReply(Logic.GestureAction action) {
        cancelAutoCollapse();
        cancelToastReturn();
        replyOpen = true;
        voiceMode = action == Logic.GestureAction.VOICE;
        // Replying to context: grey prefix, white headline.
        String headline = current == null ? "Sparky" : current.headline;
        SpannableString ctx = new SpannableString("Replying to " + headline);
        ctx.setSpan(new ForegroundColorSpan(TEXT_GREY), 0, 12, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        ctx.setSpan(new ForegroundColorSpan(TEXT), 12, ctx.length(),
                Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        ctx.setSpan(new StyleSpan(Typeface.BOLD), 12, ctx.length(),
                Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        replyContext.setText(ctx);
        Logic.ReplyRoute route = Logic.replyRoute(hasRemoteInput(current),
                claudeShareAvailable());
        // Honest label: only RemoteInput truly sends.
        replySendButton.setText(Logic.sendButtonLabel(route));
        stylePrimary(replySendButton);
        // Honesty lives in the primary label itself (Send reply only for
        // RemoteInput, otherwise Open Muse to send); status line is for
        // errors, matching the prototype's clean spacing.
        setReplyStatusQuiet("");
        replyEditButton.setText(voiceMode ? "Edit Text" : "Voice");
        replyState.setText(voiceMode ? "Listening..." : "Type your reply");
        waveform.setActive(voiceMode);
        setWindowFocusable(true);
        morphTo(State.VOICE, true);
        if (voiceMode) {
            Vibrator vib = (Vibrator) getSystemService(VIBRATOR_SERVICE);
            if (vib != null) vib.vibrate(
                    VibrationEffect.createOneShot(45, VibrationEffect.DEFAULT_AMPLITUDE));
            startVoiceInOverlay();
        } else {
            focusReplyInput();
        }
    }

    private void setReplyStatusQuiet(String text) {
        replyStatus.setText(text);
        replyStatus.setVisibility(text.isEmpty() ? View.GONE : View.VISIBLE);
    }

    private void switchToTyping() {
        voiceMode = false;
        stopRecognizer();
        setMicrophoneForeground(false);
        sparky.setListening(false);
        waveform.setActive(false);
        replyState.setText("Type your reply");
        replyEditButton.setText("Voice");
        focusReplyInput();
    }

    private void focusReplyInput() {
        replyInput.requestFocus();
        replyInput.setSelection(replyInput.length());
        replyInput.post(() -> {
            InputMethodManager imm = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
            if (imm != null) imm.showSoftInput(replyInput, InputMethodManager.SHOW_IMPLICIT);
        });
    }

    private void closeReply() {
        replyOpen = false;
        voiceMode = false;
        if (waveform != null) waveform.setActive(false);
        stopRecognizer();
        setMicrophoneForeground(false);
        sparky.setListening(false);
        InputMethodManager imm = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
        if (imm != null && replyInput.getWindowToken() != null) {
            imm.hideSoftInputFromWindow(replyInput.getWindowToken(), 0);
        }
        setWindowFocusable(false);
        if (pendingItem != null) {
            current = pendingItem;
            pendingItem = null;
            excludedMode = false;
            refreshColours();
            morphTo(pillStateFor(current), true);
            updatePill();
            return;
        }
        // Back to the expanded card it came from.
        if (current != null && current.kind == Logic.Kind.MUSIC) {
            buildMusic(current);
            morphTo(State.MUSIC, true);
        } else if (current != null) {
            if (!excludedMode) buildExpanded(current);
            morphTo(State.EXPANDED, true);
        } else {
            morphTo(State.IDLE, true);
        }
        updatePill();
    }

    private void setWindowFocusable(boolean focusable) {
        if (focusable) {
            params.flags &= ~WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE;
            // Keyboard-safe: window resizes, transcript scrolls into view.
            params.softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE;
        } else {
            params.flags |= WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE;
            params.softInputMode = WindowManager.LayoutParams.SOFT_INPUT_STATE_UNSPECIFIED;
        }
        if (root != null && root.getParent() != null) {
            try { wm.updateViewLayout(root, params); } catch (RuntimeException ignored) {}
        }
    }

    private void startVoiceInOverlay() {
        voiceMode = true;
        replyEditButton.setText("Edit Text");
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO)
                != PackageManager.PERMISSION_GRANTED) {
            replyState.setText("Mic needed");
            setReplyStatus("Microphone permission needed. Open Sparky Island, "
                    + "finish the microphone setup step, then try again.");
            return;
        }
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            replyState.setText("Type instead");
            setReplyStatus("Speech recognition is not available on this phone. Type instead.");
            return;
        }
        stopRecognizer();
        setMicrophoneForeground(true);
        sparky.setListening(true);
        waveform.setActive(true);
        replyState.setText("Listening...");
        setReplyStatusQuiet("");
        recognizer = SpeechRecognizer.createSpeechRecognizer(this);
        recognizer.setRecognitionListener(new RecognitionListener() {
            public void onReadyForSpeech(Bundle p) { replyState.setText("Listening..."); }
            public void onBeginningOfSpeech() { replyState.setText("Listening..."); }
            public void onRmsChanged(float rms) { waveform.setRms(rms); }
            public void onBufferReceived(byte[] b) {}
            public void onEndOfSpeech() {
                sparky.setListening(false);
                waveform.setActive(false);
                replyState.setText("Check, then send");
                setMicrophoneForeground(false);
            }
            public void onError(int error) {
                sparky.setListening(false);
                waveform.setActive(false);
                replyState.setText("Voice missed that");
                setMicrophoneForeground(false);
                setReplyStatus("Voice did not catch that (" + error
                        + "). Tap Re-speak, or Edit Text to type.");
            }
            public void onResults(Bundle results) {
                ArrayList<String> heard =
                        results.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
                if (heard != null && !heard.isEmpty()) {
                    replyInput.setText(heard.get(0));
                    replyInput.setSelection(replyInput.length());
                }
            }
            public void onPartialResults(Bundle partial) {
                ArrayList<String> heard =
                        partial.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
                if (heard != null && !heard.isEmpty()) replyInput.setText(heard.get(0));
            }
            public void onEvent(int type, Bundle p) {}
        });
        Intent intent = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
        intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
        intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.UK.toLanguageTag());
        intent.putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true);
        intent.putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, getPackageName());
        try {
            recognizer.startListening(intent);
        } catch (RuntimeException e) {
            sparky.setListening(false);
            waveform.setActive(false);
            setMicrophoneForeground(false);
            replyState.setText("Voice unavailable");
            setReplyStatus("Voice could not start here. Type, or use Reply "
                    + "in the Sparky Island notification.");
        }
    }

    /** Declare mic use only while listening; typing never needs it. */
    private void setMicrophoneForeground(boolean mic) {
        if (Build.VERSION.SDK_INT < 34 || foregroundNotification == null) return;
        try {
            int type = ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
                    | (mic ? ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE : 0);
            startForeground(42, foregroundNotification, type);
        } catch (RuntimeException ignored) {
            // Recognizer error handling in the panel explains the fallback.
        }
    }

    private void stopRecognizer() {
        if (recognizer != null) { recognizer.destroy(); recognizer = null; }
    }

    private boolean hasRemoteInput(IslandBus.Item item) {
        if (item == null || item.sbn == null) return false;
        Notification n = item.sbn.getNotification();
        if (n.actions == null) return false;
        for (Notification.Action a : n.actions) {
            if (a.getRemoteInputs() != null && a.getRemoteInputs().length > 0
                    && a.actionIntent != null) return true;
        }
        return false;
    }

    private boolean claudeShareAvailable() {
        Intent share = new Intent(Intent.ACTION_SEND).setType("text/plain")
                .setPackage("com.facebook.aura");
        return getPackageManager().queryIntentActivities(share, 0).size() > 0;
    }

    private void sendFromPanel() {
        String text = replyInput.getText().toString().trim();
        if (text.isEmpty()) { setReplyStatus("Nothing to send yet"); return; }
        stopRecognizer();
        setMicrophoneForeground(false);
        sparky.setListening(false);
        if (hasRemoteInput(current) && tryRemoteInputReply(text)) {
            replyInput.setText("");
            finishReply();
            showToast("Reply sent", R.drawable.ic_check, pillStateFor(current));
            updatePill();
            return;
        }
        Logic.ReplyRoute route = Logic.replyRoute(false, claudeShareAvailable());
        if (route == Logic.ReplyRoute.OPEN_CLAUDE_TO_SEND) {
            Intent share = new Intent(Intent.ACTION_SEND);
            share.setType("text/plain");
            share.putExtra(Intent.EXTRA_TEXT, text);
            share.setPackage("com.facebook.aura");
            share.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            try {
                startActivity(share);
                replyInput.setText("");
                finishReply();
                showToast("Not sent yet. Press send in Muse",
                        R.drawable.ic_open, pillStateFor(current));
                updatePill();
                return;
            } catch (RuntimeException ignored) { /* fall through to explicit copy */ }
        }
        ClipboardManager cm = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
        if (cm != null) cm.setPrimaryClip(ClipData.newPlainText("Sparky reply", text));
        Intent launch = getPackageManager().getLaunchIntentForPackage("com.facebook.aura");
        if (launch != null) {
            launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(launch);
        }
        replyInput.setText("");
        finishReply();
        showToast("Copied. Paste in Muse and send", R.drawable.ic_open,
                pillStateFor(current));
        updatePill();
    }

    private void finishReply() {
        replyOpen = false;
        voiceMode = false;
        if (waveform != null) waveform.setActive(false);
        setWindowFocusable(false);
        if (pendingItem != null) {
            current = pendingItem;
            pendingItem = null;
            refreshColours();
        }
    }

    /** Lightweight music refresh: texts/progress/play state, no rebuild. */
    private void updateMusicLive(IslandBus.Item item) {
        boolean playing = musicPlaying;
        if (item.sbn != null && item.sbn.getNotification().actions != null) {
            for (Notification.Action action : item.sbn.getNotification().actions) {
                if (action.title == null) continue;
                String t = action.title.toString().toLowerCase(Locale.UK);
                if (t.contains("pause")) playing = true;
                else if (t.contains("play") || t.contains("resume")) playing = false;
            }
        }
        musicPlaying = playing;
        if (musicTitle != null) musicTitle.setText(item.headline);
        if (musicArtist != null) {
            musicArtist.setText(item.body.isEmpty() ? sourceLabel(item) : item.body);
        }
        if (musicPlayBtn != null) {
            musicPlayBtn.setImageResource(musicPlaying ? R.drawable.ic_pause : R.drawable.ic_play);
            musicPlayBtn.setContentDescription(musicPlaying ? "Pause" : "Play");
        }
        updateMusicProgress(item);
        updatePill();
    }

    private boolean tryRemoteInputReply(String text) {
        if (current == null || current.sbn == null) return false;
        Notification n = current.sbn.getNotification();
        if (n.actions == null) return false;
        for (Notification.Action action : n.actions) {
            if (action.getRemoteInputs() == null || action.actionIntent == null) continue;
            for (RemoteInput ri : action.getRemoteInputs()) {
                Intent fill = new Intent();
                Bundle results = new Bundle();
                results.putCharSequence(ri.getResultKey(), text);
                RemoteInput.addResultsToIntent(new RemoteInput[]{ri}, fill, results);
                try {
                    action.actionIntent.send(this, 0, fill);
                    return true;
                } catch (PendingIntent.CanceledException e) {
                    return false;
                }
            }
        }
        return false;
    }

    private void openItem(IslandBus.Item item) {
        try {
            if (item.sbn != null && item.sbn.getNotification().contentIntent != null) {
                item.sbn.getNotification().contentIntent.send();
            } else {
                Intent launch = getPackageManager().getLaunchIntentForPackage(
                        item.kind == Logic.Kind.MUSE ? "com.facebook.aura" : item.pkg);
                if (launch != null) {
                    launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    startActivity(launch);
                }
            }
        } catch (PendingIntent.CanceledException | RuntimeException ignored) {}
        collapse();
    }

    // ---- Incoming items ----

    @Override public void onItem(IslandBus.Item item, boolean expand) {
        handler.post(() -> showItem(item, expand));
    }

    @Override public void onRemoved(String key) {
        handler.post(() -> {
            if (pendingItem != null && pendingItem.key.equals(key)) pendingItem = null;
            if (current != null && current.key.equals(key) && !excludedMode) {
                IslandBus.Item next = IslandBus.latest();
                if (replyOpen) {
                    // Keep the reply open; context item is gone, send route
                    // re-checks RemoteInput at send time and stays honest.
                    current = next;
                    return;
                }
                current = next;
                if (isExpandedState()) {
                    if (current == null) morphTo(State.IDLE, true);
                    else if (current.kind == Logic.Kind.MUSIC) {
                        buildMusic(current); morphTo(State.MUSIC, true);
                    } else {
                        buildExpanded(current); morphTo(State.EXPANDED, true);
                    }
                } else if (state != State.TOAST) {
                    morphTo(pillStateFor(current), true);
                }
                updatePill();
            }
        });
    }

    private void showItem(IslandBus.Item item, boolean expand) {
        if (item == null || IslandBus.isSuppressed(item)) return;
        boolean sameItem = current != null && current.key.equals(item.key);
        // Live updates (timer/music/download/navigation) refresh in place.
        if (sameItem && !expand && (item.kind == Logic.Kind.TIMER
                || item.kind == Logic.Kind.MUSIC || item.kind == Logic.Kind.DOWNLOAD
                || item.kind == Logic.Kind.NAVIGATION)) {
            current = item;
            if (item.kind == Logic.Kind.MUSIC) {
                updateMusicLive(item);
            } else {
                if (expHeadline != null) expHeadline.setText(item.headline);
                if (expBody != null) {
                    expBody.setText(item.body);
                    expBody.setVisibility(item.body.isEmpty() ? View.GONE : View.VISIBLE);
                }
                updateProgress(expProgress, item);
                if (state == State.EXPANDED) morphTo(State.EXPANDED, true);
            }
            updatePill();
            return;
        }
        // Never yank an open reply or expanded card for a background alert.
        if (replyOpen) { pendingItem = item; return; }
        if (item.kind == Logic.Kind.ALERT && isExpandedState()) return;
        if (!expand && isExpandedState() && !sameItem) return;
        excludedMode = false;
        current = item;
        refreshColours();
        updatePill();
        if (expand) {
            expandCurrent();
        } else if (item.kind == Logic.Kind.ALERT) {
            showToast(item.headline, R.drawable.ic_check, State.IDLE);
        } else {
            morphTo(pillStateFor(item), true);
        }
    }

    // ---- System alerts / screen state ----

    private void registerAlerts() {
        alerts = new BroadcastReceiver() {
            @Override public void onReceive(Context context, Intent intent) {
                String a = intent.getAction();
                if (a == null) return;
                switch (a) {
                    case Intent.ACTION_POWER_CONNECTED: alert("Charger connected"); break;
                    case Intent.ACTION_POWER_DISCONNECTED: alert("Charger disconnected"); break;
                    case Intent.ACTION_HEADSET_PLUG:
                        alert(intent.getIntExtra("state", 0) == 1
                                ? "Headphones connected" : "Headphones disconnected");
                        break;
                    case BluetoothA2dp.ACTION_CONNECTION_STATE_CHANGED:
                        int btState = intent.getIntExtra(BluetoothProfile.EXTRA_STATE, -1);
                        if (btState == BluetoothProfile.STATE_CONNECTED) {
                            alert("Bluetooth audio connected");
                        } else if (btState == BluetoothProfile.STATE_DISCONNECTED) {
                            alert("Bluetooth audio disconnected");
                        }
                        break;
                    case WifiManager.WIFI_STATE_CHANGED_ACTION:
                        int wifi = intent.getIntExtra(WifiManager.EXTRA_WIFI_STATE, -1);
                        if (wifi == WifiManager.WIFI_STATE_ENABLED) alert("Wi-Fi on");
                        else if (wifi == WifiManager.WIFI_STATE_DISABLED) alert("Wi-Fi off");
                        break;
                    case Intent.ACTION_AIRPLANE_MODE_CHANGED:
                        alert(intent.getBooleanExtra("state", false)
                                ? "Airplane mode on" : "Airplane mode off");
                        break;
                    case Intent.ACTION_SCREEN_OFF:
                        if (screenOn) {
                            stateBeforeScreenOff = state;
                            replyWasOpenBeforeScreenOff = replyOpen;
                        }
                        screenOn = false;
                        cancelAutoCollapse();
                        cancelToastReturn();
                        stopAmbientAnimations();
                        if (replyOpen) {
                            replyOpen = false;
                            stopRecognizer();
                            setMicrophoneForeground(false);
                            sparky.setListening(false);
                            setWindowFocusable(false);
                        }
                        // Hidden while screen is off, but preserve whether
                        // the user had expanded the popup. Do not collapse it.
                        root.setVisibility(View.INVISIBLE);
                        break;
                    case Intent.ACTION_SCREEN_ON:
                        if (!screenOn) {
                            screenOn = true;
                            root.setVisibility(View.VISIBLE);
                            State restore = stateBeforeScreenOff;
                            if (restore == State.VOICE && !replyWasOpenBeforeScreenOff) {
                                restore = current != null && current.kind == Logic.Kind.MUSIC
                                        ? State.MUSIC : State.EXPANDED;
                            }
                            if (restore == State.TOAST) restore = pillStateFor(current);
                            if (current == null && (restore == State.EXPANDED
                                    || restore == State.MUSIC || restore == State.VOICE)) {
                                restore = State.IDLE;
                            }
                            // Restore exactly once, without a timer and
                            // without treating it as a new arrival.
                            morphTo(restore, false);
                            updatePill();
                            startBlink();
                        }
                        break;
                    case Intent.ACTION_CONFIGURATION_CHANGED:
                        applyLayout();
                        updatePill();
                        morphTo(state, false);
                        break;
                    default: break;
                }
            }
        };
        IntentFilter f = new IntentFilter();
        f.addAction(Intent.ACTION_POWER_CONNECTED);
        f.addAction(Intent.ACTION_POWER_DISCONNECTED);
        f.addAction(Intent.ACTION_HEADSET_PLUG);
        f.addAction(BluetoothA2dp.ACTION_CONNECTION_STATE_CHANGED);
        f.addAction(WifiManager.WIFI_STATE_CHANGED_ACTION);
        f.addAction(Intent.ACTION_AIRPLANE_MODE_CHANGED);
        f.addAction(Intent.ACTION_SCREEN_OFF);
        f.addAction(Intent.ACTION_SCREEN_ON);
        f.addAction(Intent.ACTION_CONFIGURATION_CHANGED);
        registerReceiver(alerts, f);
    }

    private void alert(String title) {
        long now = System.currentTimeMillis();
        IslandBus.Item alert = new IslandBus.Item("alert-" + title + "-" + now,
                getPackageName(), "Sparky Island", title, "", Logic.Kind.ALERT,
                null, -1, 0);
        alert.postTime = now;
        IslandBus.post(alert, false);
    }

    private void startBlink() {
        if (blinkLoop != null) handler.removeCallbacks(blinkLoop);
        blinkLoop = new Runnable() {
            @Override public void run() {
                if (screenOn && root != null && root.getVisibility() == View.VISIBLE) {
                    sparky.setBlink(true);
                    handler.postDelayed(() -> sparky.setBlink(false), 140);
                }
                if (screenOn) handler.postDelayed(this, 4200);
            }
        };
        if (screenOn) handler.postDelayed(blinkLoop, 4200);
    }

    @Override public void onDestroy() {
        if (initialised) {
            IslandBus.setListener(null);
            IslandBus.clear();
        }
        handler.removeCallbacksAndMessages(null);
        stopAmbientAnimations();
        stopRecognizer();
        if (morphAnimator != null) morphAnimator.cancel();
        if (alerts != null) {
            try { unregisterReceiver(alerts); } catch (RuntimeException ignored) {}
        }
        if (root != null && root.getParent() != null) wm.removeView(root);
        super.onDestroy();
    }

    // ---- Small view helpers ----

    private Typeface medium() {
        return Typeface.create("sans-serif-medium", Typeface.NORMAL);
    }

    private TextView label(int sizeSp, int colour) {
        TextView t = new TextView(this);
        t.setTextSize(sizeSp);
        t.setTextColor(colour);
        t.setTypeface(Typeface.create("sans-serif", Typeface.NORMAL));
        t.setIncludeFontPadding(false);
        return t;
    }

    private LinearLayout row(int topMarginDp) {
        LinearLayout r = new LinearLayout(this);
        r.setOrientation(LinearLayout.HORIZONTAL);
        r.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = topMarginDp;
        r.setLayoutParams(lp);
        return r;
    }

    private LinearLayout.LayoutParams wrapLp() {
        return new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
    }

    private LinearLayout.LayoutParams matchWrapLp() {
        return new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
    }

    private LinearLayout.LayoutParams weighted(float weight, int leftMarginPx) {
        return weightedH(weight, leftMarginPx, 46);
    }

    private LinearLayout.LayoutParams weightedH(float weight, int leftMarginPx, int heightDp) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(heightDp), weight);
        lp.leftMargin = leftMarginPx;
        return lp;
    }

    private GradientDrawable chipBg(int fill, int stroke) {
        GradientDrawable d = new GradientDrawable();
        d.setCornerRadius(dp(999));
        d.setColor(fill);
        d.setStroke(Math.max(1, dp(1) / 2), stroke);
        return d;
    }

    private ImageView circleIcon(int iconRes, String desc) {
        ImageView b = new ImageView(this);
        b.setImageResource(iconRes);
        b.setColorFilter(TEXT);
        b.setPadding(dp(7), dp(7), dp(7), dp(7));
        GradientDrawable bg = new GradientDrawable();
        bg.setShape(GradientDrawable.OVAL);
        bg.setColor(DARK_PILL);
        bg.setStroke(Math.max(1, dp(1) / 2), GLASS_BORDER);
        b.setBackground(bg);
        b.setClickable(true);
        b.setFocusable(true);
        b.setContentDescription(desc);
        return b;
    }

    private TextView primaryButton(String text, int iconRes) {
        TextView b = baseButton(text, iconRes);
        stylePrimary(b);
        return b;
    }

    private void stylePrimary(TextView b) {
        if (b == null) return;
        b.setTextColor(onAccent());
        b.setCompoundDrawableTintList(
                android.content.res.ColorStateList.valueOf(onAccent()));
        GradientDrawable d = new GradientDrawable();
        d.setCornerRadius(dp(999));
        d.setColor(accent());
        b.setBackground(d);
        b.setElevation(0);
        b.setStateListAnimator(null);
    }

    private TextView darkButton(String text, int iconRes) {
        TextView b = baseButton(text, iconRes);
        b.setTextColor(TEXT);
        b.setCompoundDrawableTintList(
                android.content.res.ColorStateList.valueOf(TEXT));
        GradientDrawable d = new GradientDrawable();
        d.setCornerRadius(dp(999));
        d.setColor(DARK_PILL);
        d.setStroke(Math.max(1, dp(1) / 2), 0x0FFFFFFF);
        b.setBackground(d);
        return b;
    }

    /**
     * Custom pill button: a TextView, not an Android Button, so there is
     * no default Material elevation, state-list animator, all-caps,
     * min-height or letter-spacing making the popup look old-fashioned.
     * Exact 46dp height, 999 radius, medium weight, pressed scale/alpha.
     */
    private TextView baseButton(String text, int iconRes) {
        TextView b = new TextView(this);
        b.setText(text);
        b.setAllCaps(false);
        b.setTextSize(15);
        b.setTypeface(medium());
        b.setLetterSpacing(0f);
        b.setMaxLines(2);
        b.setEllipsize(TextUtils.TruncateAt.END);
        b.setIncludeFontPadding(false);
        b.setGravity(Gravity.CENTER);
        b.setClickable(true);
        b.setFocusable(true);
        b.setElevation(0);
        b.setStateListAnimator(null);
        if (iconRes != 0) {
            b.setCompoundDrawablesWithIntrinsicBounds(iconRes, 0, 0, 0);
            b.setCompoundDrawablePadding(dp(6));
        }
        b.setMinHeight(dp(46));
        b.setMinimumHeight(dp(46));
        b.setMinWidth(0);
        b.setMinimumWidth(0);
        b.setPadding(dp(12), dp(8), dp(12), dp(8));
        b.setOnTouchListener((v, event) -> {
            switch (event.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    v.animate().scaleX(0.97f).scaleY(0.97f).alpha(0.88f)
                            .setDuration(90).start();
                    break;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    v.animate().scaleX(1f).scaleY(1f).alpha(1f)
                            .setDuration(140).start();
                    break;
                default:
                    break;
            }
            return false;
        });
        return b;
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }
}
