package git.artdeell.mojo;

import static android.content.res.Configuration.ORIENTATION_PORTRAIT;
import android.Manifest;
import android.app.NotificationManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;
import android.system.Os;
import android.media.MediaPlayer;
import android.view.View;
import android.view.WindowManager;
import android.widget.ImageButton;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.appcompat.app.AlertDialog;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;
import androidx.fragment.app.Fragment;
import androidx.fragment.app.FragmentContainerView;
import androidx.fragment.app.FragmentManager;

import com.kdt.mcgui.ProgressLayout;

import git.artdeell.mojo.authenticator.accounts.Accounts;
import git.artdeell.mojo.extra.ExtraConstants;
import git.artdeell.mojo.extra.ExtraCore;
import git.artdeell.mojo.extra.ExtraListener;
import git.artdeell.mojo.fragments.MainMenuFragment;
import git.artdeell.mojo.fragments.MicrosoftLoginFragment;
import git.artdeell.mojo.fragments.SelectAuthFragment;
import git.artdeell.mojo.instances.Instance;
import git.artdeell.mojo.instances.InstanceInstaller;
import git.artdeell.mojo.instances.Instances;
import git.artdeell.mojo.utils.lifecycle.ContextAwareDoneListener;
import git.artdeell.mojo.utils.lifecycle.ContextExecutor;
import git.artdeell.mojo.modding.modpacks.imagecache.IconCacheJanitor;
import git.artdeell.mojo.prefs.LauncherPreferences;
import git.artdeell.mojo.prefs.screens.LauncherPreferenceFragment;
import git.artdeell.mojo.progresskeeper.ProgressKeeper;
import git.artdeell.mojo.progresskeeper.TaskCountListener;
import git.artdeell.mojo.services.ProgressServiceKeeper;
import git.artdeell.mojo.tasks.mojson.MoJsonExtras;
import git.artdeell.mojo.tasks.AsyncVersionList;
import git.artdeell.mojo.tasks.mojson.MoJsonDownloader;
import git.artdeell.mojo.utils.DiscordPresence;
import git.artdeell.mojo.utils.NotificationUtils;

public class LauncherActivity extends BaseActivity {
    public static final String SETTING_FRAGMENT_TAG = "SETTINGS_FRAGMENT";

    private FragmentContainerView mFragmentView;
    private ImageButton mSettingsButton;
    private ProgressLayout mProgressLayout;
    private ProgressServiceKeeper mProgressServiceKeeper;
    private NotificationManager mNotificationManager;
    private static ActivityResultLauncher<String> mRequestPermissionLauncher;

    /* Allows to switch from one button "type" to another */
    private final FragmentManager.FragmentLifecycleCallbacks mFragmentCallbackListener = new FragmentManager.FragmentLifecycleCallbacks() {
        @Override
        public void onFragmentResumed(@NonNull FragmentManager fm, @NonNull Fragment f) {
            mSettingsButton.setImageDrawable(ContextCompat.getDrawable(getBaseContext(), f instanceof MainMenuFragment
                    ? R.drawable.ic_px_sliders : R.drawable.ic_px_home));
        }
    };

    /* Listener for the back button in settings */
    private final ExtraListener<String> mBackPreferenceListener = (key, value) -> {
        if(value.equals("true")) onBackPressed();
        return false;
    };

    /* Listener for the auth method selection screen */
    private final ExtraListener<Boolean> mSelectAuthMethod = (key, value) -> {
        // The "false" value is used to stop auth method selection
        FragmentManager manager = getSupportFragmentManager();
        if(!value || manager.isStateSaved()) return false;
        Fragment fragment = manager.findFragmentById(mFragmentView.getId());
        // Allow starting the add account only from the main menu, should it be moved to fragment itself ?
        if(!(fragment instanceof MainMenuFragment)) return false;

        Tools.swapFragment(this, SelectAuthFragment.class, SelectAuthFragment.TAG, null);
        return false;
    };

    /* Listener for the settings fragment */
    private MediaPlayer mMusicPlayer;
    private static LauncherActivity sInstance;

