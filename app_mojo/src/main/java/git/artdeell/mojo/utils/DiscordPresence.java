package git.artdeell.mojo.utils;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.Process;
import android.util.Log;

import androidx.preference.PreferenceManager;

import com.discord.socialsdk.rpc.IDiscordRpcCallback;
import com.discord.socialsdk.rpc.IDiscordRpcConnection;
import com.discord.socialsdk.rpc.IDiscordRpcService;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.List;
import java.util.UUID;

import git.artdeell.mojo.MojoApplication;
import git.artdeell.mojo.instances.Instance;
import git.artdeell.mojo.instances.Instances;

/**
 * Publishes a Discord Rich Presence ("Playing Hybrid Launcher") on the
 * user's Discord profile while the launcher or a game is open.
 *
 * Talks directly to the Discord Android app's Social SDK RPC service
 * (com.discord.socialsdk.rpc.IDiscordRpcService) over Binder — the same
 * SET_ACTIVITY frames the desktop discord-ipc protocol uses. No Discord
 * account token or login is involved, and nothing happens when the Discord
 * app is not installed/signed in or the user has not enabled the feature
 * and pasted an Application ID (created for free at
 * discord.com/developers/applications) in Settings &gt; Discord.
 *
 * Every failure is swallowed and logged: presence must never break or slow
 * down launching the game. One static instance exists per process; the
 * launcher ({@code :launcher}) and the game ({@code :game}) hand off by
 * clearing on pause/destroy and setting on resume.
 */
public final class DiscordPresence {

    private static final String TAG = "DiscordPresence";
    private static final String RPC_ACTION = "com.discord.socialsdk.rpc.IDiscordRpcService";
    private static final String RPC_VERSION = "1";
    private static final String[] DISCORD_PACKAGES = {
            "com.discord", "com.discord.canary", "com.discord.ptb", "com.discord.debug"
    };
    private static final long RETRY_MS = 15_000L;
    private static final long HEARTBEAT_MS = 60_000L;
    private static final long BIND_TIMEOUT_MS = 5_000L;
    private static final int MAX_FIELD = 120;

    // Hybrid Launcher's own Discord application (public identifier, not a secret).
    // Used until the user pastes their own Application ID in Settings > Discord.
    private static final long DEFAULT_APP_ID = 1587513145017114697L;

    private static final Object LOCK = new Object();
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private static Context sAppContext;
    private static IDiscordRpcConnection sConnection;
    private static ServiceConnection sServiceConnection;
    private static long sConnectedAppId = 0;
    private static boolean sConnecting = false;
    private static int sConnectToken = 0;
    private static long sLastConnectAttemptMs = 0;

    private static String sDesiredDetails;
    private static String sDesiredState;
    private static String sPushedSignature;
    private static long sStartEpochSec = 0;

    private static Runnable sHeartbeat;

    private DiscordPresence() {
    }

    // ------------------------------------------------------------- public API

    /** Show "In the launcher" presence (details) with the instance name (state). */
    public static void updateForLauncher(Context context) {
        String state = "";
        try {
            Instance instance = Instances.loadSelectedInstance();
            if (instance != null && instance.name != null) state = instance.name;
        } catch (Exception ignored) {
        }
        update(context, "In the launcher", state);
    }

    /** Show the game being played with an elapsed-time timer. */
    public static void updateForGame(Context context, String instanceName, String versionId) {
        String details = instanceName != null && !instanceName.trim().isEmpty()
                ? instanceName.trim() : "Minecraft";
        String state = versionId != null && !versionId.trim().isEmpty()
                ? "Minecraft " + versionId.trim() : "Minecraft";
        update(context, details, state);
    }

    /** Show the song currently playing in the launcher music player. */
    public static void updateForSong(Context context, String title, String artist) {
        String details = title != null && !title.trim().isEmpty() ? title.trim() : "Unknown song";
        String state = artist != null && !artist.trim().isEmpty()
                ? "Listening to " + artist.trim() : "Listening to music";
        update(context, details, state);
    }

