package git.artdeell.mojo.prefs.screens;

import android.Manifest;
import android.app.Activity;
import android.os.Bundle;

import androidx.preference.Preference;

import git.artdeell.mojo.LauncherActivity;
import git.artdeell.mojo.R;

public class LauncherPreferencePrivacyFragment extends LauncherPreferenceFragment {

    @Override
    public void onCreatePreferences(Bundle b, String str) {
        mVisibilityUpdater = this::updateVisibility;
        addPreferencesFromResource(R.xml.pref_privacy);
        setupMicrophoneRequestPreference();
        setupNotificationRequestPreference();
        updateVisibility();
    }

    private void updateVisibility() {
        requirePreference("microphoneAccessRequest").setVisible(!getLauncherActivity().checkForPermissionRationale(33, Manifest.permission.RECORD_AUDIO));
        requirePreference("notification_permission_request").setVisible(!getLauncherActivity().checkForPermission(33, Manifest.permission.POST_NOTIFICATIONS));
    }

    private void setupMicrophoneRequestPreference() {
        Preference micPreference = requirePreference("microphoneAccessRequest");
        Activity activity = getActivity();
        if (activity instanceof LauncherActivity) {
            micPreference.setOnPreferenceClickListener(preference -> {
                ((LauncherActivity) activity).askForPermission(23, Manifest.permission.RECORD_AUDIO);
                return true;
            });
        } else {
            micPreference.setVisible(false);
        }
    }

    private void setupNotificationRequestPreference() {
        Preference notificationPreference = requirePreference("notification_permission_request");
        Activity activity = getActivity();
        if (activity instanceof LauncherActivity) {
            notificationPreference.setOnPreferenceClickListener(preference -> {
                ((LauncherActivity) activity).askForPermission(33, Manifest.permission.POST_NOTIFICATIONS);
                return true;
            });
        } else {
            notificationPreference.setVisible(false);
        }
    }
}
