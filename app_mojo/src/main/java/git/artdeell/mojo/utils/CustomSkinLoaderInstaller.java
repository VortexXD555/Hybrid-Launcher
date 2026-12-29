package git.artdeell.mojo.utils;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import git.artdeell.mojo.Logger;
import git.artdeell.mojo.MojoApplication;
import git.artdeell.mojo.Tools;
import git.artdeell.mojo.authenticator.AuthType;
import git.artdeell.mojo.authenticator.accounts.Account;
import git.artdeell.mojo.utils.FileUtils;

/**
 * Applies the launcher-selected custom skin for offline (local) accounts on modded
 * instances by auto-installing the CustomSkinLoader mod (matching the instance's
 * Minecraft version + loader, fetched from Modrinth) and copying the skin PNG to
 * {@code <gameDir>/CustomSkinLoader/LocalSkin/skins/<username>.png}, the location
 * CustomSkinLoader's LocalSkin feature reads (see the mod's wiki "How to Use").
 *
 * Classic and slim skins both work: CustomSkinLoader loads the raw texture file and
 * the game itself derives the model from the texture, so no conversion is needed.
 *
 * Premium (Microsoft / ElyBy) accounts are never touched. Vanilla or unsupported
 * instances return false so the caller can fall back to the local skin server
 * (authlib-injector) path instead.
 */
public final class CustomSkinLoaderInstaller {
    private CustomSkinLoaderInstaller() {}

    /** True only for offline (local) accounts -- the local skin server path. */
    public static boolean isLocalAccount(Account account) {
        return account != null && !account.isMicrosoft
                && (account.authType == null || account.authType == AuthType.LOCAL);
    }

    /**
     * True when the CustomSkinLoader (mod + LocalSkin copy) path may be used:
     * offline/local accounts and Microsoft accounts. For Microsoft accounts this
     * only overrides the texture client-side; the login/auth/profile flow is
     * never touched and no authlib-injector is injected. ElyBy keeps its own
     * skin system and is left alone.
     */
    public static boolean canApplyModSkin(Account account) {
        return account != null
                && (account.authType == null || account.authType == AuthType.LOCAL
                    || account.authType == AuthType.MICROSOFT);
    }

    private static final String MODRINTH_PROJECT = "customskinloader";
    private static final String USER_AGENT = "HybridLauncher (github.com/VortexXD555/Hybrid-Launcher)";

    /**
     * Prepares CustomSkinLoader + the local skin copy for this launch.
     *
     * @return true if the skin will be applied by the mod (caller should then skip
     *         the authlib-injector local skin server), false otherwise.
     */
    public static boolean syncForLaunch(Account account, File gameDir, String versionId) {
        try {
            if (account == null || gameDir == null) return false;
            if (!canApplyModSkin(account)) return false;

            File skin = new File(Tools.DIR_GAME_HOME, "skins/custom_skin.png");
            File localSkinDir = new File(gameDir, "CustomSkinLoader/LocalSkin/skins");
            File dest = new File(localSkinDir, account.username + ".png");

            if (!skin.exists()) {
                // No custom skin selected: remove the copy we previously placed here.
                if (dest.exists() && !dest.delete()) {
                    //noinspection ResultOfMethodCallIgnored
                }
                return false;
            }

            String loader = deriveLoader(versionId);
            String mcVersion = deriveMcVersion(versionId);
            log("account=" + account.username + " authType=" + account.authType
                    + " isMicrosoft=" + account.isMicrosoft + " versionId=" + versionId
                    + " loader=" + loader + " mc=" + mcVersion
                    + " gameDir=" + gameDir.getAbsolutePath());
            if (loader == null || mcVersion == null) {
                log("instance is not a supported modded profile (loader=" + loader
                        + ", mc=" + mcVersion + "), leaving skin to the fallback path");
                return false;
            }

            if (!ensureModPresent(gameDir, loader, mcVersion)) {
                log("CustomSkinLoader not available for " + loader + "/" + mcVersion
                        + ", leaving skin to the fallback path");
                return false;
            }

            if (!FileUtils.ensureDirectorySilently(localSkinDir)) return false;
            copyFile(skin, dest);
            if (!dest.exists() || dest.length() != skin.length()) {
                log("skin copy verification failed: " + dest.getAbsolutePath());
                return false;
            }
            log("skin copied to " + dest.getAbsolutePath() + " (" + dest.length() + " bytes)");
            return true;
        } catch (Throwable t) {
            log("sync failed: " + t);
            return false;
        }
    }