    /** Set (or replace) the desired presence. No-op when the feature is off. */
    public static void update(Context context, String details, String state) {
        if (context == null) return;
        sAppContext = context.getApplicationContext();
        if (!isEnabled()) {
            clearInternal();
            return;
        }
        long appId = readAppId();
        if (appId <= 0) return;

        String newDetails = clip(details);
        String newState = clip(state);
        String signature = newDetails + "\n" + newState;
        synchronized (LOCK) {
            boolean changed = !signature.equals(sDesiredDetails + "\n" + sDesiredState);
            sDesiredDetails = newDetails;
            sDesiredState = newState;
            if (changed) {
                sStartEpochSec = System.currentTimeMillis() / 1000L;
            }
            if (sConnectedAppId != 0 && sConnectedAppId != appId) {
                disconnectLocked();
            }
        }
        startHeartbeat();
        ensureConnected(appId);
        pushIfNeeded(appId);
    }

    /**
     * Synchronous variant of {@link #clear(Context)} for onPause/onDestroy:
     * sends the clear frame and disconnects on the calling thread so the
     * presence is gone from Discord even if the process is killed right
     * after (e.g. swiped away from recents).
     */
    public static void clearNow(Context context) {
        if (context != null) sAppContext = context.getApplicationContext();
        stopHeartbeat();
        IDiscordRpcConnection connection;
        synchronized (LOCK) {
            sDesiredDetails = null;
            sDesiredState = null;
            sPushedSignature = null;
            connection = sConnection;
            sConnection = null;
        }
        if (connection != null) {
            try {
                JSONObject args = new JSONObject();
                args.put("pid", Process.myPid());
                args.put("activity", JSONObject.NULL);
                JSONObject frame = new JSONObject();
                frame.put("cmd", "SET_ACTIVITY");
                frame.put("args", args);
                frame.put("nonce", UUID.randomUUID().toString());
                connection.sendFrame(frame.toString());
            } catch (Exception ignored) {
            }
            try {
                connection.disconnect();
            } catch (Exception ignored) {
            }
        }
        synchronized (LOCK) {
            unbindLocked();
        }
    }

    /** Remove the presence card and drop the connection. */
    public static void clear(Context context) {
        if (context != null) sAppContext = context.getApplicationContext();
        clearInternal();
    }

    /**
     * Re-read the settings after the user toggles the feature or edits the
     * Application ID: disconnects the old app ID, clears when disabled, and
     * republishes the current desired activity otherwise.
     */
    public static void refresh(Context context) {
        if (context == null) return;
        sAppContext = context.getApplicationContext();
        if (!isEnabled()) {
            clearInternal();
            return;
        }
        long appId = readAppId();
        if (appId <= 0) {
            clearInternal();
            return;
        }
        synchronized (LOCK) {
            if (sConnectedAppId != 0 && sConnectedAppId != appId) {
                disconnectLocked();
            }
        }
        if (sDesiredDetails != null) {
            startHeartbeat();
            ensureConnected(appId);
            pushIfNeeded(appId);
        }
    }

    // ------------------------------------------------------------- prefs

    private static SharedPreferences prefs() {
        if (sAppContext == null) return null;
        return PreferenceManager.getDefaultSharedPreferences(sAppContext);
    }

    private static boolean isEnabled() {
        SharedPreferences p = prefs();
        if (p == null) return true;
        // Auto-on migration: existing installs may have the old stored
        // "false" from before the default was flipped. Turn presence on
        // once, automatically; after that the settings toggle is honored.
        if (!p.getBoolean("discordPresenceAutoOnV2", false)) {
            p.edit().putBoolean("discordPresenceAutoOnV2", true)
                    .putBoolean("discordPresenceEnabled", true).apply();
        }
        return p.getBoolean("discordPresenceEnabled", true);
    }

    private static long readAppId() {
        SharedPreferences p = prefs();
        if (p != null) {
            String raw = p.getString("discordPresenceAppId", "");
            if (raw != null) {
                try {
                    long parsed = Long.parseLong(raw.trim());
                    if (parsed > 0) return parsed;
                } catch (NumberFormatException ignored) {
                }
            }
        }
        return DEFAULT_APP_ID;
    }

