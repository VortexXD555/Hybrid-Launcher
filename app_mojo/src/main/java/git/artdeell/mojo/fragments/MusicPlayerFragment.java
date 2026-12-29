package git.artdeell.mojo.fragments;

import android.media.MediaPlayer;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.media.AudioAttributes;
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
import android.widget.ImageView;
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
import java.util.HashMap;
import java.util.Map;
import java.util.List;

import git.artdeell.mojo.MojoApplication;
import git.artdeell.mojo.R;
import git.artdeell.mojo.Tools;
import git.artdeell.mojo.utils.WallpaperHelper;

/**
 * In-launcher song search and playback (Settings &gt; Music &gt; Search and
 * play songs). Searches the public Deezer catalogue (no login needed),
 * shows the album artwork next to every result and streams the track
 * preview with MediaPlayer. Playback is separate from the launcher
 * background-music loop (musicEnabled/musicVolume). Full songs are not
 * available through any free public API (Spotify included), so playback
 * is the official 30-second preview stream Deezer returns per track.
 */
public class MusicPlayerFragment extends Fragment {

    public static final String TAG = "MusicPlayerFragment";

    private static class Song {
        String title;
        String artist;
        int durationSec;
        String url;
        String artUrl;
        String artBigUrl;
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
    private ImageView mNowArt;
    private MediaPlayer mPlayer;
    private Song mCurrentSong;
    private boolean mPrepared;
    private final List<String> mPlayUrls = new ArrayList<>();
    private int mUrlIndex;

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
        mNowArt = view.findViewById(R.id.music_now_art);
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
        // Primary: Deezer's public catalogue API (no login/key needed):
        // search results with album artwork and a playable preview stream
        // per track. Fallback: iTunes Search API (also artwork + previews).
        try {
            List<Song> songs = searchDeezer(query);
            if (!songs.isEmpty()) return songs;
        } catch (Exception ignored) {
        }
        return searchItunes(query);
    }

