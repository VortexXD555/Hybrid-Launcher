package git.artdeell.mojo.utils;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import git.artdeell.mojo.Tools;

public final class SkinPreviewHelper {
    private SkinPreviewHelper() {}

    /**
     * Assembles a crisp square head preview (with hat overlay) from a Minecraft skin PNG.
     */
    public static Bitmap renderHead(Bitmap skin) {
        if (skin == null || skin.getWidth() < 64 || skin.getHeight() < 32) {
            return skin;
        }
        int scale = 8;
        Bitmap out = Bitmap.createBitmap(8 * scale, 8 * scale, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(out);
        Paint paint = new Paint();
        paint.setFilterBitmap(false);
        paint.setAntiAlias(false);

        // Head (8,8 -> 16,16)
        drawPart(canvas, skin, paint, 8, 8, 8, 8, 0, 0, scale);
        // Hat overlay (40,8 -> 48,16)
        drawPart(canvas, skin, paint, 40, 8, 8, 8, 0, 0, scale);
        return out;
    }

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

    /**
     * Assembles a crisp standing back-body character preview from a standard 64x64 or 64x32 Minecraft skin PNG.
     */
    public static Bitmap renderBackBody(Bitmap skin) {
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

        // Head back (24,8 -> 32,16)
        drawPart(canvas, skin, paint, 24, 8, 8, 8, 4, 0, scale);
        // Hat back overlay (56,8 -> 64,16)
        drawPart(canvas, skin, paint, 56, 8, 8, 8, 4, 0, scale);
        // Torso back (32,20 -> 40,32)
        drawPart(canvas, skin, paint, 32, 20, 8, 12, 4, 8, scale);
        // Left arm back on viewer's left
        if (isModern) {
            drawPart(canvas, skin, paint, 44, 52, 4, 12, 0, 8, scale);
        } else {
            drawPart(canvas, skin, paint, 52, 20, 4, 12, 0, 8, scale);
        }
        // Right arm back on viewer's right (52,20 -> 56,32)
        drawPart(canvas, skin, paint, 52, 20, 4, 12, 12, 8, scale);
        // Left leg back on viewer's left
        if (isModern) {
            drawPart(canvas, skin, paint, 28, 52, 4, 12, 4, 20, scale);
        } else {
            drawPart(canvas, skin, paint, 12, 20, 4, 12, 4, 20, scale);
        }
        // Right leg back on viewer's right (12,20 -> 16,32)
        drawPart(canvas, skin, paint, 12, 20, 4, 12, 8, 20, scale);
        return out;
    }

    /**
     * Detects the slim (Alex) arm model from a 64x64 skin file. Slim arm templates are
     * 3 wide instead of 4, so the last columns of the classic arm template area are
     * unused (transparent) in slim skins.
     */
    public static boolean isSlimSkin(Bitmap skin) {
        if (skin == null || skin.getWidth() < 64 || skin.getHeight() < 64) return false;
        try {
            int s = Math.max(1, skin.getWidth() / 64);
            int transparent = 0, total = 0;
            // Right arm area (40,16): classic back face uses columns 52..55, slim ends at 53.
            for (int x : new int[]{54, 55}) {
                for (int y = 21; y < 32; y++) {
                    total++;
                    if ((skin.getPixel(x * s, y * s) >>> 24) < 128) transparent++;
                }
            }
            // Left arm area (32,48): classic back face uses columns 44..47, slim ends at 45.
            for (int x : new int[]{46, 47}) {
                for (int y = 53; y < 64; y++) {
                    total++;
                    if ((skin.getPixel(x * s, y * s) >>> 24) < 128) transparent++;
                }
            }
            return total > 0 && transparent * 2 >= total;
        } catch (Throwable e) {
            return false;
        }
    }

    private static void drawPart(Canvas canvas, Bitmap skin, Paint paint,
                                 int srcX, int srcY, int w, int h,
                                 int dstX, int dstY, int scale) {
        Rect src = new Rect(srcX, srcY, srcX + w, srcY + h);
        Rect dst = new Rect(dstX * scale, dstY * scale, (dstX + w) * scale, (dstY + h) * scale);
        canvas.drawBitmap(skin, src, dst, paint);
    }
    /**
     * Deletes the launcher-generated skin pack (resourcepacks/HybridSkin.zip) and its
     * options.txt entry, if present. Skins are no longer applied through a generated
     * resource pack (see CustomSkinLoaderInstaller / LocalSkinServer), so this only
     * cleans up after the old approach. Only the exact "HybridSkin.zip" file this
     * launcher used to generate is removed; user-created packs are never touched.
     */
    public static void removeSkinResourcePack(File gameDir) {
        if (gameDir == null) return;
        File zip = new File(new File(gameDir, "resourcepacks"), "HybridSkin.zip");
        if (zip.exists()) {
            //noinspection ResultOfMethodCallIgnored
            zip.delete();
        }
        removeGeneratedPackFromOptions(gameDir);
    }

    private static void removeGeneratedPackFromOptions(File gameDir) {
        if (gameDir == null) return;
        File options = new File(gameDir, "options.txt");
        if (!options.exists()) return;
        try {
            List<String> lines = new ArrayList<>();
            try (BufferedReader reader = new BufferedReader(new InputStreamReader(new FileInputStream(options), StandardCharsets.UTF_8))) {
                String line;
                while ((line = reader.readLine()) != null) {
                    lines.add(line);
                }
            }
            boolean changed = false;
            for (int i = 0; i < lines.size(); i++) {
                String line = lines.get(i);
                if (line.startsWith("resourcePacks:")) {
                    String value = line.substring("resourcePacks:".length());
                    String updated = disableSkinPackIn(value);
                    if (!updated.equals(value)) {
                        lines.set(i, "resourcePacks:" + updated);
                        changed = true;
                    }
                }
            }
            if (!changed) return;
            StringBuilder sb = new StringBuilder();
            for (String l : lines) {
                sb.append(l).append('\n');
            }
            try (FileOutputStream fos = new FileOutputStream(options)) {
                fos.write(sb.toString().getBytes(StandardCharsets.UTF_8));
            }
        } catch (IOException ignored) {
        }
    }

    private static String disableSkinPackIn(String value) {
        String v = value;
        v = v.replace(",\"file/HybridSkin.zip\"", "");
        v = v.replace("\"file/HybridSkin.zip\",", "");
        v = v.replace("\"file/HybridSkin.zip\"", "");
        v = v.replace(",file/HybridSkin.zip", "");
        v = v.replace("file/HybridSkin.zip,", "");
        v = v.replace("file/HybridSkin.zip", "");
        return v;
    }
}
