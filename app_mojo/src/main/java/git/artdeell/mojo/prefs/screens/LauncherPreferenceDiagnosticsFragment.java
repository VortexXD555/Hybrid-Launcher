package git.artdeell.mojo.prefs.screens;

import android.os.Bundle;
import android.widget.Toast;

import androidx.preference.Preference;

import java.io.File;

import git.artdeell.mojo.R;
import git.artdeell.mojo.Tools;
import git.artdeell.mojo.instances.Instance;
import git.artdeell.mojo.instances.Instances;
import git.artdeell.mojo.utils.HybridTools;

public class LauncherPreferenceDiagnosticsFragment extends LauncherPreferenceFragment {

    @Override
    public void onCreatePreferences(Bundle b, String str) {
        addPreferencesFromResource(R.xml.pref_diagnostics);
        Preference diagnosticsPreference = requirePreference("diagnosticsLogs");
        diagnosticsPreference.setOnPreferenceClickListener(preference -> {
            try {
                Instance instance = Instances.loadSelectedInstance();
                File gameDir = instance != null ? instance.getGameDirectory() : new File(Tools.DIR_GAME_HOME);
                File logFile = new File(Tools.DIR_GAME_HOME, "latestlog.txt");
                HybridTools.show(getLauncherActivity(), gameDir, logFile);
            } catch (Exception e) {
                Toast.makeText(getLauncherActivity(), "Could not open logs: " + e.getMessage(), Toast.LENGTH_LONG).show();
            }
            return true;
        });
    }
}
