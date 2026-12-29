package git.artdeell.mojo.fragments;

import android.media.MediaPlayer;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.KeyEvent;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ListView;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import git.artdeell.mojo.MojoApplication;
import git.artdeell.mojo.R;
import git.artdeell.mojo.Tools;
import git.artdeell.mojo.utils.WallpaperHelper;

/**
 * In-launcher song search and playback (Settings &gt; Music &gt; Search and
 * play songs). Searches the public JioSaavn catalogue through the saavn.dev
 * API and streams the chosen track with MediaPlayer. Playback is separate
 * from the launcher background-music loop (musicEnabled/musicVolume).
 */
public class MusicPlayerFragment extends Fragment {

    public static final String TAG = "MusicPlayerFragment";

    private static class Song {
        String title;
        String artist;
        int durationSec;
        String url;
    }

    private EditText mSearchInput;
    private Button mSearchButton;
    private ProgressBar mProgress;
    private ListView mResultsList;
    private TextView mNowTitle;
    private Button mPlayPauseButton;
    private Button mStopButton;

    private final List<Song> mSongs = new ArrayList<>();
    private SongAdapter mAdapter;
    private MediaPlayer mPlayer;
    private Song mCurrentSong;
    private boolean mPrepared;

    public MusicPlayerFragment() {
        super(R.layout.fragment_music_player);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        android.graphics.drawable.Drawable frostedBg = WallpaperHelper.getFrostedBackground(requireContext());
        if (frostedBg != null) view.setBackground(frostedBg);

        mSearchInput = view.findViewById(R.id.music_search_input);
        mSearchButton = view.findViewById(R.id.music_search_button);
        mProgress = view.findViewById(R.id.music_progress);
        mResultsList = view.findViewById(R.id.music_results);
        mNowTitle = view.findViewById(R.id.music_now_title);
        mPlayPauseButton = view.findViewById(R.id.music_play_pause_button);
        mStopButton = view.findViewById(R.id.music_stop_button);

        mAdapter = new SongAdapter();
        mResultsList.setAdapter(mAdapter);
        mResultsList.setOnItemClickListener((parent, itemView, position, id) -> {
            if (position >= 0 && position < mSongs.size()) {
                playSong(mSongs.get(position));
            }
        });

        mSearchButton.setOnClickListener(v -> performSearch());
        mSearchInput.setOnEditorActionListener((textView, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_SEARCH
                    || (event != null && event.getKeyCode() == KeyEvent.KEYCODE_ENTER)) {
                performSearch();
                return true;
            }
            return false;
        });

