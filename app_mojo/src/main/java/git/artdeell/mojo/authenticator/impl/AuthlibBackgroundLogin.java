package git.artdeell.mojo.authenticator.impl;

import static git.artdeell.mojo.MojoApplication.sExecutorService;

import android.util.Log;

import androidx.annotation.NonNull;

import com.kdt.mcgui.ProgressLayout;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.UUID;

import git.artdeell.mojo.Tools;
import git.artdeell.mojo.authenticator.AuthType;
import git.artdeell.mojo.authenticator.BackgroundLogin;
import git.artdeell.mojo.authenticator.accounts.Account;
import git.artdeell.mojo.authenticator.accounts.Accounts;
import git.artdeell.mojo.authenticator.listener.LoginListener;

/**
 * Custom authlib-injector (Yggdrasil) server login, HMCL-style:
 * POST {server}/auth/authenticate {username, password, clientToken} to log in,
 * POST {server}/auth/refresh {accessToken, clientToken} to renew the token.
 * The clientToken is kept in Account.refreshToken, the server URL in
 * Account.authServerUrl; GameRunner passes the same URL to the
 * authlib-injector javaagent at launch.
 *
 * createAccount's "code" packs server URL, username and password separated
 * by newlines (see AuthlibLoginFragment).
 */
public class AuthlibBackgroundLogin implements BackgroundLogin {
    public static final BackgroundLogin.Creator CREATOR = AuthlibBackgroundLogin::new;

    private static final long TOKEN_LIFETIME_MS = 7L * 24 * 3600 * 1000;

    private AuthlibBackgroundLogin() {
    }

    @Override
    public void createAccount(@NonNull LoginListener loginListener, String code) {
        String[] parts = code != null ? code.split("\n", 3) : new String[0];
        if (parts.length < 2 || parts[0].trim().isEmpty() || parts[1].trim().isEmpty()) {
            Tools.runOnUiThread(() -> loginListener.onLoginError(
                    new IllegalArgumentException("Auth server URL and username are required")));
            return;
        }
        final String serverUrl = normalizeServerUrl(parts[0]);
        final String username = parts[1].trim();
        final String password = parts.length > 2 ? parts[2] : "";
        final String clientToken = UUID.randomUUID().toString();

        ProgressLayout.setProgress(ProgressLayout.AUTHENTICATE, 0);
        sExecutorService.execute(() -> {
            try {
                loginListener.setMaxLoginProgress(2);
                JSONObject payload = new JSONObject();
                payload.put("username", username);
                payload.put("password", password);
                payload.put("clientToken", clientToken);
                payload.put("requestUser", false);
                JSONObject response = postJson(joinUrl(serverUrl, "/auth/authenticate"), payload);
                final String accessToken = response.getString("accessToken");
                JSONObject profile = pickProfile(response);
                if (profile == null) {
                    throw new IOException("Server did not return a player profile");
                }
                final String profileId = profile.getString("id");
                final String profileName = profile.optString("name", username);

                Account account = Accounts.create(acc -> {
                    acc.authType = AuthType.AUTHLIB;
                    acc.accessToken = accessToken;
                    acc.refreshToken = clientToken;
                    acc.profileId = profileId;
                    acc.username = profileName;
                    acc.authServerUrl = serverUrl;
                    acc.xuid = null;
                    acc.expiresAt = System.currentTimeMillis() + TOKEN_LIFETIME_MS;
                });
                Tools.runOnUiThread(() -> loginListener.onLoginDone(account));
            } catch (Exception e) {
                Log.e("AuthlibLogin", "Authentication failed", e);
                Tools.runOnUiThread(() -> loginListener.onLoginError(e));
            } finally {
                ProgressLayout.clearProgress(ProgressLayout.AUTHENTICATE);
            }
        });
    }

    @Override
    public void refreshAccount(@NonNull LoginListener loginListener, Account account) {
        if (account.authServerUrl == null || account.authServerUrl.isEmpty()) {
            Tools.runOnUiThread(() -> loginListener.onLoginError(
                    new IllegalStateException("This account has no auth server URL")));
            return;
        }
        final String serverUrl = account.authServerUrl;
        ProgressLayout.setProgress(ProgressLayout.AUTHENTICATE, 0);
        sExecutorService.execute(() -> {
            try {
                loginListener.setMaxLoginProgress(1);
                JSONObject payload = new JSONObject();
                payload.put("accessToken", account.accessToken);
                payload.put("clientToken", account.refreshToken);
                payload.put("requestUser", false);
                JSONObject response = postJson(joinUrl(serverUrl, "/auth/refresh"), payload);
                account.accessToken = response.getString("accessToken");
                JSONObject profile = response.optJSONObject("selectedProfile");
                if (profile != null) {
                    account.profileId = profile.optString("id", account.profileId);
                    account.username = profile.optString("name", account.username);
                }
                account.expiresAt = System.currentTimeMillis() + TOKEN_LIFETIME_MS;
                try {
                    account.save();
                } catch (IOException saveError) {
                    Log.w("AuthlibLogin", "Failed to save refreshed account", saveError);
                }
                Tools.runOnUiThread(() -> loginListener.onLoginDone(account));
            } catch (Exception e) {
                Log.e("AuthlibLogin", "Token refresh failed", e);
                Tools.runOnUiThread(() -> loginListener.onLoginError(e));
            } finally {
                ProgressLayout.clearProgress(ProgressLayout.AUTHENTICATE);
            }
        });
    }

    private static JSONObject pickProfile(JSONObject response) {
        JSONObject selected = response.optJSONObject("selectedProfile");
        if (selected != null) return selected;
        org.json.JSONArray available = response.optJSONArray("availableProfiles");
        if (available != null && available.length() > 0) {
            return available.optJSONObject(0);
        }
        return null;
    }

    static String normalizeServerUrl(String raw) {
        String url = raw.trim();
        while (url.endsWith("/")) {
            url = url.substring(0, url.length() - 1);
        }
        if (!url.startsWith("http://") && !url.startsWith("https://")) {
            url = "https://" + url;
        }
        return url;
    }

    private static String joinUrl(String base, String path) {
        return base + path;
    }

    private static JSONObject postJson(String url, JSONObject payload) throws Exception {
        HttpURLConnection connection = (HttpURLConnection) new URL(url).openConnection();
        connection.setRequestMethod("POST");
        connection.setRequestProperty("Content-Type", "application/json");
        connection.setConnectTimeout(15000);
        connection.setReadTimeout(15000);
        connection.setDoOutput(true);
        try (OutputStream out = connection.getOutputStream()) {
            out.write(payload.toString().getBytes(StandardCharsets.UTF_8));
        }
        int status = connection.getResponseCode();
        InputStream stream = status >= 200 && status < 300
                ? connection.getInputStream() : connection.getErrorStream();
        String body = stream != null ? readAll(stream) : "";
        connection.disconnect();
        if (status < 200 || status >= 300) {
            String detail = body.length() > 200 ? body.substring(0, 200) : body;
            throw new IOException("Auth server returned HTTP " + status + (detail.isEmpty() ? "" : ": " + detail));
        }
        return new JSONObject(body);
    }

    private static String readAll(InputStream in) throws IOException {
        ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        byte[] chunk = new byte[8192];
        int read;
        while ((read = in.read(chunk)) != -1) {
            buffer.write(chunk, 0, read);
        }
        return buffer.toString(StandardCharsets.UTF_8.name());
    }
}
