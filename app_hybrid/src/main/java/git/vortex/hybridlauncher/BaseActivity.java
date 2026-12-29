package git.vortex.hybridlauncher;

import android.content.*;
import android.content.res.Configuration;
import android.os.*;

import androidx.annotation.NonNull;
import androidx.appcompat.app.*;
import git.vortex.hybridlauncher.utils.*;

import static git.vortex.hybridlauncher.prefs.LauncherPreferences.PREF_IGNORE_NOTCH;

import git.vortex.hybridlauncher.prefs.LauncherPreferences;

import git.vortex.hybridlauncher.utils.LocaleUtils;

public abstract class BaseActivity extends AppCompatActivity {

    @Override
    protected void attachBaseContext(Context newBase) {
        Context ctx = LocaleUtils.setLocale(newBase);
        int themeRes = themeResourceFor(ctx);
        if (themeRes != 0) {
            ctx = new android.view.ContextThemeWrapper(ctx, themeRes);
        }
        super.attachBaseContext(ctx);
    }

    private static int themeResourceFor(Context ctx) {
        try {
            String value = null;
            if (LauncherPreferences.DEFAULT_PREF != null) {
                value = LauncherPreferences.DEFAULT_PREF.getString("launcherTheme", "mocha");
            }
            if (value == null) {
                value = android.preference.PreferenceManager.getDefaultSharedPreferences(ctx)
                        .getString("launcherTheme", "mocha");
            }
            if ("midnight".equals(value)) return R.style.HybridLauncher_Midnight;
            if ("ember".equals(value)) return R.style.HybridLauncher_Ember;
        } catch (Throwable ignored) {
        }
        return 0;
    }

    private final SharedPreferences.OnSharedPreferenceChangeListener mThemeChangeListener =
            (prefs, key) -> {
                if ("launcherTheme".equals(key) && !isFinishing()) {
                    recreate();
                }
            };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        LocaleUtils.setLocale(this);
        Tools.setInsetsMode(this, setFullscreen(), shouldIgnoreNotch());
        Tools.getDisplayMetrics(this);
        if (LauncherPreferences.DEFAULT_PREF != null) {
            LauncherPreferences.DEFAULT_PREF.registerOnSharedPreferenceChangeListener(mThemeChangeListener);
        }
    }

    @Override
    protected void onDestroy() {
        if (LauncherPreferences.DEFAULT_PREF != null) {
            LauncherPreferences.DEFAULT_PREF.unregisterOnSharedPreferenceChangeListener(mThemeChangeListener);
        }
        super.onDestroy();
    }

    /** @return Whether the activity should be set as a fullscreen one */
    public boolean setFullscreen(){
        return true;
    }


    @Override
    public void startActivity(Intent i) {
        super.startActivity(i);
    }

    @Override
    protected void onResume() {
        super.onResume();
        Tools.checkStorageInteractive(this);
    }

    @Override
    protected void onPostResume() {
        super.onPostResume();
        Tools.setInsetsMode(this, setFullscreen(), shouldIgnoreNotch());
        Tools.getDisplayMetrics(this);
    }

    @Override
    public void onMultiWindowModeChanged(boolean isInMultiWindowMode) {
        super.onMultiWindowModeChanged(isInMultiWindowMode);
        onMultiWindowModeChangedInner();
    }

    @Override
    public void onMultiWindowModeChanged(boolean isInMultiWindowMode, @NonNull Configuration newConfig) {
        super.onMultiWindowModeChanged(isInMultiWindowMode, newConfig);
        onMultiWindowModeChangedInner();
    }

    private void onMultiWindowModeChangedInner() {
        boolean wantsFullscreen = setFullscreen();
        if(wantsFullscreen) {
            Tools.setInsetsMode(this, true, shouldIgnoreNotch());
        }
    }

    /** @return Whether or not the notch should be ignored */
    protected boolean shouldIgnoreNotch(){
        return PREF_IGNORE_NOTCH;
    }
}
