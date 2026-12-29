package git.artdeell.mojo.utils;

import android.content.Context;
import android.speech.tts.TextToSpeech;
import android.util.Log;

import java.util.Locale;

import git.artdeell.mojo.prefs.LauncherPreferences;

/**
 * Voice guide: speaks a short label when main home-screen controls are tapped.
 * Controlled by the voiceGuideMode preference (Settings > Miscellaneous >
 * Appearance): "off" (default), "first" (only the first time ever) or
 * "every" (every tap). Mode "first" flips the voiceGuideFirstDone flag after
 * its first spoken label.
 */
public class VoiceGuide {

    private static TextToSpeech sTts;
    private static boolean sInitializing;

    private VoiceGuide() {
    }

    public static void speak(Context context, String text) {
        if (context == null || text == null || text.isEmpty()) return;
        try {
            if (LauncherPreferences.DEFAULT_PREF == null) return;
            String mode = LauncherPreferences.DEFAULT_PREF.getString("voiceGuideMode", "off");
            if (!"first".equals(mode) && !"every".equals(mode)) return;
            if ("first".equals(mode)) {
                if (LauncherPreferences.DEFAULT_PREF.getBoolean("voiceGuideFirstDone", false)) return;
                LauncherPreferences.DEFAULT_PREF.edit()
                        .putBoolean("voiceGuideFirstDone", true).apply();
            }
        } catch (Throwable ignored) {
            return;
        }
        ensureTts(context.getApplicationContext());
        TextToSpeech tts = sTts;
        if (tts != null) {
            try {
                tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, "hybrid_voiceguide");
            } catch (Throwable e) {
                Log.w("VoiceGuide", "speak failed", e);
            }
        }
    }

    private static synchronized void ensureTts(Context appContext) {
        if (sTts != null || sInitializing) return;
        sInitializing = true;
        try {
            sTts = new TextToSpeech(appContext, status -> {
                sInitializing = false;
                if (status != TextToSpeech.SUCCESS || sTts == null) return;
                try {
                    int res = sTts.setLanguage(Locale.US);
                    if (res == TextToSpeech.LANG_MISSING_DATA || res == TextToSpeech.LANG_NOT_SUPPORTED) {
                        res = sTts.setLanguage(Locale.getDefault());
                    }
                    if (res == TextToSpeech.LANG_MISSING_DATA || res == TextToSpeech.LANG_NOT_SUPPORTED) {
                        sTts.setLanguage(Locale.ENGLISH);
                    }
                } catch (Throwable e) {
                    Log.w("VoiceGuide", "language setup failed", e);
                }
            });
        } catch (Throwable e) {
            sInitializing = false;
            sTts = null;
            Log.w("VoiceGuide", "TTS init failed", e);
        }
    }
}
