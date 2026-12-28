package git.artdeell.mojo.utils;

import android.util.Base64;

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
                return null;
            }
        }
        return "http://127.0.0.1:" + sInstance.mPort;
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
            String[] parts = requestLine.split(" ");
            String path = parts.length > 1 ? parts[1] : "/";

            if (path.startsWith("/textures/skin.png")) {
                sendFile(out, new File(Tools.DIR_GAME_HOME, "skins/custom_skin.png"), "image/png");
            } else if (path.startsWith("/textures/cape.png")) {
                sendFile(out, new File(Tools.DIR_GAME_HOME, "skins/custom_cape.png"), "image/png");
            } else if (path.contains("/sessionserver/session/minecraft/profile/")) {
                sendProfileJson(out);
            } else {
                String meta = "{\"meta\":{\"serverName\":\"HybridLauncher\"},\"skinDomains\":[\"127.0.0.1\",\"localhost\"]}";
                sendResponse(out, "200 OK", "application/json", meta.getBytes(StandardCharsets.UTF_8));
            }
        } catch (IOException ignored) {
        }
    }

    private void sendProfileJson(OutputStream out) throws IOException {
        File skinFile = new File(Tools.DIR_GAME_HOME, "skins/custom_skin.png");
        File capeFile = new File(Tools.DIR_GAME_HOME, "skins/custom_cape.png");
        long skinVersion = skinFile.exists() ? skinFile.lastModified() : System.currentTimeMillis();
        long capeVersion = capeFile.exists() ? capeFile.lastModified() : System.currentTimeMillis();
        StringBuilder textures = new StringBuilder();
        textures.append("{\"timestamp\":").append(System.currentTimeMillis())
                .append(",\"profileId\":\"").append(mUuid)
                .append("\",\"profileName\":\"").append(mUsername)
                .append("\",\"textures\":{\"SKIN\":{\"url\":\"http://127.0.0.1:").append(mPort).append("/textures/skin.png?v=").append(skinVersion).append("\"}");
        if (capeFile.exists()) {
            textures.append(",\"CAPE\":{\"url\":\"http://127.0.0.1:").append(mPort).append("/textures/cape.png?v=").append(capeVersion).append("\"}");
        }
        textures.append("}}");
        String base64 = Base64.encodeToString(textures.toString().getBytes(StandardCharsets.UTF_8), Base64.NO_WRAP);
        String profile = "{\"id\":\"" + mUuid + "\",\"name\":\"" + mUsername + "\",\"properties\":[{\"name\":\"textures\",\"value\":\"" + base64 + "\"}]}";
        sendResponse(out, "200 OK", "application/json", profile.getBytes(StandardCharsets.UTF_8));
    }

    private void sendFile(OutputStream out, File file, String contentType) throws IOException {
        if (!file.exists()) {
            sendResponse(out, "404 Not Found", "text/plain", new byte[0]);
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
        sendResponse(out, "200 OK", contentType, data);
    }

    private void sendResponse(OutputStream out, String status, String contentType, byte[] body) throws IOException {
        String header = "HTTP/1.1 " + status + "\r\n"
                + "Content-Type: " + contentType + "\r\n"
                + "Cache-Control: no-store, no-cache, must-revalidate\r\n"
                + "Pragma: no-cache\r\n"
                + "Content-Length: " + body.length + "\r\n"
                + "Connection: close\r\n\r\n";
        out.write(header.getBytes(StandardCharsets.UTF_8));
        out.write(body);
        out.flush();
    }
}