    /** Receives play/pause commands from the in-game drawer (game process). */
        private final android.content.BroadcastReceiver mMusicControlReceiver = new android.content.BroadcastReceiver() {
        @Override
        public void onReceive(android.content.Context context, android.content.Intent intent) {
            if (intent == null) return;
            if (git.artdeell.mojo.utils.MusicPlaybackManager.ACTION_OPEN_PLAYER.equals(intent.getAction())) {
                android.os.Handler ui = new android.os.Handler(android.os.Looper.getMainLooper());
                ui.postDelayed(LauncherActivity.this::openMusicPlayerScreen, 150);
                return;
            }
            String command = intent.getStringExtra(git.artdeell.mojo.utils.MusicPlaybackManager.EXTRA_COMMAND);
            if (git.artdeell.mojo.utils.MusicPlaybackManager.CMD_TOGGLE.equals(command)) {
                git.artdeell.mojo.utils.MusicPlaybackManager manager =
                        git.artdeell.mojo.utils.MusicPlaybackManager.get();
                if (manager.getCurrentSong() == null) {
                    android.widget.Toast.makeText(context, R.string.music_no_song_loaded,
                            android.widget.Toast.LENGTH_LONG).show();
                } else {
                    manager.toggle();
                }
            }
        }
    };

    private final View.OnClickListener mSettingButtonListener = v -> {
        FragmentManager manager = getSupportFragmentManager();
        if(manager.isStateSaved()) return;
        Fragment fragment = manager.findFragmentById(mFragmentView.getId());
        if(fragment instanceof MainMenuFragment){
            Tools.swapFragment(this, LauncherPreferenceFragment.class, SETTING_FRAGMENT_TAG, null);
        } else{
            // The setting button doubles as a home button now
            Tools.backToMainMenu(this);
        }
    };

    private final ExtraListener<Boolean> mLaunchGameListener = (key, value) -> {
        if(!ProgressLayout.ensureNoOngoingTasks(this)) return false;

        Instance selectedInstance = Instances.loadSelectedInstance();

        if(selectedInstance == null) {
            Toast.makeText(this, R.string.no_instance, Toast.LENGTH_LONG).show();
            return false;
        }

        if(selectedInstance.installer != null) {
            selectedInstance.installer.start();
            return false;
        }

        if (!Tools.isValidString(selectedInstance.versionId)){
            Toast.makeText(this, R.string.error_no_version, Toast.LENGTH_LONG).show();
            return false;
        }

        if(Accounts.getCurrent() == null){
            Toast.makeText(this, R.string.no_saved_accounts, Toast.LENGTH_LONG).show();
            ExtraCore.setValue(ExtraConstants.SELECT_AUTH_METHOD, true);
            return false;
        }
        String normalizedVersionId = MoJsonExtras.normalizeVersionId(selectedInstance.versionId);
        JVersionList.Version mcVersion = MoJsonExtras.getListedVersion(normalizedVersionId);
        new MoJsonDownloader().start(
                this.getAssets(),
                mcVersion,
                normalizedVersionId,
                new ContextAwareDoneListener(this, normalizedVersionId)
        );
        return false;
    };

    private final TaskCountListener mDoubleLaunchPreventionListener = taskCount -> {
        // Hide the notification that starts the game if there are tasks executing.
        // Prevents the user from trying to launch the game with tasks ongoing.
        if(taskCount > 0) {
            Tools.runOnUiThread(() ->
                    mNotificationManager.cancel(NotificationUtils.NOTIFICATION_ID_GAME_START)
            );
        }
        return false;
    };
    @Override
    protected boolean shouldIgnoreNotch() {
        return getResources().getConfiguration().orientation == ORIENTATION_PORTRAIT;
    }

    @Override
    public boolean setFullscreen() {
        return false;
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        sInstance = this;
        try {
            android.content.IntentFilter musicFilter = new android.content.IntentFilter(
                    git.artdeell.mojo.utils.MusicPlaybackManager.ACTION_CONTROL);
            musicFilter.addAction(git.artdeell.mojo.utils.MusicPlaybackManager.ACTION_OPEN_PLAYER);
            if (android.os.Build.VERSION.SDK_INT >= 33) {
                registerReceiver(mMusicControlReceiver, musicFilter, android.content.Context.RECEIVER_NOT_EXPORTED);
            } else {
                registerReceiver(mMusicControlReceiver, musicFilter);
            }
        } catch (Throwable ignored) {
        }
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_mojo_ui);
        getWindow().setStatusBarColor(ContextCompat.getColor(this, R.color.home_bg));
        applyImmersiveMode();
        applyMusicSettings();
        boolean reduceMotion = false;
        try {
            reduceMotion = LauncherPreferences.DEFAULT_PREF != null
                    && LauncherPreferences.DEFAULT_PREF.getBoolean("reduceMotion", false);
        } catch (Throwable ignored) {
        }
        boolean openMusicDirect = getIntent() != null && getIntent().getBooleanExtra("open_music", false)
                && savedInstanceState == null;
        if (openMusicDirect) getIntent().removeExtra("open_music");
        if (!reduceMotion && !openMusicDirect) {
            git.artdeell.mojo.utils.HybridUI.Intro.show(this);
        }
        MoJsonDownloader.prepareSubstitutionMap(getAssets());

