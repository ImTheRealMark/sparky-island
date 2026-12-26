package com.sparky.island;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.View;
import android.view.animation.LinearInterpolator;

/**
 * Two jobs, both battery-safe:
 *  - Voice waveform (7 bars): bars move only on speech RMS events from the
 *    recognizer. No polling, no continuous animation.
 *  - Music equalizer (4 bars): a small animator runs only while setActive
 *    is true AND the view is attached and visible. The service stops it on
 *    screen-off, collapse and pause; onDetached/onVisibilityChanged also
 *    stop it here so it can never run hidden.
 */
public final class WaveformView extends View {
    private static final float[] REST7 = {0.30f, 0.55f, 0.80f, 1.0f, 0.80f, 0.55f, 0.30f};
    private static final float[] REST4 = {0.45f, 0.85f, 0.60f, 0.95f};

    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float[] levels = new float[7];
    private int bars = 7;
    private int colour = 0xFF22D38B;
    private boolean active;
    private boolean equalizer;
    private ValueAnimator animator;
    private float phase;

    public WaveformView(Context c) {
        super(c);
        setContentDescription("Listening waveform");
        rest();
    }

    /** 7 for voice, 4 for the music pill equalizer. */
    public void setBars(int count) {
        bars = count == 4 ? 4 : 7;
        equalizer = bars == 4;
        rest();
        syncAnimator();
        invalidate();
    }

    public void setColour(int c) { colour = c; invalidate(); }

    public void setActive(boolean a) {
        active = a;
        if (!a) rest();
        syncAnimator();
        invalidate();
    }

    public boolean isActive() { return active; }

    /** rms roughly -2..10 from SpeechRecognizer. Shifts history left. */
    public void setRms(float rms) {
        float v = Math.max(0.10f, Math.min(1f, (rms + 2f) / 12f));
        // Centre-weighted shape so speech reads as a waveform, not a block.
        float[] shape = {0.45f, 0.70f, 0.90f, 1.0f, 0.90f, 0.70f, 0.45f};
        for (int i = 0; i < 7; i++) {
            float target = 0.16f + v * 0.84f * shape[i];
            // Slight per-bar lag keeps it organic without extra timers.
            levels[i] += (target - levels[i]) * (i == 3 ? 0.85f : 0.55f);
        }
        invalidate();
    }

    private void rest() {
        float[] src = bars == 4 ? REST4 : REST7;
        for (int i = 0; i < levels.length; i++) {
            levels[i] = i < src.length ? src[i] : 0.3f;
        }
    }

    private void syncAnimator() {
        boolean shouldRun = equalizer && active && isAttachedToWindow()
                && isShown();
        if (shouldRun && animator == null) {
            animator = ValueAnimator.ofFloat(0f, (float) (Math.PI * 2));
            animator.setDuration(900);
            animator.setRepeatCount(ValueAnimator.INFINITE);
            animator.setInterpolator(new LinearInterpolator());
            animator.addUpdateListener(a -> {
                phase = (float) a.getAnimatedValue();
                for (int i = 0; i < 4; i++) {
                    double s = Math.sin(phase * (1.0 + i * 0.37) + i * 1.7);
                    levels[i] = 0.35f + 0.55f * (float) (0.5 + 0.5 * s);
                }
                invalidate();
            });
            animator.start();
        } else if (!shouldRun && animator != null) {
            animator.cancel();
            animator = null;
            if (!active) rest();
        }
    }

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        syncAnimator();
    }

    @Override protected void onDetachedFromWindow() {
        if (animator != null) { animator.cancel(); animator = null; }
        super.onDetachedFromWindow();
    }

    @Override protected void onVisibilityChanged(View changed, int visibility) {
        super.onVisibilityChanged(changed, visibility);
        syncAnimator();
    }

    @Override protected void onDraw(Canvas canvas) {
        float w = getWidth(), h = getHeight();
        if (w <= 0 || h <= 0) return;
        float gap = bars == 4 ? w * 0.10f : w * 0.075f;
        float barW = (w - gap * (bars - 1)) / bars;
        float x = 0f;
        p.setColor(colour);
        p.setAlpha(active ? 255 : 120);
        for (int i = 0; i < bars; i++) {
            float bh = Math.max(h * 0.14f, h * Math.min(1f, levels[i]));
            float top = (h - bh) / 2f;
            canvas.drawRoundRect(new RectF(x, top, x + barW, top + bh),
                    barW / 2f, barW / 2f, p);
            x += barW + gap;
        }
        p.setAlpha(255);
    }
}