    // ------------------------------------------------------------- connection

    private static void ensureConnected(long appId) {
        synchronized (LOCK) {
            if (sConnection != null && sConnection.asBinder().isBinderAlive()
                    && sConnectedAppId == appId) {
                return;
            }
            if (sConnecting) return;
            long now = System.currentTimeMillis();
            if (sLastConnectAttemptMs != 0 && now - sLastConnectAttemptMs < RETRY_MS) return;
            sLastConnectAttemptMs = now;
            sConnecting = true;
        }
        MojoApplication.sExecutorService.execute(() -> {
            ComponentName component = findRpcComponent();
            if (component == null) {
                Log.w(TAG, "Discord RPC service not found (Discord missing, outdated, or signed out)");
                synchronized (LOCK) {
                    sConnecting = false;
                }
                return;
            }
            final int token;
            synchronized (LOCK) {
                token = ++sConnectToken;
            }
            MAIN.post(() -> bindDiscordService(component, appId, token));
            MAIN.postDelayed(() -> {
                synchronized (LOCK) {
                    if (sConnecting && token == sConnectToken && sConnection == null) {
                        Log.w(TAG, "Discord RPC bind timed out");
                        sConnecting = false;
                        unbindLocked();
                    }
                }
            }, BIND_TIMEOUT_MS);
        });
    }

    private static void bindDiscordService(ComponentName component, long appId, int token) {
        if (sAppContext == null) return;
        Intent intent = new Intent(RPC_ACTION).setComponent(component);
        ServiceConnection connection = new ServiceConnection() {
            @Override
            public void onServiceConnected(ComponentName name, IBinder binder) {
                if (binder == null) {
                    synchronized (LOCK) {
                        sConnecting = false;
                    }
                    return;
                }
                MojoApplication.sExecutorService.execute(() -> handshake(binder, appId, token));
            }

            @Override
            public void onServiceDisconnected(ComponentName name) {
                synchronized (LOCK) {
                    sConnection = null;
                    sConnecting = false;
                }
            }

            @Override
            public void onBindingDied(ComponentName name) {
                synchronized (LOCK) {
                    sConnection = null;
                    sConnecting = false;
                }
            }

            @Override
            public void onNullBinding(ComponentName name) {
                synchronized (LOCK) {
                    sConnecting = false;
                }
            }
        };
        synchronized (LOCK) {
            sServiceConnection = connection;
        }
        boolean ok;
        try {
            ok = sAppContext.bindService(intent, connection, Context.BIND_AUTO_CREATE);
        } catch (Exception e) {
            Log.w(TAG, "Discord RPC bindService threw", e);
            ok = false;
        }
        if (!ok) {
            Log.w(TAG, "Discord RPC bindService returned false for " + component);
            synchronized (LOCK) {
                sConnecting = false;
                unbindLocked();
            }
        }
    }

    private static void handshake(IBinder binder, long appId, int token) {
        IDiscordRpcService service = IDiscordRpcService.Stub.asInterface(binder);
        if (service == null) {
            synchronized (LOCK) {
                sConnecting = false;
            }
            return;
        }
        IDiscordRpcCallback callback = new IDiscordRpcCallback.Stub() {
            @Override
            public void onFrame(String frame) {
                // Nothing to react to: we only publish.
            }

            @Override
            public void onClose(int code, String message) {
                Log.d(TAG, "Discord RPC closed: " + code + " " + message);
                synchronized (LOCK) {
                    sConnection = null;
                    sConnecting = false;
                }
            }
        };
        IDiscordRpcConnection connection;
        try {
            connection = service.connect(appId, RPC_VERSION, callback);
        } catch (Exception e) {
            Log.w(TAG, "Discord RPC connect() failed", e);
            connection = null;
        }
        synchronized (LOCK) {
            sConnecting = false;
            if (token != sConnectToken) {
                // Superseded by a newer attempt; drop this connection.
                if (connection != null) {
                    try {
                        connection.disconnect();
                    } catch (Exception ignored) {
                    }
                }
                return;
            }
            if (connection == null) {
                unbindLocked();
                return;
            }
            sConnection = connection;
            sConnectedAppId = appId;
        }
        pushIfNeeded(appId);
    }

