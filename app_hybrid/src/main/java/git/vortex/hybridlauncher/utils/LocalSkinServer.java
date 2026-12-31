package git.vortex.hybridlauncher.utils;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.util.Base64;
import android.util.Log;

import java.io.BufferedReader;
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
import java.security.PrivateKey;
import java.security.Signature;

import git.vortex.hybridlauncher.Logger;
import git.vortex.hybridlauncher.Tools;

public final class LocalSkinServer {
    private static LocalSkinServer sInstance;
    private ServerSocket mServerSocket;
    private int mPort;
    private String mUsername = "Player";
    private String mUuid = "00000000000000000000000000000000";
    // Modern Minecraft (authlib 7.x) ignores textures whose signature it cannot verify,
    // so the profile is signed with this key and the public key is advertised in the metadata.
    private static KeyPair sSigningKeys;

    private LocalSkinServer() {}

    public static synchronized String startIfSkinPresent(String username, String profileId) {
        File skinFile = new File(Tools.DIR_GAME_HOME, "skins/custom_skin.png");
        if (!skinFile.exists()) return null;
        if (sInstance == null) {
            sInstance = new LocalSkinServer();
        }
        sInstance.mUsername = username != null ? username : "Player";
        sInstance.mUuid = profileId != null ? profileId.replace("-", "") : "00000000000000000000000000000000";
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

    private static synchronized KeyPair signingKeys() {
        if (sSigningKeys == null) {
            try {
                KeyPairGenerator gen = KeyPairGenerator.getInstance("RSA");
                gen.initialize(2048);
                sSigningKeys = gen.generateKeyPair();
            } catch (Exception e) {
                Log.w("HybridSkinServer", "Could not create signing key", e);
            }
        }
        return sSigningKeys;
    }

    /** PEM public key for the metadata "signaturePublickey" field, JSON-escaped. */
    private static String publicKeyPem() {
        KeyPair keys = signingKeys();
        if (keys == null) return null;
        String b64 = Base64.encodeToString(keys.getPublic().getEncoded(), Base64.NO_WRAP);
        StringBuilder pem = new StringBuilder("-----BEGIN PUBLIC KEY-----\\n");
        for (int i = 0; i < b64.length(); i += 64) {
            pem.append(b64, i, Math.min(b64.length(), i + 64)).append("\\n");
        }
        pem.append("-----END PUBLIC KEY-----\\n");
        return pem.toString();
    }

    /** Base64 SHA1withRSA signature of the textures payload, or null if signing is unavailable. */
    private static String signPayload(String base64Payload) {
        KeyPair keys = signingKeys();
        if (keys == null) return null;
        try {
            PrivateKey priv = keys.getPrivate();
            Signature sig = Signature.getInstance("SHA1withRSA");
            sig.initSign(priv);
            sig.update(base64Payload.getBytes(StandardCharsets.UTF_8));
            return Base64.encodeToString(sig.sign(), Base64.NO_WRAP);
        } catch (Exception e) {
            Log.w("HybridSkinServer", "Could not sign textures", e);
            return null;
        }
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
            } else if (path.contains("/sessionserver/session/minecraft/profile/")) {
                sendProfileJson(out, headOnly);
            } else {
                String pem = publicKeyPem();
                String keyField = pem != null ? ",\"signaturePublickey\":\"" + pem + "\"" : "";
                String meta = "{\"meta\":{\"serverName\":\"HybridLauncher\"},\"skinDomains\":[\"127.0.0.1\",\"localhost\"]" + keyField + "}";
                sendResponse(out, "200 OK", "application/json", meta.getBytes(StandardCharsets.UTF_8), headOnly, true);
            }
        } catch (IOException e) {
            Log.w("HybridSkinServer", "Client handler failed", e);
        }
    }

    private String baseUrl() {
        return "http://127.0.0.1:" + mPort;
    }

    private void sendProfileJson(OutputStream out, boolean headOnly) throws IOException {
        File skinFile = new File(Tools.DIR_GAME_HOME, "skins/custom_skin.png");
        File capeFile = new File(Tools.DIR_GAME_HOME, "skins/custom_cape.png");
        long skinVersion = skinFile.exists() ? skinFile.lastModified() : System.currentTimeMillis();
        long capeVersion = capeFile.exists() ? capeFile.lastModified() : System.currentTimeMillis();
        boolean slim = isSlimSkin(skinFile);
        StringBuilder textures = new StringBuilder();
        textures.append("{\"timestamp\":").append(System.currentTimeMillis())
                .append(",\"profileId\":\"").append(mUuid)
                .append("\",\"profileName\":\"").append(mUsername)
                .append("\",\"textures\":{\"SKIN\":{\"url\":\"").append(baseUrl()).append("/textures/skin.png?v=").append(skinVersion).append("\"");
        if (slim) {
            textures.append(",\"model\":\"slim\"");
        }
        textures.append("}");
        if (capeFile.exists()) {
            textures.append(",\"CAPE\":{\"url\":\"").append(baseUrl()).append("/textures/cape.png?v=").append(capeVersion).append("\"}");
        }
        textures.append("}}");
        String base64 = Base64.encodeToString(textures.toString().getBytes(StandardCharsets.UTF_8), Base64.NO_WRAP);
        String signature = signPayload(base64);
        String sigField = signature != null ? ",\"signature\":\"" + signature + "\"" : "";
        String profile = "{\"id\":\"" + mUuid + "\",\"name\":\"" + mUsername + "\",\"properties\":[{\"name\":\"textures\",\"value\":\"" + base64 + "\"" + sigField + "}]}";
        try { Logger.appendToLog("HybridSkinServer: profile served user=" + mUsername + " slim=" + slim + " signed=" + (signature != null)); } catch (Throwable ignored) {}
        sendResponse(out, "200 OK", "application/json", profile.getBytes(StandardCharsets.UTF_8), headOnly, false);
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
        byte[] data = new byte[(int) file.length()];
        try (FileInputStream fis = new FileInputStream(file)) {
            int offset = 0;
            while (offset < data.length) {
                int r = fis.read(data, offset, data.length - offset);
                if (r < 0) break;
                offset += r;
            }
        }
        Log.i("HybridSkinServer", "Serving " + file.getName() + " (" + data.length + " bytes)");
        sendResponse(out, "200 OK", contentType, data, headOnly, false);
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
