package git.artdeell.mojo.utils;

import android.content.Context;
import android.media.AudioAttributes;
import android.media.MediaPlayer;
import android.widget.Toast;

import git.artdeell.mojo.R;

/**
 * App-wide music playback state. The MediaPlayer lives here (not in the
 * music fragment), so a song keeps playing while the user browses other
 * launcher screens; the fragment only renders this state and forwards
 * play/pause/stop taps. Playback also ducks the launcher background
 * music loop and mirrors the track into the Discord presence.
 * All methods are expected on the main thread.
 */
public final class MusicPlaybackManager {

    /** Internal broadcast used by the in-game drawer (game process) to
     *  control playback owned by the launcher process. */
    public static final String ACTION_CONTROL = "git.artdeell.mojo.MUSIC_CONTROL";
    public static final String ACTION_OPEN_PLAYER = "git.artdeell.mojo.MUSIC_OPEN_PLAYER";
    public static final String EXTRA_COMMAND = "music_command";
    public static final String CMD_TOGGLE = "toggle";

    public static class Song {
        public String title;
        public String artist;
        public String url;
        public String artUrl;
        public String artBigUrl;
    }

    public interface Listener {
        void onStateChanged();
    }

    private static final MusicPlaybackManager INSTANCE = new MusicPlaybackManager();

    public static MusicPlaybackManager get() {
        return INSTANCE;
    }

    private Context mAppContext;
    private MediaPlayer mPlayer;
    private Song mCurrent;
    private boolean mPrepared;
    private boolean mPlaying;
    private boolean mRetried;
    private Listener mListener;

    private MusicPlaybackManager() {
    }

    public void setListener(Listener listener) {
        mListener = listener;
    }

    public Song getCurrentSong() {
        return mCurrent;
    }

    public boolean isPlaying() {
        return mPlaying;
    }

    public boolean isPrepared() {
        return mPrepared;
    }

    public void play(Context context, Song song) {
        if (context == null || song == null || song.url == null || song.url.isEmpty()) return;
        mAppContext = context.getApplicationContext();
        mCurrent = song;
        mRetried = false;
        startCurrent();
        notifyChanged();
    }

    public void toggle() {
        if (mCurrent == null) return;
        try {
            if (mPlaying) {
                if (mPlayer != null && mPlayer.isPlaying()) mPlayer.pause();
                mPlaying = false;
                onPaused();
            } else if (mPrepared && mPlayer != null) {
                mPlayer.start();
                mPlaying = true;
                onPlaying();
            } else {
                startCurrent();
            }
        } catch (Exception ignored) {
        }
        notifyChanged();
    }

    public void stop() {
        mPlaying = false;
        mPrepared = false;
        mCurrent = null;
        if (mPlayer != null) {
            try { mPlayer.stop(); } catch (Exception ignored) {
            }
            try { mPlayer.reset(); } catch (Exception ignored) {
            }
        }
        duckBackground(false);
        showLauncherPresence();
        notifyChanged();
    }

    private void startCurrent() {
        if (mCurrent == null || mCurrent.url == null) return;
        try {
            if (mPlayer == null) {
                mPlayer = new MediaPlayer();
            } else {
                mPlayer.reset();
            }
            mPrepared = false;
            mPlaying = false;
            mPlayer.setAudioAttributes(new AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build());
            // Loop the preview so one song plays continuously (e.g. for
            // an hour) instead of stopping when the 30s preview ends.
            mPlayer.setLooping(true);
            mPlayer.setDataSource(mCurrent.url);
            mPlayer.setOnPreparedListener(mp -> {
                mPrepared = true;
                mp.start();
                mPlaying = true;
                onPlaying();
                notifyChanged();
            });
            mPlayer.setOnErrorListener((mp, what, extra) -> {
                mPrepared = false;
                mPlaying = false;
                try { mp.reset(); } catch (Exception ignored) {
                }
                if (!mRetried) {
                    mRetried = true;
                    startCurrent();
                } else {
                    duckBackground(false);
                    showLauncherPresence();
                    if (mAppContext != null) {
                        Toast.makeText(mAppContext, R.string.music_play_failed, Toast.LENGTH_LONG).show();
                    }
                    notifyChanged();
                }
                return true;
            });
            mPlayer.setOnCompletionListener(mp -> {
                mPrepared = false;
                mPlaying = false;
                mCurrent = null;
                duckBackground(false);
                showLauncherPresence();
                notifyChanged();
            });
            mPlayer.prepareAsync();
        } catch (Exception e) {
            if (!mRetried) {
                mRetried = true;
                startCurrent();
            }
        }
    }

    private void onPlaying() {
        duckBackground(true);
        if (mAppContext != null && mCurrent != null) {
            DiscordPresence.updateForSong(mAppContext, mCurrent.title, mCurrent.artist);
        }
    }

    private void onPaused() {
        duckBackground(false);
        showLauncherPresence();
    }

    private void duckBackground(boolean ducked) {
        try {
            git.artdeell.mojo.LauncherActivity.setBackgroundMusicDucked(ducked);
        } catch (Throwable ignored) {
        }
    }

    private void showLauncherPresence() {
        if (mAppContext != null) {
            DiscordPresence.updateForLauncher(mAppContext);
        }
    }

    private void notifyChanged() {
        Listener listener = mListener;
        if (listener != null) {
            try {
                listener.onStateChanged();
            } catch (Throwable ignored) {
            }
        }
    }
}
