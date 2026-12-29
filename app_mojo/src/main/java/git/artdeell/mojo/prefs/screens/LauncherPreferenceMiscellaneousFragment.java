package git.artdeell.mojo.prefs.screens;

import android.Manifest;
import android.app.Activity;
import android.net.Uri;
import android.os.Bundle;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AlertDialog;
import androidx.preference.Preference;

import com.kdt.mcgui.ProgressLayout;

import git.artdeell.mojo.R;

import git.artdeell.mojo.LauncherActivity;
import git.artdeell.mojo.MojoApplication;
import git.artdeell.mojo.Tools;
import git.artdeell.mojo.tasks.DataMigrator;

import org.apache.commons.io.FileUtils;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.IOException;

public class LauncherPreferenceMiscellaneousFragment extends LauncherPreferenceFragment {

    private final ActivityResultLauncher<Uri> mMigrateLauncher = registerForActivityResult(
            new ActivityResultContracts.OpenDocumentTree(), (uri) -> {
                if(uri != null) {
                    new AlertDialog.Builder(getLauncherActivity())
                            .setTitle(R.string.migration_progress_warning_title)
                            .setMessage(R.string.migration_progress_warning_summary)
                            .setPositiveButton(android.R.string.ok, (d, w) -> new DataMigrator(getLauncherActivity(), uri).migrateData())
                            .setNegativeButton(android.R.string.cancel, null)
                            .show();
                }
            }
    );

    private final ActivityResultLauncher<String[]> mWallpaperLauncher = registerForActivityResult(
            new ActivityResultContracts.OpenDocument(),
            uri -> {
                if (uri == null) return;
                final android.content.Context ctx = getContext();
                if (ctx == null) return;
                MojoApplication.sExecutorService.execute(() -> {
                    try {
                        String mime = ctx.getContentResolver().getType(uri);
                        boolean png = mime != null && mime.contains("png");
                        File target = new File(Tools.DIR_GAME_HOME, png ? "wallpaper.png" : "wallpaper.jpg");
                        File other = new File(Tools.DIR_GAME_HOME, png ? "wallpaper.jpg" : "wallpaper.png");
                        if (other.exists()) other.delete();
                        try (InputStream in = ctx.getContentResolver().openInputStream(uri);
                             FileOutputStream out = new FileOutputStream(target)) {
                            if (in == null) throw new IOException("Could not open selected image");
                            byte[] buffer = new byte[8192];
                            int read;
                            while ((read = in.read(buffer)) != -1) {
                                out.write(buffer, 0, read);
                            }
                        }
                        git.artdeell.mojo.utils.WallpaperHelper.clearCache();
                        Tools.runOnUiThread(() -> Toast.makeText(ctx, "Wallpaper updated", Toast.LENGTH_LONG).show());
                    } catch (Exception e) {
                        Tools.runOnUiThread(() -> Toast.makeText(ctx, "Wallpaper update failed: " + e.getMessage(), Toast.LENGTH_LONG).show());
                    }
                });
            });

    @Override
    public void onCreatePreferences(Bundle b, String str) {
        mVisibilityUpdater = this::updateVisibility;
        addPreferencesFromResource(R.xml.pref_misc);
        Preference importPreference = requirePreference("runDataMigration");
        importPreference.setOnPreferenceClickListener(preference -> {
            if(!ProgressLayout.ensureNoOngoingTasks(getContext())) return true;
            mMigrateLauncher.launch(null);
            return true;
        });
        setupCacheClearPreference();
        setupMicrophoneRequestPreference();
        setupWallpaperPreference();
        setupDiscordPreference();
        setupDiagnosticsPreference();
        updateVisibility();
    }

    private void updateVisibility(){
        requirePreference("microphoneAccessRequest").setVisible(!getLauncherActivity().checkForPermissionRationale(33, Manifest.permission.RECORD_AUDIO));
        requirePreference("clearMetadataCache").setVisible(new File(Tools.DIR_CACHE, "string_cache").exists());
    }

    @Override
    public void onResume() {
        super.onResume();
    }

    private void setupDiscordPreference() {
        Preference discordPreference = requirePreference("discordLink");
        discordPreference.setOnPreferenceClickListener(preference -> {
            Tools.openURL(getLauncherActivity(), getString(R.string.social_media_invite));
            return true;
        });
    }

    private void setupDiagnosticsPreference() {
        Preference diagnosticsPreference = requirePreference("diagnosticsLogs");
        diagnosticsPreference.setOnPreferenceClickListener(preference -> {
            try {
                git.artdeell.mojo.instances.Instance instance = git.artdeell.mojo.instances.Instances.loadSelectedInstance();
                File gameDir = instance != null ? instance.getGameDirectory() : new File(Tools.DIR_GAME_HOME);
                File logFile = new File(Tools.DIR_GAME_HOME, "latestlog.txt");
                git.artdeell.mojo.utils.HybridTools.show(getLauncherActivity(), gameDir, logFile);
            } catch (Exception e) {
                Toast.makeText(getLauncherActivity(), "Could not open logs: " + e.getMessage(), Toast.LENGTH_LONG).show();
            }
            return true;
        });
    }

    private void setupWallpaperPreference() {
        Preference wallpaperPreference = requirePreference("wallpaperPicker");
        wallpaperPreference.setOnPreferenceClickListener(preference -> {
            mWallpaperLauncher.launch(new String[]{"image/png", "image/jpeg"});
            return true;
        });
    }

    private void setupMicrophoneRequestPreference() {
        Preference mRequestMicrophonePermissionPreference = requirePreference("microphoneAccessRequest");
        Activity activity = getActivity();
        if(activity instanceof LauncherActivity) {
            mRequestMicrophonePermissionPreference.setOnPreferenceClickListener(preference -> {
                ((LauncherActivity) activity).askForPermission(23, Manifest.permission.RECORD_AUDIO);
                return true;
            });
        } else {
            mRequestMicrophonePermissionPreference.setVisible(false);
        }
    }
    private void setupCacheClearPreference() {
        Preference clearPreference = requirePreference("clearMetadataCache");
        clearPreference.setOnPreferenceClickListener(preference -> {
            if(!ProgressLayout.ensureNoOngoingTasks(getContext())) return true;
            MojoApplication.sExecutorService.submit(() -> {
                try {
                    FileUtils.deleteDirectory(new File(Tools.DIR_CACHE, "string_cache"));
                } catch (IOException e) {
                    Tools.showErrorRemote(getLauncherActivity(), R.string.preference_metadata_clear_fail, e);
                    return;
                }
                Tools.runOnUiThread(() -> {
                    Toast.makeText(getLauncherActivity(), R.string.preference_metadata_clear_complete, Toast.LENGTH_LONG).show();
                    updateVisibility();
                });
            });
            return true;
        });
    }
}