    // ------------------------------------------------------------- publishing

    private static void pushIfNeeded(long appId) {
        String signature;
        String details;
        String state;
        long startSec;
        synchronized (LOCK) {
            if (sConnection == null || sDesiredDetails == null) return;
            signature = sDesiredDetails + "\n" + sDesiredState;
            if (signature.equals(sPushedSignature)) return;
            details = sDesiredDetails;
            state = sDesiredState;
            startSec = sStartEpochSec;
        }
        sendActivityFrame(appId, details, state, startSec);
    }

    private static void pushForced(long appId) {
        String details;
        String state;
        long startSec;
        synchronized (LOCK) {
            if (sConnection == null || sDesiredDetails == null) return;
            details = sDesiredDetails;
            state = sDesiredState;
            startSec = sStartEpochSec;
        }
        sendActivityFrame(appId, details, state, startSec);
    }

    private static void sendActivityFrame(long appId, String details, String state, long startSec) {
        MojoApplication.sExecutorService.execute(() -> {
            IDiscordRpcConnection connection;
            synchronized (LOCK) {
                connection = sConnection;
            }
            if (connection == null) return;
            try {
                JSONObject activity = new JSONObject();
                activity.put("name", "Hybrid Launcher");
                activity.put("type", 0);
                if (details != null && !details.isEmpty()) activity.put("details", details);
                if (state != null && !state.isEmpty()) activity.put("state", state);
                if (startSec > 0) {
                    JSONObject timestamps = new JSONObject();
                    timestamps.put("start", startSec);
                    activity.put("timestamps", timestamps);
                }
                JSONArray buttons = new JSONArray();
                JSONObject joinButton = new JSONObject();
                joinButton.put("label", "Join our Discord");
                joinButton.put("url", "https://discord.gg/mj37bZvh2");
                buttons.put(joinButton);
                activity.put("buttons", buttons);

                JSONObject args = new JSONObject();
                args.put("pid", Process.myPid());
                args.put("activity", activity);
                JSONObject frame = new JSONObject();
                frame.put("cmd", "SET_ACTIVITY");
                frame.put("args", args);
                frame.put("nonce", UUID.randomUUID().toString());
                connection.sendFrame(frame.toString());
                synchronized (LOCK) {
                    sPushedSignature = details + "\n" + state;
                }
            } catch (Exception e) {
                Log.w(TAG, "Discord RPC sendFrame failed; will retry", e);
                synchronized (LOCK) {
                    sConnection = null;
                }
            }
        });
    }

    private static void clearInternal() {
        stopHeartbeat();
        IDiscordRpcConnection connection;
        synchronized (LOCK) {
            sDesiredDetails = null;
            sDesiredState = null;
            sPushedSignature = null;
            connection = sConnection;
            sConnection = null;
        }
        if (connection != null) {
            MojoApplication.sExecutorService.execute(() -> {
                try {
                    JSONObject args = new JSONObject();
                    args.put("pid", Process.myPid());
                    args.put("activity", JSONObject.NULL);
                    JSONObject frame = new JSONObject();
                    frame.put("cmd", "SET_ACTIVITY");
                    frame.put("args", args);
                    frame.put("nonce", UUID.randomUUID().toString());
                    connection.sendFrame(frame.toString());
                } catch (Exception e) {
                    Log.d(TAG, "Discord RPC clear frame failed (ignored)", e);
                }
                disconnectConnection(connection);
            });
        }
        synchronized (LOCK) {
            unbindLocked();
        }
    }

    private static void disconnectLocked() {
        IDiscordRpcConnection connection = sConnection;
        sConnection = null;
        sConnectedAppId = 0;
        sPushedSignature = null;
        unbindLocked();
        if (connection != null) {
            MojoApplication.sExecutorService.execute(() -> disconnectConnection(connection));
        }
    }

