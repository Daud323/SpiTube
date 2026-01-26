package com.example.spitube;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Intent;
import android.os.Binder;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.support.v4.media.MediaMetadataCompat;
import android.support.v4.media.session.MediaSessionCompat;
import android.support.v4.media.session.PlaybackStateCompat;
import androidx.annotation.Nullable;
import androidx.core.app.NotificationCompat;
import androidx.media.app.NotificationCompat.MediaStyle;
import androidx.media.session.MediaButtonReceiver;
import com.google.android.exoplayer2.ExoPlayer;
import com.google.android.exoplayer2.Player;

public class MediaService extends Service {
    private static final String CHANNEL_ID = "media_playback_channel";
    private static final int NOTIFICATION_ID = 1;

    private ExoPlayer player;
    private MediaSessionCompat mediaSession;
    private Handler updateHandler;
    private Runnable updateRunnable;

    private final IBinder binder = new LocalBinder();

    @Override
    public void onCreate() {
        super.onCreate();

        // Создаем MediaSession
        mediaSession = new MediaSessionCompat(this, "SpiTubeMediaSession");
        mediaSession.setCallback(new MediaSessionCallback());
        mediaSession.setFlags(MediaSessionCompat.FLAG_HANDLES_MEDIA_BUTTONS | MediaSessionCompat.FLAG_HANDLES_TRANSPORT_CONTROLS);

        // Создаем notification channel
        createNotificationChannel();

        // Инициализируем Handler для обновления прогресса
        updateHandler = new Handler(Looper.getMainLooper());
        updateRunnable = new Runnable() {
            @Override
            public void run() {
                updatePlaybackState();
                updateHandler.postDelayed(this, 1000); // Обновлять каждую секунду
            }
        };
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        MediaButtonReceiver.handleIntent(mediaSession, intent);
        return START_STICKY;
    }

    public void setPlayer(ExoPlayer exoPlayer) {
        this.player = exoPlayer;
        if (player != null) {
            player.addListener(new Player.Listener() {
                @Override
                public void onPlaybackStateChanged(int playbackState) {
                    updatePlaybackState();
                }

                @Override
                public void onPlayWhenReadyChanged(boolean playWhenReady, int reason) {
                    updatePlaybackState();
                    if (playWhenReady) {
                        updateHandler.post(updateRunnable);
                    } else {
                        updateHandler.removeCallbacks(updateRunnable);
                    }
                }
            });
            updatePlaybackState();
            if (player.getPlayWhenReady()) {
                updateHandler.post(updateRunnable);
            }
        }
    }

    @Nullable
    @Override
    public IBinder onBind(Intent intent) {
        return binder;
    }

    @Override
    public void onDestroy() {
        if (updateHandler != null) {
            updateHandler.removeCallbacks(updateRunnable);
        }
        mediaSession.release();
        if (player != null) player.release();
        super.onDestroy();
    }

    public MediaSessionCompat getMediaSession() {
        return mediaSession;
    }

    private void createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationChannel channel = new NotificationChannel(CHANNEL_ID, "Media Playback", NotificationManager.IMPORTANCE_LOW);
            channel.setDescription("Controls for media playback");
            NotificationManager manager = getSystemService(NotificationManager.class);
            if (manager != null) {
                manager.createNotificationChannel(channel);
            }
        }
    }

    public void showNotification() {
        Intent intent = new Intent(this, MainActivity.class);
        PendingIntent pendingIntent = PendingIntent.getActivity(this, 0, intent, PendingIntent.FLAG_IMMUTABLE);

        boolean isPlaying = player != null && player.getPlayWhenReady() && player.getPlaybackState() == Player.STATE_READY;
        int playPauseIcon = isPlaying ? android.R.drawable.ic_media_pause : android.R.drawable.ic_media_play;

        NotificationCompat.Builder builder = new NotificationCompat.Builder(this, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_launcher_foreground)
                .setContentTitle("SpiTube")
                .setContentText("Playing video")
                .setContentIntent(pendingIntent)
                .setStyle(new MediaStyle()
                        .setMediaSession(mediaSession.getSessionToken())
                        .setShowActionsInCompactView(0,1,2))
                .addAction(new NotificationCompat.Action(android.R.drawable.ic_media_rew, "Rewind",
                        MediaButtonReceiver.buildMediaButtonPendingIntent(this, PlaybackStateCompat.ACTION_REWIND)))
                .addAction(new NotificationCompat.Action(playPauseIcon, "Play/Pause",
                        MediaButtonReceiver.buildMediaButtonPendingIntent(this, PlaybackStateCompat.ACTION_PLAY_PAUSE)))
                .addAction(new NotificationCompat.Action(android.R.drawable.ic_media_ff, "Fast Forward",
                        MediaButtonReceiver.buildMediaButtonPendingIntent(this, PlaybackStateCompat.ACTION_FAST_FORWARD)))
                .setOngoing(true);

        Notification notification = builder.build();
        startForeground(NOTIFICATION_ID, notification);
    }

    private void updatePlaybackState() {
        if (player == null || mediaSession == null) return;

        int state = player.getPlaybackState();
        boolean isPlaying = player.getPlayWhenReady() && state == Player.STATE_READY;

        PlaybackStateCompat.Builder stateBuilder = new PlaybackStateCompat.Builder()
                .setActions(PlaybackStateCompat.ACTION_PLAY | PlaybackStateCompat.ACTION_PAUSE | PlaybackStateCompat.ACTION_STOP |
                        PlaybackStateCompat.ACTION_FAST_FORWARD | PlaybackStateCompat.ACTION_REWIND | PlaybackStateCompat.ACTION_SEEK_TO)
                .setState(isPlaying ? PlaybackStateCompat.STATE_PLAYING : PlaybackStateCompat.STATE_PAUSED,
                        player.getCurrentPosition(), 1.0f);

        mediaSession.setPlaybackState(stateBuilder.build());

        // Update metadata with duration for progress bar
        MediaMetadataCompat.Builder metadataBuilder = new MediaMetadataCompat.Builder()
                .putLong(MediaMetadataCompat.METADATA_KEY_DURATION, player.getDuration());
        mediaSession.setMetadata(metadataBuilder.build());

        showNotification();
    }

    private class MediaSessionCallback extends MediaSessionCompat.Callback {
        @Override
        public void onPlay() {
            if (player != null) {
                player.setPlayWhenReady(true);
            }
        }

        @Override
        public void onPause() {
            if (player != null) {
                player.setPlayWhenReady(false);
            }
        }

        @Override
        public void onStop() {
            if (player != null) {
                player.setPlayWhenReady(false);
                player.seekTo(0);
            }
            stopForeground(true);
            stopSelf();
        }

        @Override
        public void onFastForward() {
            if (player != null) {
                long newPosition = player.getCurrentPosition() + 10000; // 10 seconds
                player.seekTo(newPosition);
            }
        }

        @Override
        public void onRewind() {
            if (player != null) {
                long newPosition = Math.max(0, player.getCurrentPosition() - 10000); // 10 seconds back, not below 0
                player.seekTo(newPosition);
            }
        }

        @Override
        public void onSeekTo(long pos) {
            if (player != null) {
                player.seekTo(pos);
            }
        }
    }

    public class LocalBinder extends Binder {
        public MediaService getService() {
            return MediaService.this;
        }
    }
}