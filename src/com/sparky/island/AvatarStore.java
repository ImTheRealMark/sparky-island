package com.sparky.island;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Matrix;
import android.media.ExifInterface;
import android.net.Uri;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;

/**
 * Avatar image storage. Default is the bundled Sparky avatar. A downloader
 * can instead choose their own Muse avatar image/screenshot with the
 * system photo picker; only that one selected image is read (no media
 * library permission), centre-cropped square, downscaled, and copied into
 * private app storage. No internet, no account, nothing leaves the phone.
 * Any failure falls back to bundled Sparky, never a blank circle.
 */
public final class AvatarStore {
    private AvatarStore() {}

    private static final String FILE_NAME = "custom_avatar.png";
    private static final String TEMP_NAME = "custom_avatar.tmp.png";

    private static Bitmap cached;
    private static boolean cachedCustom;
    private static int cachedVersion = -1;

    private static File file(Context c) {
        return new File(c.getFilesDir(), FILE_NAME);
    }

    /** True when a usable custom avatar copy exists on this phone. */
    public static synchronized boolean hasCustom(Context c) {
        File f = file(c);
        return Logic.shouldUseCustomAvatar(
                new Prefs(c).customAvatarChosen(), f.isFile(), f.length());
    }

    /**
     * Current avatar bitmap: custom copy when chosen and decodable,
     * otherwise bundled Sparky. Cached until the version changes or
     * invalidate() is called after a picker/reset refresh.
     */
    public static synchronized Bitmap bitmap(Context c) {
        int version = new Prefs(c).customAvatarVersion();
        if (cached != null && cachedVersion == version) return cached;
        Bitmap next = null;
        boolean custom = false;
        if (hasCustom(c)) {
            try {
                next = BitmapFactory.decodeFile(file(c).getAbsolutePath());
                custom = next != null;
            } catch (RuntimeException | OutOfMemoryError ignored) {
                next = null;
                custom = false;
            }
        }
        if (next == null) {
            custom = false;
            try {
                next = BitmapFactory.decodeResource(
                        c.getResources(), R.drawable.sparky_avatar_head);
            } catch (RuntimeException | OutOfMemoryError ignored) {
                next = null;
            }
        }
        cached = next;
        cachedCustom = custom;
        cachedVersion = version;
        return cached;
    }

    /** Whether the cached bitmap is the user's custom image. Call after bitmap(). */
    public static synchronized boolean currentIsCustom() {
        return cachedCustom;
    }

    /** Force the next bitmap() call to reload from storage. */
    public static synchronized void invalidate() {
        cached = null;
        cachedCustom = false;
        cachedVersion = -1;
    }