    private static boolean ensureModPresent(File gameDir, String loader, String mcVersion) {
        File modsDir = new File(gameDir, "mods");
        // Respect a CustomSkinLoader jar the user already has (or deliberately disabled
        // via the mod manager): never download a second copy over it.
        boolean disabledPresent = false;
        File[] files = modsDir.listFiles();
        if (files != null) {
            for (File f : files) {
                String name = f.getName().toLowerCase(Locale.ROOT);
                if (!name.contains("customskinloader")) continue;
                if (name.endsWith(".jar")) { log("CustomSkinLoader already present: " + f.getAbsolutePath()); return true; }
                if (name.endsWith(".jar.disabled")) disabledPresent = true;
            }
        }
        if (disabledPresent) { log("CustomSkinLoader present but disabled, not reinstalling"); return false; }
        if (!FileUtils.ensureDirectorySilently(modsDir)) return false;

        // Network work runs on the shared executor so it is safe no matter which
        // thread launchGame() was called from; wait (bounded) for the result.
        try {
            Future<Boolean> future = MojoApplication.sExecutorService.submit(
                    () -> downloadModFromModrinth(modsDir, loader, mcVersion));
            Boolean ok = future.get(180, TimeUnit.SECONDS);
            return ok != null && ok;
        } catch (Exception e) {
            log("CustomSkinLoader download failed: " + e);
            return false;
        }
    }

    private static boolean downloadModFromModrinth(File modsDir, String loader, String mcVersion) {
        String[] loadersToTry = "quilt".equals(loader)
                ? new String[]{"quilt", "fabric"}
                : new String[]{loader};
        for (String l : loadersToTry) {
            try {
                JsonObject version = fetchVersionJson(l, mcVersion);
                if (version != null && downloadVersionFile(version, modsDir)) return true;
            } catch (Exception e) {
                log("Modrinth lookup failed for loader " + l + ": " + e);
            }
        }
        // Fallback: same Minecraft version without a loader facet. Only accept a
        // version that explicitly lists our loader, or a Universal jar (works on
        // every loader) -- never an edition-specific jar for the wrong loader.
        try {
            JsonObject version = fetchVersionJson(null, mcVersion);
            if (version != null && versionMatchesLoader(version, loader)
                    && downloadVersionFile(version, modsDir)) return true;
        } catch (Exception e) {
            log("Modrinth fallback lookup failed: " + e);
        }
        return false;
    }

    private static boolean versionMatchesLoader(JsonObject version, String loader) {
        try {
            if (version.has("loaders")) {
                for (JsonElement e : version.getAsJsonArray("loaders")) {
                    if (loader.equals(e.getAsString())) return true;
                }
            }
        } catch (Exception ignored) {
        }
        JsonArray files = version.getAsJsonArray("files");
        JsonObject file = files != null ? pickJarFile(files) : null;
        return file != null && file.get("filename").getAsString()
                .toLowerCase(Locale.ROOT).contains("universal");
    }

    private static boolean downloadVersionFile(JsonObject version, File modsDir) throws IOException {
        JsonArray files = version.getAsJsonArray("files");
        if (files == null || files.size() == 0) return false;
        JsonObject file = pickJarFile(files);
        if (file == null) return false;
        String fileUrl = file.get("url").getAsString();
        String filename = file.get("filename").getAsString();
        File out = new File(modsDir, filename);
        log("downloading CustomSkinLoader from Modrinth: " + filename + " <- " + fileUrl);
        DownloadUtils.downloadFile(fileUrl, out);
        if (out.exists() && out.length() > 0) {
            log("CustomSkinLoader installed: " + out.getAbsolutePath() + " (" + out.length() + " bytes)");
            return true;
        }
        //noinspection ResultOfMethodCallIgnored
        out.delete();
        log("CustomSkinLoader download produced no file: " + filename);
        return false;
    }

