package git.artdeell.mojo.prefs.screens;

import android.os.Bundle;

import git.artdeell.mojo.R;

public class LauncherPreferenceMemoryFragment extends LauncherPreferenceFragment {

    @Override
    public void onCreatePreferences(Bundle b, String str) {
        addPreferencesFromResource(R.xml.pref_memory);
    }
}
