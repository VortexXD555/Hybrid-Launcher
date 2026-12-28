package git.artdeell.mojo.utils;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;

public final class SkinPreviewHelper {
    private SkinPreviewHelper() {}

    /**
     * Assembles a crisp standing front-body character preview from a standard 64x64 or 64x32 Minecraft skin PNG.
     */
    public static Bitmap renderFrontBody(Bitmap skin) {
        if (skin == null || skin.getWidth() < 64 || skin.getHeight() < 32) {
            return skin;
        }
        boolean isModern = skin.getHeight() >= 64;
        int scale = 8;
        Bitmap out = Bitmap.createBitmap(16 * scale, 32 * scale, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(out);
        Paint paint = new Paint();
        paint.setFilterBitmap(false);
        paint.setAntiAlias(false);

        // Head (8,8 -> 16,16)
        drawPart(canvas, skin, paint, 8, 8, 8, 8, 4, 0, scale);
        // Hat overlay (40,8 -> 48,16)
        drawPart(canvas, skin, paint, 40, 8, 8, 8, 4, 0, scale);
        // Torso (20,20 -> 28,32)
        drawPart(canvas, skin, paint, 20, 20, 8, 12, 4, 8, scale);
        // Right arm (44,20 -> 48,32)
        drawPart(canvas, skin, paint, 44, 20, 4, 12, 0, 8, scale);
        // Left arm
        if (isModern) {
            drawPart(canvas, skin, paint, 36, 52, 4, 12, 12, 8, scale);
        } else {
            drawPart(canvas, skin, paint, 44, 20, 4, 12, 12, 8, scale);
        }
        // Right leg (4,20 -> 8,32)
        drawPart(canvas, skin, paint, 4, 20, 4, 12, 4, 20, scale);
        // Left leg
        if (isModern) {
            drawPart(canvas, skin, paint, 20, 52, 4, 12, 8, 20, scale);
        } else {
            drawPart(canvas, skin, paint, 4, 20, 4, 12, 8, 20, scale);
        }
        return out;
    }

    private static void drawPart(Canvas canvas, Bitmap skin, Paint paint,
                                 int srcX, int srcY, int w, int h,
                                 int dstX, int dstY, int scale) {
        Rect src = new Rect(srcX, srcY, srcX + w, srcY + h);
        Rect dst = new Rect(dstX * scale, dstY * scale, (dstX + w) * scale, (dstY + h) * scale);
        canvas.drawBitmap(skin, src, dst, paint);
    }
}
