package git.artdeell.mojo.prefs.screens;

import android.net.Uri;
import android.os.Bundle;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.preference.Preference;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;

import git.artdeell.mojo.MojoApplication;
import git.artdeell.mojo.R;
import git.artdeell.mojo.Tools;
import git.artdeell.mojo.utils.WallpaperHelper;

public class LauncherPreferenceAppearanceFragment extends LauncherPreferenceFragment {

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
                        WallpaperHelper.clearCache();
                        Tools.runOnUiThread(() -> Toast.makeText(ctx, "Wallpaper updated", Toast.LENGTH_LONG).show());
                    } catch (Exception e) {
                        Tools.runOnUiThread(() -> Toast.makeText(ctx, "Wallpaper update failed: " + e.getMessage(), Toast.LENGTH_LONG).show());
                    }
                });
            });

    @Override
    public void onCreatePreferences(Bundle b, String str) {
        addPreferencesFromResource(R.xml.pref_appearance);
        Preference wallpaperPreference = requirePreference("wallpaperPicker");
        wallpaperPreference.setOnPreferenceClickListener(preference -> {
            mWallpaperLauncher.launch(new String[]{"image/png", "image/jpeg"});
            return true;
        });
    }
}
