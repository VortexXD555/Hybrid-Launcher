package git.artdeell.mojo.game;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.hardware.display.DisplayManager;
import android.hardware.display.VirtualDisplay;
import android.media.MediaRecorder;
import android.media.projection.MediaProjection;
import android.media.projection.MediaProjectionManager;
import android.os.Build;
import android.os.IBinder;
import android.util.Log;
import android.widget.Toast;

import androidx.annotation.Nullable;
import androidx.core.app.NotificationCompat;

import java.io.File;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

import git.artdeell.mojo.R;
import git.artdeell.mojo.Tools;

/**
 * Foreground service (mediaProjection type) that records the screen to an
 * MP4 file in <game home>/recordings using MediaProjection + MediaRecorder.
 * Started/stopped from GameActivity's in-game drawer menu.
 */
public class ScreenRecordService extends Service {

    public static final String ACTION_START = "git.artdeell.mojo.game.action.RECORD_START";
    public static final String ACTION_STOP = "git.artdeell.mojo.game.action.RECORD_STOP";

    private static final String EXTRA_RESULT_CODE = "resultCode";
    private static final String EXTRA_RESULT_DATA = "resultData";
    private static final String EXTRA_WIDTH = "width";
    private static final String EXTRA_HEIGHT = "height";
    private static final String EXTRA_DPI = "dpi";
    private static final String EXTRA_AUDIO = "withAudio";

    private static final int NOTIFICATION_ID = 4207;
    private static final String CHANNEL_ID = "screen_recording";

    public static volatile boolean isRecording = false;
    public static volatile String currentFilePath = null;

    private MediaProjection mProjection;
    private VirtualDisplay mVirtualDisplay;
    private MediaRecorder mRecorder;

    public static Intent createStartIntent(Context context, int resultCode, Intent resultData,
                                           int width, int height, int dpi, boolean withAudio) {
        Intent intent = new Intent(context, ScreenRecordService.class);
        intent.setAction(ACTION_START);
        intent.putExtra(EXTRA_RESULT_CODE, resultCode);
        intent.putExtra(EXTRA_RESULT_DATA, resultData);
        intent.putExtra(EXTRA_WIDTH, width);
        intent.putExtra(EXTRA_HEIGHT, height);
        intent.putExtra(EXTRA_DPI, dpi);
        intent.putExtra(EXTRA_AUDIO, withAudio);
        return intent;
    }

    public static Intent createStopIntent(Context context) {
        Intent intent = new Intent(context, ScreenRecordService.class);
        intent.setAction(ACTION_STOP);
        return intent;
    }

