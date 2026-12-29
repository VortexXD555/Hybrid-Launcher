package git.artdeell.mojo.utils;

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

import git.artdeell.mojo.Logger;
import git.artdeell.mojo.Tools;

public final class LocalSkinServer {
    private static LocalSkinServer sInstance;
    private ServerSocket mServerSocket;
    private int mPort;
    private String mUsername = "Player";
    private String mUuid = "00000000000000000000000000000000";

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
                String meta = "{\"meta\":{\"serverName\":\"HybridLauncher\"},\"skinDomains\":[\"127.0.0.1\",\"localhost\"]}";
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
        String profile = "{\"id\":\"" + mUuid + "\",\"name\":\"" + mUsername + "\",\"properties\":[{\"name\":\"textures\",\"value\":\"" + base64 + "\"}]}";
        try { Logger.appendToLog("HybridSkinServer: profile served user=" + mUsername + " slim=" + slim); } catch (Throwable ignored) {}
        sendResponse(out, "200 OK", "application/json", profile.getBytes(StandardCharsets.UTF_8), headOnly, false);
    }

    /** Heuristic slim detection: the 4th column of both arm fronts is transparent on slim skins. */
    private static boolean isSlimSkin(File skinFile) {
        try {
            if (skinFile == null || !skinFile.exists()) return false;
            Bitmap bitmap = BitmapFactory.decodeFile(skinFile.getAbsolutePath());
            if (bitmap == null || bitmap.getHeight() < 64) return false;
            int s = Math.max(1, bitmap.getWidth() / 64);
            // Right arm front: x 44..48, y 20..32 -> rightmost column x=47
            // Left arm front (modern): x 36..40, y 52..64 -> rightmost column x=39
            int transparent = 0, total = 0;
            for (int y = 21; y < 32; y++) {
                total++;
                if ((bitmap.getPixel(47 * s, y * s) >>> 24) < 128) transparent++;
            }
            for (int y = 53; y < 64; y++) {
                total++;
                if ((bitmap.getPixel(39 * s, y * s) >>> 24) < 128) transparent++;
            }
            return total > 0 && transparent * 2 >= total;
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
