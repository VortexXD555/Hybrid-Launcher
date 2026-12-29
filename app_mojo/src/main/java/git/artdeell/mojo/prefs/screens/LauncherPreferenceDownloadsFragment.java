package git.artdeell.mojo.prefs.screens;

import android.os.Bundle;

import git.artdeell.mojo.R;

public class LauncherPreferenceDownloadsFragment extends LauncherPreferenceFragment {

    @Override
    public void onCreatePreferences(Bundle b, String str) {
        addPreferencesFromResource(R.xml.pref_downloads);
    }
}
