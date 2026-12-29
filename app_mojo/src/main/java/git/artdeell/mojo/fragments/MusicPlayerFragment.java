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
        String encoded = URLEncoder.encode(query, StandardCharsets.UTF_8.name());
        URL url = new URL("https://saavn.dev/api/search?query=" + encoded + "&limit=20");
        HttpURLConnection connection = (HttpURLConnection) url.openConnection();
        connection.setRequestMethod("GET");
        connection.setRequestProperty("User-Agent",
                "Mozilla/5.0 (Linux; Android 14) HybridLauncher/1.0");
        connection.setConnectTimeout(15000);
        connection.setReadTimeout(15000);
        int status = connection.getResponseCode();
        if (status < 200 || status >= 300) {
            connection.disconnect();
            throw new IllegalStateException("HTTP " + status);
        }
        String body;
        try (InputStream in = connection.getInputStream()) {
            body = readAll(in);
        }
        connection.disconnect();
        return parseSongs(body);
    }

    private static List<Song> parseSongs(String body) throws Exception {
        JSONObject root = new JSONObject(body);
        JSONObject data = root.optJSONObject("data");
        JSONArray results = data != null ? data.optJSONArray("results") : root.optJSONArray("results");
        List<Song> songs = new ArrayList<>();
        if (results == null) return songs;
        for (int i = 0; i < results.length(); i++) {
            JSONObject item = results.optJSONObject(i);
            if (item == null) continue;
            String type = item.optString("type", "song");
            if (!type.isEmpty() && !"song".equals(type)) continue;

            Song song = new Song();
            song.title = item.optString("name", item.optString("title", ""));
            song.url = pickAudioUrl(item.optJSONArray("downloadUrl"));
            if (song.title.isEmpty() || song.url == null || song.url.isEmpty()) continue;
            song.artist = pickArtists(item);
            song.durationSec = item.optInt("duration", 0);
            if (song.durationSec <= 0) {
                JSONObject moreInfo = item.optJSONObject("more_info");
                if (moreInfo != null) song.durationSec = moreInfo.optInt("duration", 0);
            }
            songs.add(song);
        }
        return songs;
    }

    private static String pickAudioUrl(JSONArray downloadUrl) {
        if (downloadUrl == null || downloadUrl.length() == 0) return null;
        String fallback = null;
        for (int i = 0; i < downloadUrl.length(); i++) {
            JSONObject entry = downloadUrl.optJSONObject(i);
            if (entry == null) continue;
            String url = entry.optString("url", entry.optString("link", ""));
            if (url.isEmpty()) continue;
            fallback = url;
            String quality = entry.optString("quality", "");
            if (quality.contains("320")) return url;
        }
        return fallback;
    }

    private static String pickArtists(JSONObject item) {
        JSONObject artists = item.optJSONObject("artists");
        if (artists != null) {
            JSONArray primary = artists.optJSONArray("primary");
            if (primary != null && primary.length() > 0) {
                List<String> names = new ArrayList<>();
                for (int i = 0; i < primary.length(); i++) {
                    JSONObject artist = primary.optJSONObject(i);
                    if (artist != null) {
                        String name = artist.optString("name", "");
                        if (!name.isEmpty()) names.add(name);
                    }
                }
                if (!names.isEmpty()) return TextUtils.join(", ", names);
            }
        }
        JSONObject moreInfo = item.optJSONObject("more_info");
        if (moreInfo != null) {
            String primaryArtists = moreInfo.optString("primary_artists", "");
            if (!primaryArtists.isEmpty()) return primaryArtists.replace(", ", ", ").replace(',', ',');
        }
        return "";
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
