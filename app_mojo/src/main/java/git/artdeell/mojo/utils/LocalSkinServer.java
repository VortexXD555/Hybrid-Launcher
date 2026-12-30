package git.artdeell.mojo.utils;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.util.Base64;
import android.util.Log;

import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.Signature;

import git.artdeell.mojo.Logger;
import git.artdeell.mojo.Tools;

public final class LocalSkinServer {
    private static LocalSkinServer sInstance;
    private ServerSocket mServerSocket;
    private int mPort;
    private String mUsername = "Player";
    private String mUuid = "00000000000000000000000000000000";
    private KeyPair mKeyPair;
    private String mPublicKeyPem;

    private LocalSkinServer() {}

    public static synchronized String startIfSkinPresent(String username, String profileId) {
        File skinFile = new File(Tools.DIR_GAME_HOME, "skins/custom_skin.png");
        if (!skinFile.exists()) return null;
        if (sInstance == null) {
            sInstance = new LocalSkinServer();
        }
        sInstance.mUsername = username != null ? username : "Player";
        String cleaned = profileId != null ? profileId.replace("-", "").trim() : "";
        if (cleaned.isEmpty() || cleaned.equalsIgnoreCase("00000000000000000000000000000000")) {
            // Local accounts store a zero UUID; Minecraft's offline profile uses
            // the name-based UUID of "OfflinePlayer:<name>". Serve that id so the
            // game matches the profile to the player it is rendering.
            cleaned = java.util.UUID.nameUUIDFromBytes(
                    ("OfflinePlayer:" + sInstance.mUsername).getBytes(StandardCharsets.UTF_8))
                    .toString().replace("-", "");
        }
        sInstance.mUuid = cleaned;
        if (sInstance.mServerSocket == null || sInstance.mServerSocket.isClosed()) {
            try {
                sInstance.mServerSocket = new ServerSocket(0, 16, InetAddress.getByName("127.0.0.1"));
                sInstance.mPort = sInstance.mServerSocket.getLocalPort();
                Thread t = new Thread(sInstance::acceptLoop, "HybridLocalSkinServer");
                t.setDaemon(true);
                t.start();
            } catch (IOException e) {
                Log.w("HybridSkinServer", "Failed to start local skin server", e);
                return null;
            }
        }
        String url = "http://127.0.0.1:" + sInstance.mPort;
        Log.i("HybridSkinServer", "Local skin server ready at " + url + " for " + sInstance.mUsername);
        try { Logger.appendToLog("HybridSkinServer: started at " + url + " user=" + sInstance.mUsername); } catch (Throwable ignored) {}
        return url;
    }

    private void acceptLoop() {
        while (mServerSocket != null && !mServerSocket.isClosed()) {
            try {
                Socket socket = mServerSocket.accept();
                Thread handler = new Thread(() -> handleClient(socket));
                handler.setDaemon(true);
                handler.start();
            } catch (IOException ignored) {
                break;
            }
        }
    }

    private void handleClient(Socket socket) {
        try (Socket s = socket;
             BufferedReader reader = new BufferedReader(new InputStreamReader(s.getInputStream(), StandardCharsets.UTF_8));
             OutputStream out = s.getOutputStream()) {
            String requestLine = reader.readLine();
            if (requestLine == null) return;
            // Read the rest of the headers before replying. Replying/closing with
            // unread request data in the socket buffer makes the OS send an RST
            // that can destroy our response (this broke authlib-injector fetches).
            String line;
            int headerCount = 0;
            while ((line = reader.readLine()) != null && !line.isEmpty() && headerCount++ < 100) {
                // discard header lines
            }
            String[] parts = requestLine.split(" ");
            String method = parts.length > 0 ? parts[0] : "GET";
            String path = parts.length > 1 ? parts[1] : "/";
            boolean headOnly = "HEAD".equalsIgnoreCase(method);
            Log.i("HybridSkinServer", method + " " + path);

            if (path.startsWith("/textures/skin.png")) {
                sendFile(out, new File(Tools.DIR_GAME_HOME, "skins/custom_skin.png"), "image/png", headOnly);
            } else if (path.startsWith("/textures/cape.png")) {
                sendFile(out, new File(Tools.DIR_GAME_HOME, "skins/custom_cape.png"), "image/png", headOnly);
            } else if (path.contains("/sessionserver/session/minecraft/profile/")
                    || path.contains("/session/minecraft/profile/")) {
                // authlib-injector asks for the profile using the UUID the game
                // has for the current session. For offline/local accounts that
                // UUID may differ from the one we passed on the command line, so
                // never 404 on an id mismatch: always return our signed skin
                // profile with the requested id.
                String requestedId = null;
                int idx = path.lastIndexOf('/');
                if (idx >= 0 && idx + 1 < path.length()) {
                    String tail = path.substring(idx + 1);
                    int q = tail.indexOf('?');
                    if (q >= 0) tail = tail.substring(0, q);
                    if (tail.matches("[0-9a-fA-F-]{32,36}")) requestedId = tail.replace("-", "");
                }
                sendProfileJson(out, headOnly, requestedId);
            } else {
                sendResponse(out, "200 OK", "application/json", metadataJson().getBytes(StandardCharsets.UTF_8), headOnly, true);
            }
        } catch (IOException e) {
            Log.w("HybridSkinServer", "Client handler failed", e);
        }
    }

