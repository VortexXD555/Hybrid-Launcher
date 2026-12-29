package git.artdeell.mojo.prefs.screens;

import android.os.Bundle;

import androidx.preference.Preference;

import git.artdeell.mojo.R;
import git.artdeell.mojo.Tools;
import git.artdeell.mojo.fragments.SelectAuthFragment;

public class LauncherPreferenceAccountsFragment extends LauncherPreferenceFragment {

    @Override
    public void onCreatePreferences(Bundle b, String str) {
        addPreferencesFromResource(R.xml.pref_accounts);
        Preference addAccount = requirePreference("add_account");
        addAccount.setOnPreferenceClickListener(preference -> {
            Tools.swapFragment(getLauncherActivity(), SelectAuthFragment.class, "SELECT_AUTH_TAG", null);
            return true;
        });
    }
}