    private static void disconnectConnection(IDiscordRpcConnection connection) {
        try {
            connection.disconnect();
        } catch (Exception ignored) {
        }
    }

    private static void unbindLocked() {
        if (sAppContext != null && sServiceConnection != null) {
            try {
                sAppContext.unbindService(sServiceConnection);
            } catch (Exception ignored) {
            }
        }
        sServiceConnection = null;
    }

    // ------------------------------------------------------------- heartbeat

    private static void startHeartbeat() {
        if (sHeartbeat != null) return;
        sHeartbeat = () -> {
            if (!isEnabled()) {
                clearInternal();
                return;
            }
            long appId = readAppId();
            if (appId <= 0) return;
            synchronized (LOCK) {
                if (sDesiredDetails == null) return;
            }
            ensureConnected(appId);
            pushForced(appId);
            MAIN.postDelayed(sHeartbeat, HEARTBEAT_MS);
        };
        MAIN.postDelayed(sHeartbeat, HEARTBEAT_MS);
    }

    private static void stopHeartbeat() {
        if (sHeartbeat != null) {
            MAIN.removeCallbacks(sHeartbeat);
            sHeartbeat = null;
        }
    }

    // ------------------------------------------------------------- discovery

    private static ComponentName findRpcComponent() {
        if (sAppContext == null) return null;
        PackageManager pm = sAppContext.getPackageManager();
        for (String pkg : DISCORD_PACKAGES) {
            try {
                ComponentName byEnumeration = exportedRpcComponent(pm, pkg);
                if (byEnumeration != null) return byEnumeration;
            } catch (Exception e) {
                Log.d(TAG, "Service enumeration failed for " + pkg, e);
            }
            try {
                ComponentName byAction = resolveRpcComponent(pm, pkg);
                if (byAction != null) return byAction;
            } catch (Exception e) {
                Log.d(TAG, "Action resolve failed for " + pkg, e);
            }
        }
        return null;
    }

    private static ComponentName exportedRpcComponent(PackageManager pm, String pkg)
            throws PackageManager.NameNotFoundException {
        PackageInfo info = Build.VERSION.SDK_INT >= 33
                ? pm.getPackageInfo(pkg, PackageManager.PackageInfoFlags.of(0))
                : pm.getPackageInfo(pkg, 0);
        if (info.services == null) return null;
        for (ServiceInfo serviceInfo : info.services) {
            if (!serviceInfo.exported) continue;
            String name = serviceInfo.name != null ? serviceInfo.name : "";
            if (name.toLowerCase().contains("rpc")) {
                return new ComponentName(pkg, name);
            }
        }
        return null;
    }

    private static ComponentName resolveRpcComponent(PackageManager pm, String pkg) {
        Intent intent = new Intent(RPC_ACTION).setPackage(pkg);
        List<ResolveInfo> queried = Build.VERSION.SDK_INT >= 33
                ? pm.queryIntentServices(intent, PackageManager.ResolveInfoFlags.of(PackageManager.MATCH_ALL))
                : pm.queryIntentServices(intent, PackageManager.MATCH_ALL);
        if (queried != null) {
            for (ResolveInfo resolveInfo : queried) {
                if (resolveInfo.serviceInfo != null) {
                    return new ComponentName(resolveInfo.serviceInfo.packageName,
                            resolveInfo.serviceInfo.name);
                }
            }
        }
        ResolveInfo resolved = Build.VERSION.SDK_INT >= 33
                ? pm.resolveService(intent, PackageManager.ResolveInfoFlags.of(PackageManager.MATCH_ALL))
                : pm.resolveService(intent, PackageManager.MATCH_ALL);
        if (resolved != null && resolved.serviceInfo != null) {
            return new ComponentName(resolved.serviceInfo.packageName, resolved.serviceInfo.name);
        }
        return null;
    }

    private static String clip(String value) {
        if (value == null) return "";
        String trimmed = value.trim();
        return trimmed.length() > MAX_FIELD ? trimmed.substring(0, MAX_FIELD) : trimmed;
    }
}