        try {
            Os.setenv("TMPDIR", Tools.DIR_CACHE.getAbsolutePath(), true);
         }
        catch (Exception e) {
            throw new RuntimeException(e);
        }

        IconCacheJanitor.runJanitor();

        getWindow().setBackgroundDrawable(null);
        bindViews();
        mRequestPermissionLauncher = this.registerForActivityResult(
                new ActivityResultContracts.RequestPermission(),
                isAllowed -> {
                    if(!isAllowed) Tools.runOnUiThread(() -> Toast.makeText(this, R.string.notification_permission_toast, Toast.LENGTH_LONG).show());
                }
        );
        checkNotificationPermission();
        if(LauncherPreferences.PREF_MIGRATION_NOTICE)
            MojoApplication.sExecutorService.submit(this::checkPreviousInstalls);

        mNotificationManager = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
        ProgressKeeper.addTaskCountListener(mDoubleLaunchPreventionListener);
        ProgressKeeper.addTaskCountListener((mProgressServiceKeeper = new ProgressServiceKeeper(this)));

        mSettingsButton.setOnClickListener(mSettingButtonListener);
        ProgressKeeper.addTaskCountListener(mProgressLayout);
        ExtraCore.addExtraListener(ExtraConstants.BACK_PREFERENCE, mBackPreferenceListener);
        ExtraCore.addExtraListener(ExtraConstants.SELECT_AUTH_METHOD, mSelectAuthMethod);

        ExtraCore.addExtraListener(ExtraConstants.LAUNCH_GAME, mLaunchGameListener);

        new AsyncVersionList().getVersionList(versions -> ExtraCore.setValue(ExtraConstants.RELEASE_TABLE, versions));

        mProgressLayout.observe(ProgressLayout.DOWNLOAD_GAME);
        mProgressLayout.observe(ProgressLayout.UNPACK_RUNTIME);
        mProgressLayout.observe(ProgressLayout.INSTALL_MODPACK);
        mProgressLayout.observe(ProgressLayout.AUTHENTICATE);
        mProgressLayout.observe(ProgressLayout.DOWNLOAD_VERSION_LIST);
        mProgressLayout.observe(ProgressLayout.INSTANCE_INSTALL);
        mProgressLayout.observe(ProgressLayout.DATA_MIGRATION);

        if (openMusicDirect) {
            getWindow().getDecorView().post(this::openMusicPlayerScreen);
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        ContextExecutor.setActivity(this);
        applyMusicSettings();
        DiscordPresence.updateForLauncher(this);
        InstanceInstaller.postInstallCheck(this);
    }

    @Override
    protected void onPause() {
        super.onPause();
        ContextExecutor.clearActivity();
        pauseMusic();
        // Hand the profile card over to the game (or clear it in background)
        DiscordPresence.clearNow(this);
    }

    @Override
    protected void onStart() {
        super.onStart();
        getSupportFragmentManager().registerFragmentLifecycleCallbacks(mFragmentCallbackListener, true);
    }

    @Override
    protected void onDestroy() {
        if (sInstance == this) sInstance = null;
        try {
            unregisterReceiver(mMusicControlReceiver);
        } catch (Throwable ignored) {
        }
        DiscordPresence.clearNow(this);
        super.onDestroy();
        releaseMusic();
        mProgressLayout.cleanUpObservers();
        ProgressKeeper.removeTaskCountListener(mProgressLayout);
        ProgressKeeper.removeTaskCountListener(mProgressServiceKeeper);
        ExtraCore.removeExtraListenerFromValue(ExtraConstants.BACK_PREFERENCE, mBackPreferenceListener);
        ExtraCore.removeExtraListenerFromValue(ExtraConstants.SELECT_AUTH_METHOD, mSelectAuthMethod);
        ExtraCore.removeExtraListenerFromValue(ExtraConstants.LAUNCH_GAME, mLaunchGameListener);

        getSupportFragmentManager().unregisterFragmentLifecycleCallbacks(mFragmentCallbackListener);
    }

