package git.artdeell.mojo.utils;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.widget.ImageView;

import java.io.File;

import git.artdeell.mojo.R;
import git.artdeell.mojo.Tools;

/**
 * Frosted-glass wallpaper support.
 *
 * Loads the user's wallpaper (Tools.DIR_GAME_HOME/wallpaper.png|jpg, if present)
 * or the bundled default, downscales it and applies a cheap multi-pass box blur.
 * The diluted copy is cached and shared by callers; every API level gets the
 * frosted look (no RenderEffect dependency). The result is meant to sit behind
 * a dark scrim and translucent glass panels.
 */
public class WallpaperHelper {

    private static Bitmap cachedBlurred;

    private WallpaperHelper() {
    }

    /** Drops the cached blurred bitmap so the next applyTo() reloads from disk. */
    public static void clearCache() {
        if (cachedBlurred != null) {
            cachedBlurred.recycle();
            cachedBlurred = null;
        }
    }

    /** Blurred wallpaper + dark scrim as a ready-to-use view background. */
    public static android.graphics.drawable.Drawable getFrostedBackground(Context context) {
        Bitmap blurred = getBlurredWallpaper(context);
        if (blurred == null) return null;
        android.graphics.drawable.BitmapDrawable bitmapDrawable =
                new android.graphics.drawable.BitmapDrawable(context.getResources(), blurred);
        android.graphics.drawable.ShapeDrawable scrim = new android.graphics.drawable.ShapeDrawable();
        scrim.getPaint().setColor(0xB30B0D14);
        return new android.graphics.drawable.LayerDrawable(
                new android.graphics.drawable.Drawable[]{bitmapDrawable, scrim});
    }

    public static void applyTo(ImageView imageView) {
        if (imageView == null) return;
        Bitmap blurred = getBlurredWallpaper(imageView.getContext());
        if (blurred != null) {
            imageView.setImageBitmap(blurred);
        }
    }

    private static Bitmap getBlurredWallpaper(Context context) {
        if (cachedBlurred != null) return cachedBlurred;
        Bitmap source = loadSource(context);
        if (source == null) return null;
        Bitmap small = scaleToWidth(source, 320);
        if (small != source) source.recycle();
        Bitmap blurred = boxBlur(small, 10, 3);
        if (blurred != small) small.recycle();
        cachedBlurred = blurred;
        return cachedBlurred;
    }

    private static Bitmap loadSource(Context context) {
        String[] names = {"wallpaper.png", "wallpaper.jpg", "wallpaper.jpeg"};
        for (String name : names) {
            File candidate = new File(Tools.DIR_GAME_HOME, name);
            if (candidate.exists()) {
                Bitmap decoded = decodeSampledFile(candidate.getAbsolutePath(), 1280);
                if (decoded != null) return decoded;
            }
        }
        try {
            return decodeSampledResource(context, R.drawable.wallpaper_default, 1280);
        } catch (Exception ignored) {
            return null;
        }
    }

    private static int computeSampleSize(int width, int height, int maxDim) {
        int sample = 1;
        int largest = Math.max(width, height);
        while (largest / (sample * 2) >= maxDim && sample < 64) {
            sample *= 2;
        }
        return sample;
    }

    private static Bitmap decodeSampledFile(String path, int maxDim) {
        BitmapFactory.Options bounds = new BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(path, bounds);
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null;
        BitmapFactory.Options opts = new BitmapFactory.Options();
        opts.inSampleSize = computeSampleSize(bounds.outWidth, bounds.outHeight, maxDim);
        try {
            return BitmapFactory.decodeFile(path, opts);
        } catch (Exception ignored) {
            return null;
        }
    }

    private static Bitmap decodeSampledResource(Context context, int resId, int maxDim) {
        BitmapFactory.Options bounds = new BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        BitmapFactory.decodeResource(context.getResources(), resId, bounds);
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null;
        BitmapFactory.Options opts = new BitmapFactory.Options();
        opts.inSampleSize = computeSampleSize(bounds.outWidth, bounds.outHeight, maxDim);
        return BitmapFactory.decodeResource(context.getResources(), resId, opts);
    }

