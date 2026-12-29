package git.artdeell.mojo.prefs.screens;

import android.os.Bundle;

import androidx.preference.Preference;

import git.artdeell.mojo.R;
import git.artdeell.mojo.Tools;
import git.artdeell.mojo.utils.DiscordPresence;

public class LauncherPreferenceDiscordFragment extends LauncherPreferenceFragment {

    @Override
    public void onCreatePreferences(Bundle b, String str) {
        addPreferencesFromResource(R.xml.pref_discord);
        Preference presenceToggle = requirePreference("discordPresenceEnabled");
        presenceToggle.setOnPreferenceChangeListener((preference, newValue) -> {
            DiscordPresence.refresh(getContext());
            return true;
        });
        Preference appIdPreference = requirePreference("discordPresenceAppId");
        appIdPreference.setOnPreferenceChangeListener((preference, newValue) -> {
            DiscordPresence.refresh(getContext());
            return true;
        });
        Preference discordPreference = requirePreference("discordLink");
        discordPreference.setOnPreferenceClickListener(preference -> {
            Tools.openURL(getLauncherActivity(), getString(R.string.social_media_invite));
            return true;
        });
    }
}