    private String baseUrl() {
        return "http://127.0.0.1:" + mPort;
    }

    private void sendProfileJson(OutputStream out, boolean headOnly, String requestedId) throws IOException {
        File skinFile = new File(Tools.DIR_GAME_HOME, "skins/custom_skin.png");
        File capeFile = new File(Tools.DIR_GAME_HOME, "skins/custom_cape.png");
        String profileId = requestedId != null ? requestedId : mUuid;
        long skinVersion = skinFile.exists() ? skinFile.lastModified() : System.currentTimeMillis();
        long capeVersion = capeFile.exists() ? capeFile.lastModified() : System.currentTimeMillis();
        boolean slim = isSlimSkin(skinFile);
        StringBuilder textures = new StringBuilder();
        textures.append("{\"timestamp\":").append(System.currentTimeMillis())
                .append(",\"profileId\":\"").append(profileId)
                .append("\",\"profileName\":\"").append(jsonEscape(mUsername))
                .append("\",\"textures\":{\"SKIN\":{\"url\":\"").append(baseUrl()).append("/textures/skin.png?v=").append(skinVersion).append('"');
        if (slim) {
            textures.append(",\"metadata\":{\"model\":\"slim\"}");
        }
        textures.append('}');
        if (capeFile.exists()) {
            textures.append(",\"CAPE\":{\"url\":\"").append(baseUrl()).append("/textures/cape.png?v=").append(capeVersion).append("\"}");
        }
        textures.append("}}");
        String value = Base64.encodeToString(textures.toString().getBytes(StandardCharsets.UTF_8), Base64.NO_WRAP);
        // Yggdrasil requires a signed textures property: modern clients fetch
        // player textures with requireSecure=true and reject unsigned payloads
        // (InsecureTextureException), falling back to the default skin. Sign the
        // property value (SHA1withRSA over the Base64 value bytes, per the
        // authlib-injector server protocol) and publish the public key in the
        // server metadata so the injector can verify it. Same approach as HMCL.
        String signature = signValue(value);
        StringBuilder profile = new StringBuilder();
        profile.append("{\"id\":\"").append(profileId)
                .append("\",\"name\":\"").append(jsonEscape(mUsername))
                .append("\",\"properties\":[{\"name\":\"textures\",\"value\":\"").append(value).append('"');
        if (signature != null) {
            profile.append(",\"signature\":\"").append(signature).append('"');
        }
        profile.append("}]}");
        try { Logger.appendToLog("HybridSkinServer: profile served user=" + mUsername + " slim=" + slim + " signed=" + (signature != null)); } catch (Throwable ignored) {}
        sendResponse(out, "200 OK", "application/json", profile.toString().getBytes(StandardCharsets.UTF_8), headOnly, false);
    }

    private void ensureKeyPair() {
        if (mKeyPair != null) return;
        synchronized (this) {
            if (mKeyPair != null) return;
            try {
                KeyPairGenerator gen = KeyPairGenerator.getInstance("RSA");
                gen.initialize(2048);
                mKeyPair = gen.generateKeyPair();
            } catch (Exception e) {
                Log.w("HybridSkinServer", "Failed to generate signing key", e);
            }
        }
    }

    private String signValue(String value) {
        ensureKeyPair();
        if (mKeyPair == null) return null;
        try {
            Signature sig = Signature.getInstance("SHA1withRSA");
            sig.initSign(mKeyPair.getPrivate());
            sig.update(value.getBytes(StandardCharsets.UTF_8));
            return Base64.encodeToString(sig.sign(), Base64.NO_WRAP);
        } catch (Exception e) {
            Log.w("HybridSkinServer", "Failed to sign textures", e);
            return null;
        }
    }