    /** Custom implementation to feel more natural when a backstack isn't present */
    @Override
    public void onBackPressed() {
        MicrosoftLoginFragment fragment = (MicrosoftLoginFragment) getVisibleFragment(MicrosoftLoginFragment.TAG);
        if(fragment != null){
            if(fragment.canGoBack()){
                fragment.goBack();
                return;
            }
        }

        super.onBackPressed();
    }

    @SuppressWarnings("SameParameterValue")
    private Fragment getVisibleFragment(String tag){
        Fragment fragment = getSupportFragmentManager().findFragmentByTag(tag);
        if(fragment != null && fragment.isVisible()) {
            return fragment;
        }
        return null;
    }

    @SuppressWarnings("unused")
    private Fragment getVisibleFragment(int id){
        Fragment fragment = getSupportFragmentManager().findFragmentById(id);
        if(fragment != null && fragment.isVisible()) {
            return fragment;
        }
        return null;
    }

    public void askForPermission(int minApi, final String permission) {
        if(Build.VERSION.SDK_INT < minApi) return;
        mRequestPermissionLauncher.launch(permission);
    }
    public boolean checkForPermission(int minApi, final String permission) {
        return Build.VERSION.SDK_INT < minApi ||
                ContextCompat.checkSelfPermission(this, permission) != PackageManager.PERMISSION_DENIED;
    }
    public boolean checkForPermissionRationale(int minApi, final String permission) {
        return checkForPermission(minApi, permission) || ActivityCompat.shouldShowRequestPermissionRationale(this, permission);
    }

    private void checkNotificationPermission() {
        if(LauncherPreferences.PREF_SKIP_NOTIFICATION_PERMISSION_CHECK ||
            this.checkForPermission(33, Manifest.permission.POST_NOTIFICATIONS)) {
            return;
        }
        showNotificationPermissionReasoning();
    }

    // Call async
    private void checkPreviousInstalls(){
        final String[] packages = {"git.artdeell.mojo", "git.artdeell.mojo.debug", "git.artdeell.mojo.pub"};
        for(String s : packages){
            Intent i = getPackageManager().getLaunchIntentForPackage(s);
            if(i == null) continue;
            Tools.runOnUiThread(() ->
                    new AlertDialog.Builder(this)
                        .setTitle(R.string.migration_progress_warning_title)
                        .setMessage(R.string.migration_notice)
                        .setPositiveButton(android.R.string.ok, (d, button) -> LauncherPreferences.DEFAULT_PREF.edit().putBoolean("migrationNotice", false).apply())
                        .setOnDismissListener(d -> LauncherPreferences.PREF_MIGRATION_NOTICE = false)
                        .show());
            break;
        }
    }

    private void showNotificationPermissionReasoning() {
        new AlertDialog.Builder(this)
                .setTitle(R.string.notification_permission_dialog_title)
                .setMessage(R.string.notification_permission_dialog_text)
                .setPositiveButton(android.R.string.ok, (d, w) ->
                        askForPermission(33, Manifest.permission.POST_NOTIFICATIONS))
                .setNegativeButton(android.R.string.cancel, (d, w)-> handleNoNotificationPermission())
                .show();
    }

    private void handleNoNotificationPermission() {
        LauncherPreferences.PREF_SKIP_NOTIFICATION_PERMISSION_CHECK = true;
        LauncherPreferences.DEFAULT_PREF.edit()
                .putBoolean(LauncherPreferences.PREF_KEY_SKIP_NOTIFICATION_CHECK, true)
                .apply();
    }

    /** Opens the music player screen (used from the in-game drawer). */
    public void openMusicPlayerScreen() {
        try {
            if (isFinishing() || isDestroyed()) return;
            getSupportFragmentManager().beginTransaction()
                    .setReorderingAllowed(true)
                    .addToBackStack(git.artdeell.mojo.fragments.MusicPlayerFragment.class.getName())
                    .replace(R.id.container_fragment, git.artdeell.mojo.fragments.MusicPlayerFragment.class,
                            null, "MUSIC_PLAYER_TAG")
                    .commitAllowingStateLoss();
        } catch (Throwable ignored) {
        }
    }

