package git.vortex.hybridlauncher.utils;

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
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import git.vortex.hybridlauncher.Tools;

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
     * Generates resourcepacks/HybridSkin.zip in the given game directory so the local skin
     * replaces Steve/Alex textures across Minecraft versions.
     */
    public static void generateSkinResourcePack(File skinFile, File gameDir) {
        generateSkinResourcePack(skinFile, gameDir, null);
    }

    public static void generateSkinResourcePack(File skinFile, File gameDir, String versionId) {
        if (skinFile == null || !skinFile.exists() || gameDir == null) return;
        File packsDir = new File(gameDir, "resourcepacks");
        if (!packsDir.exists()) {
            //noinspection ResultOfMethodCallIgnored
            packsDir.mkdirs();
        }
        File outZip = new File(packsDir, "HybridSkin.zip");
        byte[] skinBytes = readAllBytes(skinFile);
        if (skinBytes == null) return;
        String meta = packMetaForVersion(versionId);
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

    private static String packMetaForVersion(String versionId) {
        int format = packFormatForVersion(versionId);
        // min/max range keeps the pack loadable on 1.21.4+; older versions ignore it and use pack_format.
        // supported_formats (1.20.2+) and min/max_format (1.21.9+) accept any version, so the pack
        // is never marked incompatible even where the exact pack_format table above is off.
        return "{\"pack\":{\"pack_format\":" + format
                + ",\"supported_formats\":{\"min_inclusive\":0,\"max_inclusive\":9999}"
                + ",\"min_format\":0,\"max_format\":9999"
                + ",\"description\":\"Hybrid Launcher Custom Skin\"}}";
    }

    private static int packFormatForVersion(String versionId) {
        if (versionId == null) return 34;
        String v = versionId.trim();
        String candidate = v;
        if (!v.matches("\\d+\\.\\d+(\\.\\d+)?.*")) {
            int idx = v.lastIndexOf('-');
            if (idx >= 0) candidate = v.substring(idx + 1);
            else return 34;
        }
        try {
            String numeric = candidate.split("[^0-9.]")[0];
            String[] parts = numeric.split("\\.");
            int minor = parts.length > 1 ? Integer.parseInt(parts[1]) : 0;
            int patch = parts.length > 2 ? Integer.parseInt(parts[2]) : 0;
            if (minor == 21) {
                if (patch >= 5) return 55;
                if (patch >= 4) return 46;
                if (patch >= 2) return 42;
                return 34;
            }
            if (minor == 20) {
                if (patch >= 5) return 32;
                if (patch >= 3) return 22;
                if (patch == 2) return 18;
                return 15;
            }
            if (minor == 19) {
                if (patch >= 4) return 13;
                if (patch == 3) return 12;
                return 9;
            }
            if (minor == 18) return 8;
            if (minor == 17) return 7;
            if (minor == 16) return patch >= 2 ? 6 : 5;
            if (minor >= 13) return 3;
            return 3;
        } catch (Exception e) {
            return 34;
        }
    }

    /** Generate HybridSkin.zip into gameDir and mark it enabled in options.txt (no manual enabling needed). */
    public static void installSkinResourcePack(File skinFile, File gameDir, String versionId) {
        generateSkinResourcePack(skinFile, gameDir, versionId);
        setSkinPackEnabled(gameDir, true);
    }

    /** Delete HybridSkin.zip from gameDir and remove it from options.txt. */
    public static void removeSkinResourcePack(File gameDir) {
        if (gameDir == null) return;
        File zip = new File(new File(gameDir, "resourcepacks"), "HybridSkin.zip");
        if (zip.exists()) {
            //noinspection ResultOfMethodCallIgnored
            zip.delete();
        }
        setSkinPackEnabled(gameDir, false);
    }

    /**
     * Called on every game launch: if a custom skin is set, (re)installs the auto-enabled
     * skin resource pack into the launching instance; otherwise cleans it up. This makes the
     * custom skin appear in-game even when the authlib-injector profile path is unavailable
     * (e.g. very new Minecraft versions), with no manual resource-pack enabling.
     */
    public static void syncSkinForLaunch(File gameDir, String versionId) {
        if (gameDir == null) return;
        try {
            File skin = new File(Tools.DIR_GAME_HOME, "skins/custom_skin.png");
            if (skin.exists()) {
                installSkinResourcePack(skin, gameDir, versionId);
            } else {
                removeSkinResourcePack(gameDir);
            }
        } catch (Throwable ignored) {
        }
    }

    private static void setSkinPackEnabled(File gameDir, boolean enabled) {
        if (gameDir == null) return;
        File options = new File(gameDir, "options.txt");
        try {
            List<String> lines = new ArrayList<>();
            if (options.exists()) {
                try (BufferedReader reader = new BufferedReader(new InputStreamReader(new FileInputStream(options), StandardCharsets.UTF_8))) {
                    String line;
                    while ((line = reader.readLine()) != null) {
                        lines.add(line);
                    }
                }
            }
            boolean found = false;
            for (int i = 0; i < lines.size(); i++) {
                String line = lines.get(i);
                if (line.startsWith("resourcePacks:")) {
                    found = true;
                    String value = line.substring("resourcePacks:".length());
                    String updated = enabled ? enableSkinPackIn(value) : disableSkinPackIn(value);
                    lines.set(i, "resourcePacks:" + updated);
                }
            }
            if (!found) {
                if (!enabled) return;
                lines.add("resourcePacks:[\"vanilla\",\"file/HybridSkin.zip\"]");
            }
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

    private static String enableSkinPackIn(String value) {
        if (value.contains("file/HybridSkin.zip")) return value;
        String t = value.trim();
        if (t.startsWith("[")) {
            int close = t.lastIndexOf(']');
            if (close < 0) return value;
            String before = t.substring(0, close).trim();
            String insert = before.equals("[") ? "\"file/HybridSkin.zip\"" : ",\"file/HybridSkin.zip\"";
            return t.substring(0, close) + insert + t.substring(close);
        }
        if (t.isEmpty()) return "file/HybridSkin.zip";
        return t + ",file/HybridSkin.zip";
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