    private static List<Song> searchDeezer(String query) throws Exception {
        String encoded = URLEncoder.encode(query, StandardCharsets.UTF_8.name()).replace("+", "%20");
        URL url = new URL("https://api.deezer.com/search?q=" + encoded + "&limit=25");
        String body = httpGet(url);
        JSONObject root = new JSONObject(body);
        JSONArray data = root.optJSONArray("data");
        List<Song> songs = new ArrayList<>();
        if (data == null) return songs;
        for (int i = 0; i < data.length(); i++) {
            JSONObject item = data.optJSONObject(i);
            if (item == null) continue;
            Song song = new Song();
            song.title = item.optString("title", "");
            JSONObject artist = item.optJSONObject("artist");
            song.artist = artist != null ? artist.optString("name", "") : "";
            song.durationSec = item.optInt("duration", 0);
            song.url = item.optString("preview", "");
            JSONObject album = item.optJSONObject("album");
            if (album != null) {
                song.artUrl = album.optString("cover_medium", "");
                song.artBigUrl = album.optString("cover_big", "");
            }
            if (song.title.isEmpty() || song.url.isEmpty()) continue;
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
            String art = item.optString("artworkUrl100", "");
            if (art.contains("100x100bb.jpg")) {
                art = art.replace("100x100bb.jpg", "600x600bb.jpg");
            }
            song.artUrl = art;
            song.artBigUrl = art;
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

    private static byte[] httpGetBytes(URL url) throws Exception {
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
            ByteArrayOutputStream buffer = new ByteArrayOutputStream();
            byte[] chunk = new byte[8192];
            int read;
            while ((read = in.read(chunk)) != -1) {
                buffer.write(chunk, 0, read);
            }
            return buffer.toByteArray();
        } finally {
            connection.disconnect();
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
        if (song == null || song.url == null || song.url.isEmpty()) return;
        mCurrentSong = song;
        mPlayUrls.clear();
        mPlayUrls.add(song.url);
        mUrlIndex = 0;
        mPrepared = false;
        mNowTitle.setText(song.title);
        loadArt(mNowArt, song.artBigUrl != null && !song.artBigUrl.isEmpty() ? song.artBigUrl : song.artUrl, 512);
        startNextUrl();
        mPlayPauseButton.setText(R.string.music_pause);
    }

    /** Tries the current URL; on error moves to the next fallback URL. */
    private void startNextUrl() {
        if (mUrlIndex >= mPlayUrls.size()) {
            mPrepared = false;
            Toast.makeText(requireContext(), R.string.music_play_failed, Toast.LENGTH_LONG).show();
            updatePlayPauseButton();
            return;
        }
        try {
            if (mPlayer == null) {
                mPlayer = new MediaPlayer();
            } else {
                mPlayer.reset();
            }
            mPlayer.setAudioAttributes(new AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build());
            mPlayer.setDataSource(mPlayUrls.get(mUrlIndex));
            mPlayer.setOnPreparedListener(mp -> {
                mPrepared = true;
                mp.start();
                updatePlayPauseButton();
            });
            mPlayer.setOnErrorListener((mp, what, extra) -> {
                mUrlIndex++;
                mPrepared = false;
                try {
                    mp.reset();
                } catch (Exception ignored) {
                }
                startNextUrl();
                return true;
            });
            mPlayer.setOnCompletionListener(mp -> {
                mPrepared = false;
                updatePlayPauseButton();
            });
            mPlayer.prepareAsync();
        } catch (Exception e) {
            mUrlIndex++;
            startNextUrl();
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
        if (mNowArt != null) {
            mNowArt.setTag(null);
            mNowArt.setImageBitmap(null);
        }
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

    // ------------------------------------------------------------- album art

    private static final Map<String, Bitmap> ART_CACHE = new HashMap<>();

    /** Loads artwork into an ImageView off the main thread, with an in-memory cache. */
    private void loadArt(ImageView imageView, String url, int maxPx) {
        if (imageView == null) return;
        imageView.setTag(url);
        if (url == null || url.isEmpty()) {
            imageView.setImageBitmap(null);
            return;
        }
        Bitmap cached;
        synchronized (ART_CACHE) {
            cached = ART_CACHE.get(url);
        }
        if (cached != null) {
            imageView.setImageBitmap(cached);
            return;
        }
        imageView.setImageBitmap(null);
        MojoApplication.sExecutorService.execute(() -> {
            try {
                byte[] bytes = httpGetBytes(new URL(url));
                Bitmap bitmap = decodeSampled(bytes, maxPx);
                if (bitmap == null) return;
                synchronized (ART_CACHE) {
                    if (ART_CACHE.size() > 80) ART_CACHE.clear();
                    ART_CACHE.put(url, bitmap);
                }
                Tools.runOnUiThread(() -> {
                    if (url.equals(imageView.getTag())) {
                        imageView.setImageBitmap(bitmap);
                    }
                });
            } catch (Exception ignored) {
            }
        });
    }

    private static Bitmap decodeSampled(byte[] bytes, int maxPx) {
        BitmapFactory.Options bounds = new BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        BitmapFactory.decodeByteArray(bytes, 0, bytes.length, bounds);
        int sample = 1;
        while (bounds.outWidth / (sample * 2) >= maxPx
                && bounds.outHeight / (sample * 2) >= maxPx) {
            sample *= 2;
        }
        BitmapFactory.Options opts = new BitmapFactory.Options();
        opts.inSampleSize = sample;
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.length, opts);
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
            ImageView art = view.findViewById(R.id.music_result_art);
            loadArt(art, song.artUrl, 200);
            return view;
        }

        private String formatDuration(int totalSec) {
            int minutes = totalSec / 60;
            int seconds = totalSec % 60;
            return minutes + ":" + (seconds < 10 ? "0" : "") + seconds;
        }
    }
}
