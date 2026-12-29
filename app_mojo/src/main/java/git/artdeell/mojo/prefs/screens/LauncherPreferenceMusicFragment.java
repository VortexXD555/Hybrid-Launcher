package git.artdeell.mojo.prefs.screens;

import android.os.Bundle;

import androidx.preference.Preference;

import git.artdeell.mojo.R;
import git.artdeell.mojo.Tools;
import git.artdeell.mojo.fragments.MusicPlayerFragment;

public class LauncherPreferenceMusicFragment extends LauncherPreferenceFragment {

    @Override
    public void onCreatePreferences(Bundle b, String str) {
        addPreferencesFromResource(R.xml.pref_music);
        Preference playerPreference = requirePreference("musicPlayerOpen");
        playerPreference.setOnPreferenceClickListener(preference -> {
            Tools.swapFragment(getLauncherActivity(), MusicPlayerFragment.class, "MUSIC_PLAYER_TAG", null);
            return true;
        });
    }
}
