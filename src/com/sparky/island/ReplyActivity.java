package com.sparky.island;

import android.Manifest;
import android.app.Activity;
import android.app.Notification;
import android.app.RemoteInput;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.speech.RecognitionListener;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;
import android.view.Gravity;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;
import java.util.ArrayList;
import java.util.Locale;

/**
 * Lightweight reply card. Voice uses supported Android SpeechRecognizer.
 * Send route order: notification RemoteInput reply if the source app
 * offered one, otherwise share/open Muse with the text, otherwise copy
 * the text and open Muse. Accessibility is never used to type for the user.
 */
public final class ReplyActivity extends Activity {
    public static final String EXTRA_MODE = "mode";       // voice | keyboard
    public static final String EXTRA_KEY = "notif_key";
    private static final String MUSE_PACKAGE = "com.facebook.aura";

    private EditText input;
    private TextView status;
    private SpeechRecognizer recognizer;
    private String notifKey;

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        notifKey = getIntent().getStringExtra(EXTRA_KEY);
        Prefs prefs = new Prefs(this);
        int colour = prefs.colour();

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setGravity(Gravity.CENTER_HORIZONTAL);
        root.setPadding(dp(18), dp(18), dp(18), dp(18));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0xFF0B1018); bg.setCornerRadius(dp(28));
        bg.setStroke(dp(2), colour);
        root.setBackground(bg);

        SparkyView sparky = new SparkyView(this);
        sparky.setColour(colour);
        root.addView(sparky, new LinearLayout.LayoutParams(dp(116), dp(116)));

        TextView title = new TextView(this);
        title.setText("Reply with Sparky");
        title.setTextColor(Color.WHITE); title.setTextSize(20);
        title.setGravity(Gravity.CENTER);
        root.addView(title);

        status = new TextView(this);
        status.setTextColor(0xFFB9C4D4); status.setTextSize(13);
        status.setGravity(Gravity.CENTER);
        IslandBus.Item item = IslandBus.byKey(notifKey);
        if (item != null) {
            StringBuilder sb = new StringBuilder("Replying to: ").append(item.headline);
            if (!item.body.isEmpty() && !item.body.equals(item.headline)) {
                sb.append(" — ").append(item.body);
            }
            if (!item.context.isEmpty() && !item.context.equals(item.headline)) {
                sb.append("  (").append(item.context).append(")");
            }
            status.setText(sb.toString());
        } else {
            status.setText("Reply with Sparky. Muse has no direct send button for other apps, "
                    + "so this opens Muse with your text ready to send.");
        }
        root.addView(status);

        input = new EditText(this);
        input.setHint("Type or speak your reply");
        input.setTextColor(Color.WHITE);
        input.setHintTextColor(0xFF7C8AA0);
        input.setMinLines(2);
        GradientDrawable inputBg = new GradientDrawable();
        inputBg.setColor(0xFF16202F); inputBg.setCornerRadius(dp(16));
        input.setBackground(inputBg);
        input.setPadding(dp(14), dp(10), dp(14), dp(10));
        LinearLayout.LayoutParams ip = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        ip.topMargin = dp(12);
        root.addView(input, ip);

        // Two rows: send full width, Voice/Cancel equal below. Long labels
        // such as "Open Muse to send" can never clip Cancel.
        Logic.ReplyRoute route = Logic.replyRoute(hasRemoteInput(item), claudeShareAvailable());
        Button send = button(Logic.sendButtonLabel(route), colour, true, R.drawable.ic_check);
        send.setOnClickListener(v -> sendReply());
        LinearLayout.LayoutParams sendLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        sendLp.topMargin = dp(12);
        root.addView(send, sendLp);
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        Button mic = button("Voice", colour, false, R.drawable.ic_mic);
        Button cancel = button("Cancel", colour, false, 0);
        mic.setOnClickListener(v -> startVoice());
        cancel.setOnClickListener(v -> finish());
        LinearLayout.LayoutParams half = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        half.setMargins(dp(3), 0, dp(3), 0);
        LinearLayout.LayoutParams half2 = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        half2.setMargins(dp(3), 0, dp(3), 0);
        row.addView(mic, half); row.addView(cancel, half2);
        LinearLayout.LayoutParams rp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rp.topMargin = dp(8);
        root.addView(row, rp);

        LinearLayout outer = new LinearLayout(this);
        outer.setGravity(Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        outer.setPadding(dp(14), dp(54), dp(14), 0);
        outer.addView(root, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        setContentView(outer);
        getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE);

        // Start after the window is attached/focused; starting the recognizer
        // or keyboard in onCreate races Android focus on some phones.
        boolean voiceMode = "voice".equals(getIntent().getStringExtra(EXTRA_MODE));
        root.postDelayed(() -> {
            if (voiceMode) startVoice();
            else {
                input.requestFocus();
                android.view.inputmethod.InputMethodManager imm =
                        (android.view.inputmethod.InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
                if (imm != null) imm.showSoftInput(input, android.view.inputmethod.InputMethodManager.SHOW_IMPLICIT);
            }
        }, 250);
    }

    private Button button(String text, int colour, boolean primary, int iconRes) {
        Button b = new Button(this);
        b.setText(text); b.setAllCaps(false); b.setTextSize(15);
        b.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        b.setMaxLines(2); b.setIncludeFontPadding(false);
        b.setGravity(Gravity.CENTER);
        if (iconRes != 0) {
            b.setCompoundDrawablesWithIntrinsicBounds(iconRes, 0, 0, 0);
            b.setCompoundDrawablePadding(dp(6));
            b.setCompoundDrawableTintList(android.content.res.ColorStateList.valueOf(
                    primary ? Color.WHITE : 0xFFDCE6F2));
        }
        b.setMinHeight(dp(52)); b.setMinimumHeight(dp(52));
        b.setPadding(dp(14), dp(10), dp(14), dp(10));
        b.setTextColor(primary ? Color.WHITE : 0xFFDCE6F2);
        GradientDrawable d = new GradientDrawable();
        d.setCornerRadius(dp(999));
        d.setColor(primary ? colour : 0xFF1B2839);
        if (!primary) d.setStroke(dp(1), colour);
        b.setBackground(d);
        return b;
    }

    private void startVoice() {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, 7);
            status.setText("Microphone permission needed for voice reply");
            return;
        }
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            status.setText("Speech recognition is not available on this phone");
            return;
        }
        Vibrator vib = (Vibrator) getSystemService(VIBRATOR_SERVICE);
        if (vib != null) vib.vibrate(VibrationEffect.createOneShot(45, VibrationEffect.DEFAULT_AMPLITUDE));
        stopRecognizer();
        recognizer = SpeechRecognizer.createSpeechRecognizer(this);
        recognizer.setRecognitionListener(new RecognitionListener() {
            public void onReadyForSpeech(Bundle p) { status.setText("Listening… speak now"); }
            public void onBeginningOfSpeech() {}
            public void onRmsChanged(float rms) {}
            public void onBufferReceived(byte[] b) {}
            public void onEndOfSpeech() { status.setText("Got it. Check the text, then Send."); }
            public void onError(int error) { status.setText("Voice did not catch that. Try again or type."); }
            public void onResults(Bundle results) {
                ArrayList<String> heard = results.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
                if (heard != null && !heard.isEmpty()) {
                    input.setText(heard.get(0));
                    input.setSelection(input.length());
                }
            }
            public void onPartialResults(Bundle partial) {
                ArrayList<String> heard = partial.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
                if (heard != null && !heard.isEmpty()) input.setText(heard.get(0));
            }
            public void onEvent(int type, Bundle p) {}
        });
        Intent intent = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
        intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
        intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.UK.toLanguageTag());
        intent.putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true);
        intent.putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, getPackageName());
        recognizer.startListening(intent);
    }

    private void sendReply() {
        String text = input.getText().toString().trim();
        if (text.isEmpty()) { status.setText("Nothing to send yet"); return; }
        if (tryRemoteInputReply(text)) {
            Toast.makeText(this, "Reply sent", Toast.LENGTH_SHORT).show();
            finish();
            return;
        }
        handToMuse(text);
        finish();
    }

    private boolean tryRemoteInputReply(String text) {
        IslandBus.Item item = IslandBus.byKey(notifKey);
        if (item == null || item.sbn == null) return false;
        Notification n = item.sbn.getNotification();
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
                } catch (android.app.PendingIntent.CanceledException e) {
                    return false;
                }
            }
        }
        return false;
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
                .setPackage(MUSE_PACKAGE);
        return getPackageManager().queryIntentActivities(share, 0).size() > 0;
    }

    /**
     * Muse exposes no public send API/intent. Share only fills the compose
     * box, so say "not sent yet" plainly. Copy+paste is an explicit last
     * resort, never presented as a successful send.
     */
    private void handToMuse(String text) {
        if (claudeShareAvailable()) {
            Intent share = new Intent(Intent.ACTION_SEND);
            share.setType("text/plain");
            share.putExtra(Intent.EXTRA_TEXT, text);
            share.setPackage(MUSE_PACKAGE);
            try {
                startActivity(share);
                Toast.makeText(this, "Not sent yet. Press send in Muse.", Toast.LENGTH_LONG).show();
                return;
            } catch (RuntimeException ignored) { /* fall through to explicit copy */ }
        }
        ClipboardManager cm = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
        if (cm != null) cm.setPrimaryClip(ClipData.newPlainText("Sparky reply", text));
        Intent launch = getPackageManager().getLaunchIntentForPackage(MUSE_PACKAGE);
        if (launch != null) startActivity(launch);
        else startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse("https://muse.ai")));
        Toast.makeText(this, "Reply copied. Paste it in Muse and press send.", Toast.LENGTH_LONG).show();
    }

    @Override public void onRequestPermissionsResult(int requestCode, String[] permissions,
            int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == 7 && grantResults.length > 0
                && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
            startVoice();
        } else if (requestCode == 7) {
            status.setText("Microphone permission needed for voice reply. Type instead.");
        }
    }

    private void stopRecognizer() {
        if (recognizer != null) { recognizer.destroy(); recognizer = null; }
    }

    @Override protected void onDestroy() { stopRecognizer(); super.onDestroy(); }
    private int dp(int v) { return Math.round(v * getResources().getDisplayMetrics().density); }
}