    private String publicKeyPem() {
        ensureKeyPair();
        if (mKeyPair == null) return null;
        if (mPublicKeyPem == null) {
            String b64 = Base64.encodeToString(mKeyPair.getPublic().getEncoded(), Base64.NO_WRAP);
            StringBuilder sb = new StringBuilder("-----BEGIN PUBLIC KEY-----\n");
            for (int i = 0; i < b64.length(); i += 64) {
                sb.append(b64, i, Math.min(i + 64, b64.length())).append('\n');
            }
            sb.append("-----END PUBLIC KEY-----");
            mPublicKeyPem = sb.toString();
        }
        return mPublicKeyPem;
    }

    private String metadataJson() {
        StringBuilder sb = new StringBuilder();
        sb.append("{\"meta\":{\"serverName\":\"HybridLauncher\"},\"skinDomains\":[\"127.0.0.1\",\"localhost\",\"0.0.0.0\"]");
        String pem = publicKeyPem();
        if (pem != null) {
            sb.append(",\"signaturePublickey\":\"").append(jsonEscape(pem)).append('"');
        }
        sb.append('}');
        return sb.toString();
    }

    private static String jsonEscape(String s) {
        StringBuilder sb = new StringBuilder(s.length() + 16);
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '"': sb.append("\\\""); break;
                case '\\': sb.append("\\\\"); break;
                case '\n': sb.append("\\n"); break;
                case '\r': sb.append("\\r"); break;
                case '\t': sb.append("\\t"); break;
                default: sb.append(c);
            }
        }
        return sb.toString();
    }

    private static boolean isSlimSkin(File skinFile) {
        try {
            if (skinFile == null || !skinFile.exists()) return false;
            Bitmap bitmap = BitmapFactory.decodeFile(skinFile.getAbsolutePath());
            return bitmap != null && SkinPreviewHelper.isSlimSkin(bitmap);
        } catch (Throwable ignored) {
            return false;
        }
    }

    private void sendFile(OutputStream out, File file, String contentType, boolean headOnly) throws IOException {
        if (!file.exists()) {
            sendResponse(out, "404 Not Found", "text/plain", new byte[0], headOnly, false);
            return;
        }
        byte[] data = readPngBytes(file);
        if (data == null) {
            sendResponse(out, "404 Not Found", "text/plain", new byte[0], headOnly, false);
            return;
        }
        Log.i("HybridSkinServer", "Serving " + file.getName() + " (" + data.length + " bytes)");
        sendResponse(out, "200 OK", contentType, data, headOnly, false);
    }

    /** Minecraft only accepts real PNG textures. If the user picked a JPEG/WebP
     *  (or a renamed copy), decode it and re-encode as PNG so the in-world skin
     *  is not silently rejected by the texture loader. */
    private static byte[] readPngBytes(File file) {
        if (file == null || !file.exists()) return null;
        try {
            byte[] raw = new byte[(int) file.length()];
            try (FileInputStream fis = new FileInputStream(file)) {
                int offset = 0;
                while (offset < raw.length) {
                    int r = fis.read(raw, offset, raw.length - offset);
                    if (r < 0) break;
                    offset += r;
                }
            }
            if (raw.length >= 8 && (raw[0] & 0xFF) == 0x89 && raw[1] == 'P'
                    && raw[2] == 'N' && raw[3] == 'G') {
                return raw;
            }
            Bitmap bitmap = BitmapFactory.decodeByteArray(raw, 0, raw.length);
            if (bitmap == null) return null;
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            boolean ok = bitmap.compress(Bitmap.CompressFormat.PNG, 100, bos);
            bitmap.recycle();
            return ok ? bos.toByteArray() : null;
        } catch (Throwable e) {
            Log.w("HybridSkinServer", "Failed to read skin texture " + file.getName(), e);
            return null;
        }
    }

    private void sendResponse(OutputStream out, String status, String contentType, byte[] body, boolean headOnly, boolean apiMetadata) throws IOException {
        StringBuilder header = new StringBuilder();
        header.append("HTTP/1.1 ").append(status).append("\r\n")
                .append("Content-Type: ").append(contentType).append("\r\n")
                .append("Cache-Control: no-store, no-cache, must-revalidate\r\n")
                .append("Pragma: no-cache\r\n")
                .append("Content-Length: ").append(body.length).append("\r\n");
        if (apiMetadata) {
            // authlib-injector reads its API root from this header.
            header.append("x-authlib-injector-api-location: ").append(baseUrl()).append("\r\n");
        }
        header.append("Connection: close\r\n\r\n");
        out.write(header.toString().getBytes(StandardCharsets.UTF_8));
        if (!headOnly) {
            out.write(body);
        }
        out.flush();
    }
}