    /** Pauses the background loop while a song plays in the launcher
     *  music player, and resumes it (per preferences) afterwards. */
    public static void setBackgroundMusicDucked(boolean ducked) {        LauncherActivity activity = sInstance;
        if (activity == null) return;
        if (ducked) {
            activity.pauseMusic();
        } else {
            activity.applyMusicSettings();
        }
    }

    /** Launcher background music (Settings > Miscellaneous): off by default,
     *  controlled by musicEnabled + musicVolume preferences. */
    public void applyMusicSettings() {
        boolean enabled = false;
        int volume = 40;
        try {
            if (LauncherPreferences.DEFAULT_PREF != null) {
                enabled = LauncherPreferences.DEFAULT_PREF.getBoolean("musicEnabled", false);
                volume = LauncherPreferences.DEFAULT_PREF.getInt("musicVolume", 40);
            }
        } catch (Throwable ignored) {
        }
        if (!enabled) {
            if (mMusicPlayer != null) {
                try { mMusicPlayer.pause(); } catch (Throwable ignored) {}
            }
            return;
        }
        try {
            if (mMusicPlayer == null) {
                mMusicPlayer = MediaPlayer.create(this, R.raw.music_loop);
                if (mMusicPlayer != null) {
                    mMusicPlayer.setLooping(true);
                }
            }
            if (mMusicPlayer != null) {
                float level = Math.max(0f, Math.min(1f, volume / 100f));
                mMusicPlayer.setVolume(level, level);
                if (!mMusicPlayer.isPlaying()) mMusicPlayer.start();
            }
        } catch (Throwable ignored) {
        }
    }

    private void pauseMusic() {
        if (mMusicPlayer != null) {
            try { mMusicPlayer.pause(); } catch (Throwable ignored) {}
        }
    }

    private void releaseMusic() {
        if (mMusicPlayer != null) {
            try { mMusicPlayer.release(); } catch (Throwable ignored) {}
            mMusicPlayer = null;
        }
    }

    /** Immersive fullscreen for the frosted-glass launcher UI; sticky reveal on swipe. */
    public void applyImmersiveMode() {
        View decor = getWindow().getDecorView();
        boolean fullscreen = true;
        try {
            fullscreen = LauncherPreferences.DEFAULT_PREF == null
                    || LauncherPreferences.DEFAULT_PREF.getBoolean("launcherFullscreen", true);
        } catch (Throwable ignored) {
        }
        if (!fullscreen) {
            decor.setSystemUiVisibility(View.SYSTEM_UI_FLAG_LAYOUT_STABLE);
            getWindow().clearFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN);
            return;
        }
        decor.setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                        | View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                        | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                        | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                        | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                        | View.SYSTEM_UI_FLAG_FULLSCREEN);
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) {
            applyImmersiveMode();
        }
    }

    /** Stuff all the view boilerplate here */
    private void bindViews(){
        mFragmentView = findViewById(R.id.container_fragment);
        mSettingsButton = findViewById(R.id.setting_button);
        mProgressLayout = findViewById(R.id.progress_layout);
        ImageButton downloadButton = findViewById(R.id.download_button);
        if (downloadButton != null) {
            downloadButton.setOnClickListener(v -> Tools.swapFragment(
                    this,
                    git.artdeell.mojo.fragments.SearchModFragment.class,
                    git.artdeell.mojo.fragments.SearchModFragment.TAG,
                    null
            ));
        }
        ImageButton skinHeadButton = findViewById(R.id.skin_head_button);
        if (skinHeadButton != null) {
            java.io.File skinFile = new java.io.File(Tools.DIR_GAME_HOME, "skins/custom_skin.png");
            if (skinFile.exists()) {
                android.graphics.Bitmap skinBitmap = android.graphics.BitmapFactory.decodeFile(skinFile.getAbsolutePath());
                if (skinBitmap != null) {
                    skinHeadButton.setImageBitmap(git.artdeell.mojo.utils.SkinPreviewHelper.renderHead(skinBitmap));
                }
            }
            skinHeadButton.setOnClickListener(v -> Tools.swapFragment(
                    this,
                    git.artdeell.mojo.fragments.SkinManagerFragment.class,
                    git.artdeell.mojo.fragments.SkinManagerFragment.TAG,
                    null
            ));
        }
    }
}