    private static Bitmap scaleToWidth(Bitmap source, int targetWidth) {
        if (source.getWidth() <= targetWidth) return source;
        int targetHeight = Math.max(1, (int) (source.getHeight() * (targetWidth / (float) source.getWidth())));
        return Bitmap.createScaledBitmap(source, targetWidth, targetHeight, true);
    }

    private static Bitmap boxBlur(Bitmap source, int radius, int passes) {
        int w = source.getWidth();
        int h = source.getHeight();
        if (w <= 0 || h <= 0) return source;
        int[] pixels = new int[w * h];
        source.getPixels(pixels, 0, w, 0, 0, w, h);
        for (int p = 0; p < passes; p++) {
            pixels = blurPass(pixels, w, h, radius, true);
            pixels = blurPass(pixels, w, h, radius, false);
        }
        Bitmap out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        out.setPixels(pixels, 0, w, 0, 0, w, h);
        return out;
    }

    private static int[] blurPass(int[] src, int w, int h, int radius, boolean horizontal) {
        int[] dst = new int[src.length];
        int diameter = radius * 2 + 1;
        if (horizontal) {
            for (int y = 0; y < h; y++) {
                int rowOffset = y * w;
                long sumA = 0, sumR = 0, sumG = 0, sumB = 0;
                for (int i = -radius; i <= radius; i++) {
                    int x = clamp(i, 0, w - 1);
                    int px = src[rowOffset + x];
                    sumA += (px >>> 24) & 0xFF;
                    sumR += (px >>> 16) & 0xFF;
                    sumG += (px >>> 8) & 0xFF;
                    sumB += px & 0xFF;
                }
                for (int x = 0; x < w; x++) {
                    dst[rowOffset + x] = pack(sumA / diameter, sumR / diameter, sumG / diameter, sumB / diameter);
                    int outX = clamp(x - radius, 0, w - 1);
                    int inX = clamp(x + radius + 1, 0, w - 1);
                    int pxOut = src[rowOffset + outX];
                    int pxIn = src[rowOffset + inX];
                    sumA += ((pxIn >>> 24) & 0xFF) - ((pxOut >>> 24) & 0xFF);
                    sumR += ((pxIn >>> 16) & 0xFF) - ((pxOut >>> 16) & 0xFF);
                    sumG += ((pxIn >>> 8) & 0xFF) - ((pxOut >>> 8) & 0xFF);
                    sumB += (pxIn & 0xFF) - (pxOut & 0xFF);
                }
            }
        } else {
            for (int x = 0; x < w; x++) {
                long sumA = 0, sumR = 0, sumG = 0, sumB = 0;
                for (int i = -radius; i <= radius; i++) {
                    int y = clamp(i, 0, h - 1);
                    int px = src[y * w + x];
                    sumA += (px >>> 24) & 0xFF;
                    sumR += (px >>> 16) & 0xFF;
                    sumG += (px >>> 8) & 0xFF;
                    sumB += px & 0xFF;
                }
                for (int y = 0; y < h; y++) {
                    dst[y * w + x] = pack(sumA / diameter, sumR / diameter, sumG / diameter, sumB / diameter);
                    int outY = clamp(y - radius, 0, h - 1);
                    int inY = clamp(y + radius + 1, 0, h - 1);
                    int pxOut = src[outY * w + x];
                    int pxIn = src[inY * w + x];
                    sumA += ((pxIn >>> 24) & 0xFF) - ((pxOut >>> 24) & 0xFF);
                    sumR += ((pxIn >>> 16) & 0xFF) - ((pxOut >>> 16) & 0xFF);
                    sumG += ((pxIn >>> 8) & 0xFF) - ((pxOut >>> 8) & 0xFF);
                    sumB += (pxIn & 0xFF) - (pxOut & 0xFF);
                }
            }
        }
        return dst;
    }

    private static int pack(long a, long r, long g, long b) {
        return ((int) clampL(a) << 24) | ((int) clampL(r) << 16) | ((int) clampL(g) << 8) | (int) clampL(b);
    }

    private static int clamp(int value, int min, int max) {
        return value < min ? min : (value > max ? max : value);
    }

    private static long clampL(long value) {
        return value < 0 ? 0 : (value > 255 ? 255 : value);
    }
}