        mPlayPauseButton.setOnClickListener(v -> togglePlayPause());
        mStopButton.setOnClickListener(v -> stopPlayback());
        updatePlayPauseButton();
    }

    // ------------------------------------------------------------- search

    private void performSearch() {
        String query = mSearchInput.getText().toString().trim();
        if (query.isEmpty()) return;
        mProgress.setVisibility(View.VISIBLE);
        mSearchButton.setEnabled(false);
        MojoApplication.sExecutorService.execute(() -> {
            List<Song> results = null;
            try {
                results = searchSongs(query);
            } catch (Exception e) {
                results = null;
            }
            final List<Song> found = results;
            Tools.runOnUiThread(() -> {
                mProgress.setVisibility(View.GONE);
                mSearchButton.setEnabled(true);
                if (found == null) {
                    Toast.makeText(requireContext(), R.string.music_search_failed, Toast.LENGTH_LONG).show();
                    return;
                }
                mSongs.clear();
                mSongs.addAll(found);
                mAdapter.notifyDataSetChanged();
                if (found.isEmpty()) {
                    Toast.makeText(requireContext(), R.string.music_no_results, Toast.LENGTH_LONG).show();
                }
            });
        });
    }

    private static List<Song> searchSongs(String query) throws Exception {
        // Primary: JioSaavn's own search API (full-song URLs when decryptable,
        // 30s previews otherwise). Fallback: iTunes previews (reliable).
        try {
            List<Song> songs = searchJioSaavn(query);
            if (!songs.isEmpty()) return songs;
        } catch (Exception ignored) {
        }
        return searchItunes(query);
    }

    private static List<Song> searchJioSaavn(String query) throws Exception {
        String encoded = URLEncoder.encode(query, StandardCharsets.UTF_8.name());
        URL url = new URL("https://www.jiosaavn.com/api.php?__call=search.getResults&_format=json&q="
                + encoded + "&p=1&n=20");
        String body = httpGet(url);
        JSONObject root = new JSONObject(body);
        JSONArray results = root.optJSONArray("results");
        List<Song> songs = new ArrayList<>();
        if (results == null) return songs;
        for (int i = 0; i < results.length(); i++) {
            JSONObject item = results.optJSONObject(i);
            if (item == null) continue;
            Song song = new Song();
            song.title = item.optString("song", item.optString("title", ""));
            song.artist = item.optString("primary_artists", "");
            song.durationSec = parseIntSafe(item.optString("duration", "0"));
            song.url = decryptSaavnUrl(item.optString("encrypted_media_url", ""));
            if (song.url != null && "true".equals(item.optString("320kbps", ""))
                    && song.url.endsWith("_96.mp4")) {
                song.url = song.url.substring(0, song.url.length() - "_96.mp4".length()) + "_320.mp4";
            }
            if (song.url == null) {
                String preview = item.optString("media_preview_url", "");
                song.url = preview.isEmpty() ? null : preview;
            }
            if (song.title.isEmpty() || song.url == null) continue;
            songs.add(song);
        }
        return songs;
    }

    private static List<Song> searchItunes(String query) throws Exception {
        String encoded = URLEncoder.encode(query, StandardCharsets.UTF_8.name()).replace("+", "%20");
        URL url = new URL("https://itunes.apple.com/search?term=" + encoded + "&media=music&limit=20");
        String body = httpGet(url);
        JSONObject root = new JSONObject(body);
        JSONArray results = root.optJSONArray("results");
        List<Song> songs = new ArrayList<>();
        if (results == null) return songs;
        for (int i = 0; i < results.length(); i++) {
            JSONObject item = results.optJSONObject(i);
            if (item == null) continue;
            Song song = new Song();
            song.title = item.optString("trackName", "");
            song.artist = item.optString("artistName", "");
            song.durationSec = item.optInt("trackTimeMillis", 0) / 1000;
            song.url = item.optString("previewUrl", "");
            if (song.title.isEmpty() || song.url.isEmpty()) continue;
            songs.add(song);
        }
        return songs;
    }

    private static String httpGet(URL url) throws Exception {
        HttpURLConnection connection = (HttpURLConnection) url.openConnection();
        connection.setRequestMethod("GET");
        connection.setRequestProperty("User-Agent",
                "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 HybridLauncher/1.0");
        connection.setConnectTimeout(15000);
        connection.setReadTimeout(15000);
        int status = connection.getResponseCode();
        if (status < 200 || status >= 300) {
            connection.disconnect();
            throw new IllegalStateException("HTTP " + status);
        }
        try (InputStream in = connection.getInputStream()) {
            return readAll(in);
        } finally {
            connection.disconnect();
        }
    }

    /**
     * JioSaavn encrypts media URLs with a repeating 4-char XOR (key below)
     * over the base64 text. Returns the plain http(s) URL, or null when the
     * value does not decrypt to one (caller then falls back to the preview).
     */
    private static String decryptSaavnUrl(String encrypted) {
        if (encrypted == null || encrypted.isEmpty()) return null;
        try {
            String key = "3836313835303933";
            StringBuilder sb = new StringBuilder(encrypted.length());
            for (int i = 0; i < encrypted.length(); i += 4) {
                int end = Math.min(i + 4, encrypted.length());
                for (int j = i; j < end; j++) {
                    sb.append((char) (encrypted.charAt(j) ^ key.charAt(j - i)));
                }
            }
            byte[] decoded = android.util.Base64.decode(sb.toString(), android.util.Base64.DEFAULT);
            String url = new String(decoded, StandardCharsets.UTF_8);
            return url.startsWith("http") ? url : null;
        } catch (Exception e) {
            return null;
        }
    }

    private static int parseIntSafe(String value) {
        try {
            return Integer.parseInt(value.trim());
        } catch (Exception e) {
            return 0;
        }
    }

    private static String readAll(InputStream in) throws Exception {
        ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        byte[] chunk = new byte[8192];
        int read;
        while ((read = in.read(chunk)) != -1) {
            buffer.write(chunk, 0, read);
        }
        return buffer.toString(StandardCharsets.UTF_8.name());
    }

    // ------------------------------------------------------------- playback

    private void playSong(Song song) {
        if (song == null || song.url == null) return;
        try {
            if (mPlayer == null) {
                mPlayer = new MediaPlayer();
            } else {
                mPlayer.reset();
            }
            mPrepared = false;
            mCurrentSong = song;
            mNowTitle.setText(song.title);
            mPlayer.setDataSource(song.url);
            mPlayer.setOnPreparedListener(mp -> {
                mPrepared = true;
                mp.start();
                updatePlayPauseButton();
            });
            mPlayer.setOnErrorListener((mp, what, extra) -> {
                mPrepared = false;
                Toast.makeText(requireContext(), R.string.music_play_failed, Toast.LENGTH_LONG).show();
                try {
                    mp.reset();
                } catch (Exception ignored) {
                }
                updatePlayPauseButton();
                return true;
            });
            mPlayer.setOnCompletionListener(mp -> {
                mPrepared = false;
                updatePlayPauseButton();
            });
            mPlayer.prepareAsync();
            mPlayPauseButton.setText(R.string.music_pause);
        } catch (Exception e) {
            Toast.makeText(requireContext(), R.string.music_play_failed, Toast.LENGTH_LONG).show();
            mPrepared = false;
            updatePlayPauseButton();
        }
    }

    private void togglePlayPause() {
        if (mPlayer == null || mCurrentSong == null) return;
        try {
            if (mPlayer.isPlaying()) {
                mPlayer.pause();
            } else if (mPrepared) {
                mPlayer.start();
            }
        } catch (Exception ignored) {
        }
        updatePlayPauseButton();
    }

    private void stopPlayback() {
        if (mPlayer != null) {
            try {
                mPlayer.stop();
            } catch (Exception ignored) {
            }
            try {
                mPlayer.reset();
            } catch (Exception ignored) {
            }
        }
        mPrepared = false;
        mCurrentSong = null;
        mNowTitle.setText(R.string.music_nothing_playing);
        updatePlayPauseButton();
    }

    private void updatePlayPauseButton() {
        boolean playing = false;
        try {
            playing = mPlayer != null && mPlayer.isPlaying();
        } catch (Exception ignored) {
        }
        mPlayPauseButton.setText(playing ? R.string.music_pause : R.string.music_play);
        mPlayPauseButton.setEnabled(mCurrentSong != null);
    }

    @Override
    public void onDestroyView() {
        if (mPlayer != null) {
            try {
                mPlayer.release();
            } catch (Exception ignored) {
            }
            mPlayer = null;
        }
        mPrepared = false;
        mCurrentSong = null;
        super.onDestroyView();
    }

    // ------------------------------------------------------------- adapter

    private class SongAdapter extends BaseAdapter {
        @Override
        public int getCount() {
            return mSongs.size();
        }

        @Override
        public Song getItem(int position) {
            return mSongs.get(position);
        }

        @Override
        public long getItemId(int position) {
            return position;
        }

        @Override
        public View getView(int position, View convertView, ViewGroup parent) {
            View view = convertView;
            if (view == null) {
                view = LayoutInflater.from(parent.getContext())
                        .inflate(R.layout.item_music_result, parent, false);
            }
            Song song = getItem(position);
            TextView title = view.findViewById(R.id.music_result_title);
            TextView artist = view.findViewById(R.id.music_result_artist);
            TextView duration = view.findViewById(R.id.music_result_duration);
            title.setText(song.title);
            artist.setText(song.artist);
            duration.setText(song.durationSec > 0 ? formatDuration(song.durationSec) : "");
            return view;
        }

        private String formatDuration(int totalSec) {
            int minutes = totalSec / 60;
            int seconds = totalSec % 60;
            return minutes + ":" + (seconds < 10 ? "0" : "") + seconds;
        }
    }
}