    /**
     * Import the single image the user picked. Bounds are read first and
     * decoding is sampled, so a huge screenshot/photo is never decoded at
     * full size. EXIF rotation/mirroring is applied, then centre square
     * crop, downscale to Logic.AVATAR_MAX_PX, and private PNG copy via a
     * temp file so a failed import never destroys the previous avatar.
     * Returns false for unsupported/corrupt/unreadable images.
     */
    public static boolean importFromUri(Context c, Uri uri) {
        if (uri == null) return false;
        Bitmap decoded = null;
        Bitmap oriented = null;
        Bitmap square = null;
        try {
            BitmapFactory.Options bounds = new BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            try (InputStream in = c.getContentResolver().openInputStream(uri)) {
                if (in == null) return false;
                BitmapFactory.decodeStream(in, null, bounds);
            }
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return false;

            int orientation = readOrientation(c, uri);

            BitmapFactory.Options opts = new BitmapFactory.Options();
            opts.inSampleSize = Logic.avatarSampleSize(
                    bounds.outWidth, bounds.outHeight, Logic.AVATAR_MAX_PX);
            opts.inPreferredConfig = Bitmap.Config.ARGB_8888;
            try (InputStream in = c.getContentResolver().openInputStream(uri)) {
                if (in == null) return false;
                decoded = BitmapFactory.decodeStream(in, null, opts);
            }
            if (decoded == null) return false;

            oriented = applyOrientation(decoded, orientation);
            if (oriented != decoded) {
                decoded.recycle();
                decoded = null;
            }

            int[] crop = Logic.avatarCentreCrop(
                    oriented.getWidth(), oriented.getHeight());
            if (crop[2] <= 0) return false;
            Bitmap cropped = Bitmap.createBitmap(
                    oriented, crop[0], crop[1], crop[2], crop[2]);
            if (cropped != oriented) {
                oriented.recycle();
                oriented = null;
            }
            square = cropped;
            if (square.getWidth() > Logic.AVATAR_MAX_PX) {
                Bitmap scaled = Bitmap.createScaledBitmap(square,
                        Logic.AVATAR_MAX_PX, Logic.AVATAR_MAX_PX, true);
                if (scaled != square) {
                    square.recycle();
                    square = scaled;
                }
            }

            File temp = new File(c.getFilesDir(), TEMP_NAME);
            try (FileOutputStream out = new FileOutputStream(temp)) {
                if (!square.compress(Bitmap.CompressFormat.PNG, 100, out)) {
                    temp.delete();
                    return false;
                }
                out.flush();
            }
            File target = file(c);
            File backup = new File(c.getFilesDir(), TEMP_NAME + ".bak");
            if (backup.exists()) backup.delete();
            boolean hadPrevious = target.exists();
            if (hadPrevious && !target.renameTo(backup)) {
                temp.delete();
                return false;
            }
            if (!temp.renameTo(target)) {
                // Roll back so a failed import keeps the previous avatar.
                if (hadPrevious) backup.renameTo(target);
                temp.delete();
                return false;
            }
            if (backup.exists()) backup.delete();
            new Prefs(c).setCustomAvatarChosen(true);
            invalidate();
            return bitmap(c) != null && currentIsCustom();
        } catch (IOException | RuntimeException | OutOfMemoryError e) {
            return false;
        } finally {
            if (decoded != null && !decoded.isRecycled()) decoded.recycle();
            if (oriented != null && !oriented.isRecycled()) oriented.recycle();
            if (square != null && !square.isRecycled()) square.recycle();
        }
    }

    /** Remove the custom copy and restore bundled Sparky. */
    public static void reset(Context c) {
        try {
            File f = file(c);
            if (f.exists()) f.delete();
            File temp = new File(c.getFilesDir(), TEMP_NAME);
            if (temp.exists()) temp.delete();
        } catch (RuntimeException ignored) {}
        new Prefs(c).setCustomAvatarChosen(false);
        invalidate();
    }

    private static int readOrientation(Context c, Uri uri) {
        try (InputStream in = c.getContentResolver().openInputStream(uri)) {
            if (in == null) return ExifInterface.ORIENTATION_NORMAL;
            ExifInterface exif = new ExifInterface(in);
            return exif.getAttributeInt(ExifInterface.TAG_ORIENTATION,
                    ExifInterface.ORIENTATION_NORMAL);
        } catch (IOException | RuntimeException e) {
            // PNGs/screenshots often have no EXIF; that is fine.
            return ExifInterface.ORIENTATION_NORMAL;
        }
    }

    private static Bitmap applyOrientation(Bitmap src, int orientation) {
        int degrees = Logic.avatarRotationDegrees(orientation);
        boolean mirrored = Logic.avatarMirrored(orientation);
        if (degrees == 0 && !mirrored) return src;
        Matrix matrix = new Matrix();
        if (degrees != 0) matrix.postRotate(degrees);
        if (mirrored) matrix.postScale(-1f, 1f);
        Bitmap out = Bitmap.createBitmap(
                src, 0, 0, src.getWidth(), src.getHeight(), matrix, true);
        return out == null ? src : out;
    }
}
