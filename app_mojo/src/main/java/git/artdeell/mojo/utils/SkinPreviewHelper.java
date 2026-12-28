package git.artdeell.mojo.utils;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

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

    private static void drawPart(Canvas canvas, Bitmap skin, Paint paint,
                                 int srcX, int srcY, int w, int h,
                                 int dstX, int dstY, int scale) {
        Rect src = new Rect(srcX, srcY, srcX + w, srcY + h);
        Rect dst = new Rect(dstX * scale, dstY * scale, (dstX + w) * scale, (dstY + h) * scale);
        canvas.drawBitmap(skin, src, dst, paint);
    }

    /**
     * Generates resourcepacks/HybridSkin.zip in the given game directory so the local skin
     * replaces Steve/Alex textures across Minecraft versions.
     */
    public static void generateSkinResourcePack(File skinFile, File gameDir) {
        if (skinFile == null || !skinFile.exists() || gameDir == null) return;
        File packsDir = new File(gameDir, "resourcepacks");
        if (!packsDir.exists()) {
            //noinspection ResultOfMethodCallIgnored
            packsDir.mkdirs();
        }
        File outZip = new File(packsDir, "HybridSkin.zip");
        byte[] skinBytes = readAllBytes(skinFile);
        if (skinBytes == null) return;
        String meta = "{\"pack\":{\"pack_format\":3,\"description\":\"Hybrid Launcher Custom Skin\"}}";
        String[] paths = {
                "assets/minecraft/textures/entity/steve.png",
                "assets/minecraft/textures/entity/alex.png",
                "assets/minecraft/textures/entity/player/wide/steve.png",
                "assets/minecraft/textures/entity/player/slim/alex.png"
        };
        try (ZipOutputStream zos = new ZipOutputStream(new FileOutputStream(outZip))) {
            zos.putNextEntry(new ZipEntry("pack.mcmeta"));
            zos.write(meta.getBytes(StandardCharsets.UTF_8));
            zos.closeEntry();
            for (String path : paths) {
                zos.putNextEntry(new ZipEntry(path));
                zos.write(skinBytes);
                zos.closeEntry();
            }
        } catch (IOException ignored) {
        }
    }

    private static byte[] readAllBytes(File file) {
        byte[] buf = new byte[(int) file.length()];
        try (FileInputStream fis = new FileInputStream(file)) {
            int offset = 0;
            while (offset < buf.length) {
                int read = fis.read(buf, offset, buf.length - offset);
                if (read < 0) break;
                offset += read;
            }
            return buf;
        } catch (IOException e) {
            return null;
        }
    }
}