    @Override
    public void onCreate() {
        super.onCreate();
        NotificationManager manager = getSystemService(NotificationManager.class);
        if (manager != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationChannel channel = new NotificationChannel(
                    CHANNEL_ID, "Screen recording", NotificationManager.IMPORTANCE_LOW);
            channel.setDescription("Shows while the screen is being recorded");
            manager.createNotificationChannel(channel);
        }
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent == null) {
            stopSelf();
            return START_NOT_STICKY;
        }
        String action = intent.getAction();
        if (ACTION_STOP.equals(action)) {
            stopRecording();
            return START_NOT_STICKY;
        }
        if (ACTION_START.equals(action)) {
            startRecording(intent);
            return START_STICKY;
        }
        stopSelf();
        return START_NOT_STICKY;
    }

    private void startRecording(Intent intent) {
        if (isRecording) return;
        int resultCode = intent.getIntExtra(EXTRA_RESULT_CODE, 0);
        Intent resultData = intent.getParcelableExtra(EXTRA_RESULT_DATA);
        int width = intent.getIntExtra(EXTRA_WIDTH, 1280);
        int height = intent.getIntExtra(EXTRA_HEIGHT, 720);
        int dpi = intent.getIntExtra(EXTRA_DPI, 160);
        boolean withAudio = intent.getBooleanExtra(EXTRA_AUDIO, false);
        if (resultData == null) {
            stopSelf();
            return;
        }

        File outputDir = new File(Tools.DIR_GAME_HOME, "recordings");
        if (!outputDir.exists()) outputDir.mkdirs();
        String timestamp = new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(new Date());
        File outputFile = new File(outputDir, "screen_" + timestamp + ".mp4");
        currentFilePath = outputFile.getAbsolutePath();

        MediaProjectionManager projectionManager =
                (MediaProjectionManager) getSystemService(Context.MEDIA_PROJECTION_SERVICE);
        if (projectionManager == null) {
            stopSelf();
            return;
        }

        // Android 14+ refuses getMediaProjection() unless a mediaProjection
        // foreground service is already running, so announce the foreground
        // service FIRST (also satisfies the startForegroundService deadline).
        Notification notification = buildNotification(outputFile.getName());
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(NOTIFICATION_ID, notification,
                        ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION);
            } else {
                startForeground(NOTIFICATION_ID, notification);
            }
        } catch (Exception e) {
            Log.e("ScreenRecordService", "Failed to enter foreground", e);
            stopSelf();
            return;
        }

        try {
            mProjection = projectionManager.getMediaProjection(resultCode, resultData);
            mProjection.registerCallback(new MediaProjection.Callback() {
                @Override
                public void onStop() {
                    stopRecording();
                }
            }, null);
        } catch (Exception e) {
            Log.e("ScreenRecordService", "Failed to get MediaProjection", e);
            cleanupProjection();
            stopForeground(STOP_FOREGROUND_REMOVE);
            stopSelf();
            return;
        }

        try {
            mRecorder = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
                    ? new MediaRecorder(this)
                    : new MediaRecorder();
            mRecorder.setVideoSource(MediaRecorder.VideoSource.SURFACE);
            mRecorder.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4);
            if (withAudio) {
                mRecorder.setAudioSource(MediaRecorder.AudioSource.MIC);
                mRecorder.setAudioEncoder(MediaRecorder.AudioEncoder.AAC);
                mRecorder.setAudioEncodingBitRate(128000);
                mRecorder.setAudioSamplingRate(44100);
            }
            mRecorder.setVideoEncoder(MediaRecorder.VideoEncoder.H264);
            mRecorder.setVideoEncodingBitRate(8_000_000);
            mRecorder.setVideoFrameRate(30);
            mRecorder.setVideoSize(width, height);
            mRecorder.setOutputFile(outputFile.getAbsolutePath());
            mRecorder.prepare();
        } catch (Exception e) {
            Log.e("ScreenRecordService", "Failed to prepare MediaRecorder", e);
            cleanupProjection();
            stopForeground(STOP_FOREGROUND_REMOVE);
            stopSelf();
            return;
        }


        try {
            mVirtualDisplay = mProjection.createVirtualDisplay(
                    "HybridScreenRecord", width, height, dpi,
                    DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
                    mRecorder.getSurface(), null, null);
        } catch (Exception e) {
            Log.e("ScreenRecordService", "Failed to create virtual display", e);
            cleanupRecorder();
            cleanupProjection();
            stopForeground(STOP_FOREGROUND_REMOVE);
            stopSelf();
            return;
        }

        try {
            mRecorder.start();
        } catch (Exception e) {
            Log.e("ScreenRecordService", "Failed to start MediaRecorder", e);
            cleanupDisplay();
            cleanupRecorder();
            cleanupProjection();
            stopForeground(STOP_FOREGROUND_REMOVE);
            stopSelf();
            return;
        }

        isRecording = true;
    }

    private Notification buildNotification(String fileName) {
        Intent launchIntent = getPackageManager().getLaunchIntentForPackage(getPackageName());
        PendingIntent pendingIntent = null;
        if (launchIntent != null) {
            pendingIntent = PendingIntent.getActivity(this, 0, launchIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        }
        return new NotificationCompat.Builder(this, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_px_console)
                .setContentTitle(getString(R.string.record_screen_title))
                .setContentText(getString(R.string.record_screen_recording, fileName))
                .setOngoing(true)
                .setContentIntent(pendingIntent)
                .setPriority(NotificationCompat.PRIORITY_LOW)
                .build();
    }

    private void stopRecording() {
        if (!isRecording && mRecorder == null) {
            stopSelf();
            return;
        }
        String savedPath = currentFilePath;
        cleanupDisplay();
        if (mRecorder != null) {
            try {
                mRecorder.stop();
            } catch (Exception e) {
                Log.w("ScreenRecordService", "MediaRecorder stop failed", e);
            }
            cleanupRecorder();
        }
        cleanupProjection();
        isRecording = false;
        stopForeground(STOP_FOREGROUND_REMOVE);
        stopSelf();
        if (savedPath != null) {
            Toast.makeText(this, getString(R.string.record_screen_saved, savedPath), Toast.LENGTH_LONG).show();
        }
    }

    private void cleanupDisplay() {
        if (mVirtualDisplay != null) {
            try {
                mVirtualDisplay.release();
            } catch (Exception ignored) {
            }
            mVirtualDisplay = null;
        }
    }

    private void cleanupRecorder() {
        if (mRecorder != null) {
            try {
                mRecorder.reset();
            } catch (Exception ignored) {
            }
            try {
                mRecorder.release();
            } catch (Exception ignored) {
            }
            mRecorder = null;
        }
    }

    private void cleanupProjection() {
        if (mProjection != null) {
            try {
                mProjection.stop();
            } catch (Exception ignored) {
            }
            mProjection = null;
        }
    }

    @Override
    public void onDestroy() {
        cleanupDisplay();
        cleanupRecorder();
        cleanupProjection();
        isRecording = false;
        super.onDestroy();
    }

    @Nullable
    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