    private static JsonObject fetchVersionJson(String loader, String mcVersion) throws IOException {
        StringBuilder url = new StringBuilder("https://api.modrinth.com/v2/project/")
                .append(MODRINTH_PROJECT).append("/version?game_versions=")
                .append(URLEncoder.encode("[\"" + mcVersion + "\"]", "UTF-8"));
        if (loader != null) {
            url.append("&loaders=").append(URLEncoder.encode("[\"" + loader + "\"]", "UTF-8"));
        }
        HttpURLConnection conn = (HttpURLConnection) new URL(url.toString()).openConnection();
        conn.setRequestMethod("GET");
        conn.setRequestProperty("User-Agent", USER_AGENT);
        conn.setRequestProperty("Accept", "application/json");
        conn.setConnectTimeout(20000);
        conn.setReadTimeout(30000);
        int code = conn.getResponseCode();
        if (code != 200) throw new IOException("Modrinth API HTTP " + code + " for " + url);
        String body;
        try (InputStream in = conn.getInputStream()) {
            body = new String(readAll(in), StandardCharsets.UTF_8);
        } finally {
            conn.disconnect();
        }
        JsonArray arr = JsonParser.parseString(body).getAsJsonArray();
        if (arr == null || arr.size() == 0) return null;
        // API returns versions newest-first; take the first with a usable jar file.
        for (int i = 0; i < arr.size(); i++) {
            JsonObject v = arr.get(i).getAsJsonObject();
            JsonArray files = v.getAsJsonArray("files");
            if (files != null && pickJarFile(files) != null) return v;
        }
        return null;
    }

    private static JsonObject pickJarFile(JsonArray files) {
        JsonObject fallback = null;
        for (int i = 0; i < files.size(); i++) {
            JsonObject f = files.get(i).getAsJsonObject();
            if (!f.has("filename") || !f.has("url")) continue;
            if (!f.get("filename").getAsString().toLowerCase(Locale.ROOT).endsWith(".jar")) continue;
            if (f.has("primary") && f.get("primary").getAsBoolean()) return f;
            if (fallback == null) fallback = f;
        }
        return fallback;
    }

    private static String deriveLoader(String versionId) {
        if (versionId == null) return null;
        String v = versionId.toLowerCase(Locale.ROOT);
        if (v.contains("neoforge")) return "neoforge";
        if (v.contains("fabric")) return "fabric";
        if (v.contains("quilt")) return "quilt";
        if (v.contains("forge")) return "forge";
        return null;
    }

    private static String deriveMcVersion(String versionId) {
        if (versionId == null) return null;
        String v = versionId.trim();
        if (v.equals("latest_release") || v.equals("latest_snapshot")) return null;
        if (v.matches("\\d+\\.\\d+(\\.\\d+)?.*")) {
            return v.split("[^0-9.]")[0];
        }
        int idx = v.lastIndexOf('-');
        if (idx >= 0) {
            String tail = v.substring(idx + 1);
            if (tail.matches("\\d+\\.\\d+(\\.\\d+)?")) return tail;
        }
        return null;
    }

    private static void copyFile(File src, File dst) throws IOException {
        try (InputStream in = new FileInputStream(src);
             OutputStream out = new FileOutputStream(dst)) {
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) {
                out.write(buf, 0, n);
            }
            out.flush();
        }
    }

    private static byte[] readAll(InputStream in) throws IOException {
        java.io.ByteArrayOutputStream baos = new java.io.ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = in.read(buf)) > 0) {
            baos.write(buf, 0, n);
        }
        return baos.toByteArray();
    }

    private static void log(String msg) {
        try {
            Logger.appendToLog("HybridSkinMod: " + msg);
        } catch (Throwable ignored) {
        }
    }
}
