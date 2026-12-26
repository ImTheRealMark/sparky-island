package com.sparky.island;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.view.View;

/**
 * Circular avatar emblem. Default is Sparky's actual Muse avatar head;
 * a downloader can choose their own Muse avatar image in settings
 * (AvatarStore, private on-phone copy). Circularly masked so no square
 * crop edges ever show. Weekly colour drives ring/glow/status only; the
 * avatar itself is never recoloured, so likeness stays exact.
 */
public final class SparkyView extends View {
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final Path clip = new Path();
    private int colour = 0xFF22D38B;
    private boolean blink;
    private boolean listening;
    private boolean alert;
    private Bitmap avatar;
    private boolean customAvatar;

    public SparkyView(Context c) {
        super(c);
        setContentDescription("Avatar");
        loadAvatar();
    }
    public void setColour(int c) { colour = c; invalidate(); }
    public void setBlink(boolean b) { if (blink != b) { blink = b; invalidate(); } }
    public void setListening(boolean l) { if (listening != l) { listening = l; invalidate(); } }
    public void setAlert(boolean a) { if (alert != a) { alert = a; invalidate(); } }

    /** Reload after the user picks/resets an avatar in settings. */
    public void reloadAvatar() {
        AvatarStore.invalidate();
        loadAvatar();
        invalidate();
    }

    private void loadAvatar() {
        avatar = AvatarStore.bitmap(getContext());
        customAvatar = AvatarStore.currentIsCustom();
    }

    @Override protected void onDraw(Canvas canvas) {
        float w = getWidth(), h = getHeight();
        float cx = w / 2f, cy = h / 2f, s = Math.min(w, h);
        float radius = s * 0.475f;
        // Soft weekly-colour glow, kept inside the view so the pill edge
        // stays clean. Applies around custom avatars too.
        p.setStyle(Paint.Style.FILL);
        p.setColor(colour);
        p.setAlpha(listening ? 70 : 34);
        canvas.drawCircle(cx, cy, s * 0.50f, p);
        p.setAlpha(255);
        // Dark disc behind avatar (bundled asset background is transparent).
        p.setColor(0xFF000000);
        canvas.drawCircle(cx, cy, radius, p);
        if (avatar != null) {
            int save = canvas.save();
            clip.reset();
            clip.addCircle(cx, cy, radius, Path.Direction.CW);
            canvas.clipPath(clip);
            float dip = blink ? s * 0.012f : 0f;
            RectF dest;
            if (customAvatar) {
                // Custom image is already centre-cropped square: fill the
                // circle exactly, no peeking offset, no square corners.
                dest = new RectF(cx - radius, cy - radius + dip,
                        cx + radius, cy + radius + dip);
            } else {
                // Bundled Sparky: slightly oversize inside the circle,
                // hat/hair fill the mask, face centred.
                dest = new RectF(cx - radius * 1.05f, cy - radius * 1.34f + dip,
                        cx + radius * 1.05f, cy + radius * 0.76f + dip);
            }
            canvas.drawBitmap(avatar, null, dest, p);
            canvas.restoreToCount(save);
        }
        // Fine ring: weekly accent normally, emerald while listening.
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(Math.max(1.5f, s * 0.030f));
        p.setColor(listening ? 0xFF22D38B : colour);
        p.setAlpha(235);
        canvas.drawCircle(cx, cy, radius, p);
        p.setAlpha(255);
        p.setStyle(Paint.Style.FILL);
        if (alert || listening) {
            float dotR = s * 0.085f;
            float dx = cx + radius * 0.78f, dy = cy + radius * 0.78f;
            p.setColor(0xFF05070B);
            canvas.drawCircle(dx, dy, dotR * 1.45f, p);
            p.setColor(listening ? 0xFF22D38B : 0xFFF59E0B);
            canvas.drawCircle(dx, dy, dotR, p);
        }
    }
}
