package com.example.spitube;

import android.app.PendingIntent;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.graphics.Bitmap;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.support.v4.media.session.MediaSessionCompat;
import android.util.Log;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.PopupMenu;
import android.widget.ProgressBar;
import android.widget.Toast;

import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;

import com.google.android.exoplayer2.DefaultLoadControl;
import com.google.android.exoplayer2.ExoPlayer;
import com.google.android.exoplayer2.MediaItem;
import com.google.android.exoplayer2.PlaybackException;
import com.google.android.exoplayer2.Player;
import com.google.android.exoplayer2.ext.mediasession.MediaSessionConnector;
import com.google.android.exoplayer2.source.DefaultMediaSourceFactory;
import com.google.android.exoplayer2.ui.PlayerNotificationManager;
import com.google.android.exoplayer2.ui.PlayerView;
import com.google.android.exoplayer2.upstream.DefaultHttpDataSource;

import org.json.JSONObject;

import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.Scanner;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class MainActivity extends AppCompatActivity {


    private static final String TAG = "SpiTube";
    private static final String BASE_URL = "http://109.69.61.232:8000/";

    private ExoPlayer player;
    private PlayerView playerView;
    private ProgressBar progressBar;
    private EditText editUrl;
    private Button btnPlay;
    private LinearLayout bottomPanel;

    private MediaSessionCompat mediaSession;
    private PlayerNotificationManager notificationManager;

    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final ExecutorService executor = Executors.newSingleThreadExecutor();

    private int currentMaxHeight = 480;
    private boolean preferAudioOnly = false;
    private boolean isFullscreen = false;

    private String currentPlayUrl;
    private String currentTitle;
    private String currentYoutubeUrl;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        bindViews();
        setupPlayer();
        initMediaSessionAndNotification();
        setupControllerButtons();
        setupClickListeners();
        handleSharedIntent(getIntent());
    }

    private void bindViews() {
        playerView = findViewById(R.id.playerView);
        progressBar = findViewById(R.id.progressBar);
        editUrl = findViewById(R.id.editUrl);
        btnPlay = findViewById(R.id.btnPlay);
        bottomPanel = findViewById(R.id.bottomPanel);
    }

    private void setupPlayer() {
        DefaultLoadControl loadControl = new DefaultLoadControl.Builder()
                .setBufferDurationsMs(20_000, 60_000, 1_500, 4_000)
                .build();

        DefaultHttpDataSource.Factory dataSourceFactory = new DefaultHttpDataSource.Factory()
                .setUserAgent("Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36")
                .setAllowCrossProtocolRedirects(true)
                .setConnectTimeoutMs(15_000)
                .setReadTimeoutMs(30_000)
                .setDefaultRequestProperties(Map.of(
                        "Referer", "https://www.youtube.com/",
                        "Origin", "https://www.youtube.com"
                ));

        DefaultMediaSourceFactory mediaSourceFactory =
                new DefaultMediaSourceFactory(dataSourceFactory);

        player = new ExoPlayer.Builder(this)
                .setMediaSourceFactory(mediaSourceFactory)
                .setLoadControl(loadControl)
                .build();

        playerView.setPlayer(player);
        playerView.setUseController(true);

        player.addListener(new Player.Listener() {
            @Override
            public void onPlaybackStateChanged(int state) {
                if (state == Player.STATE_READY) {
                    hideLoading();
                } else if (state == Player.STATE_BUFFERING) {
                    // оставляем индикатор по желанию
                }
            }

            @Override
            public void onPlayerError(PlaybackException error) {
                Log.e(TAG, "Player error", error);
                hideLoading();
                showError("Ошибка воспроизведения: " + error.getMessage());
            }
        });
    }

    private void setupControllerButtons() {
        playerView.post(() -> {
            ImageButton btnSettings = playerView.findViewById(R.id.btnSettings);
            if (btnSettings != null) {
                btnSettings.setOnClickListener(this::showSettingsMenu);
            }

            ImageButton btnFullscreen = playerView.findViewById(R.id.btnFullscreen);
            if (btnFullscreen != null) {
                btnFullscreen.setOnClickListener(v -> toggleFullscreen());
            }
        });
    }

    private void setupClickListeners() {
        btnPlay.setOnClickListener(v -> {
            String url = editUrl.getText().toString().trim();
            if (url.isEmpty()) {
                Toast.makeText(this, "Вставь ссылку", Toast.LENGTH_SHORT).show();
                return;
            }
            currentYoutubeUrl = url;
            startStream(url);
        });
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handleSharedIntent(intent);
    }

    private void handleSharedIntent(Intent intent) {
        if (intent == null) return;
        if (!Intent.ACTION_SEND.equals(intent.getAction())) return;
        if (intent.getType() == null) return;

        String sharedText = intent.getStringExtra(Intent.EXTRA_TEXT);
        if (sharedText == null || !sharedText.contains("http")) return;

        String url = extractUrl(sharedText);
        currentYoutubeUrl = url;
        editUrl.setText(url);
        startStream(url);
    }

    private String extractUrl(String text) {
        for (String part : text.split("\\s+")) {
            if (part.startsWith("http://") || part.startsWith("https://")) {
                return part.trim();
            }
        }
        return text.trim();
    }

    private void toggleFullscreen() {
        if (isFullscreen) {
            setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_PORTRAIT);
            if (bottomPanel != null) bottomPanel.setVisibility(View.VISIBLE);
            isFullscreen = false;
        } else {
            setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE);
            if (bottomPanel != null) bottomPanel.setVisibility(View.GONE);
            isFullscreen = true;
        }
    }

    private void showSettingsMenu(View anchor) {
        PopupMenu popup = new PopupMenu(this, anchor);
        popup.getMenu().add(0, 1, 0, "Качество: 480p" + (currentMaxHeight == 480 ? " ✓" : ""));
        popup.getMenu().add(0, 2, 0, "Качество: 360p" + (currentMaxHeight == 360 ? " ✓" : ""));
        popup.getMenu().add(0, 3, 0, "Скорость: 1.0x");
        popup.getMenu().add(0, 4, 0, "Скорость: 1.25x");
        popup.getMenu().add(0, 5, 0, "Скорость: 1.5x");

        popup.setOnMenuItemClickListener(item -> {
            switch (item.getItemId()) {
                case 1:
                    changeQuality(480);
                    break;
                case 2:
                    changeQuality(360);
                    break;
                case 3:
                    if (player != null) player.setPlaybackSpeed(1.0f);
                    break;
                case 4:
                    if (player != null) player.setPlaybackSpeed(1.25f);
                    break;
                case 5:
                    if (player != null) player.setPlaybackSpeed(1.5f);
                    break;
                default:
                    break;
            }
            return true;
        });
        popup.show();
    }

    private void changeQuality(int height) {
        if (currentMaxHeight == height) return;

        currentMaxHeight = height;
        Toast.makeText(this, "Качество " + height + "p...", Toast.LENGTH_SHORT).show();

        String url = currentYoutubeUrl;
        if (url == null || url.isEmpty()) {
            url = editUrl.getText().toString().trim();
        }
        if (url.isEmpty()) {
            Toast.makeText(this, "Нет ссылки для переключения", Toast.LENGTH_SHORT).show();
            return;
        }

        long position = player != null ? player.getCurrentPosition() : 0;
        startStreamWithQuality(url, height, position);
    }

    private void startStream(String videoUrl) {
        startStreamWithQuality(videoUrl, currentMaxHeight, 0);
    }

    private void startStreamWithQuality(String videoUrl, int maxHeight, long seekPosition) {
        showLoading();
        if (player != null) {
            player.stop();
            player.clearMediaItems();
        }

        executor.execute(() -> {
            HttpURLConnection conn = null;
            try {
                String encoded = URLEncoder.encode(videoUrl, StandardCharsets.UTF_8.name());
                String endpoint = BASE_URL + "stream?url=" + encoded
                        + "&audio_only=" + preferAudioOnly
                        + "&max_height=" + maxHeight;

                Log.d(TAG, "Request: " + endpoint);

                conn = (HttpURLConnection) new URL(endpoint).openConnection();
                conn.setConnectTimeout(8_000);
                conn.setReadTimeout(15_000);
                conn.setRequestMethod("GET");

                int code = conn.getResponseCode();
                if (code != 200) {
                    String err = readStream(conn.getErrorStream());
                    showError("Сервер " + code + ": " + err);
                    return;
                }

                String json = readStream(conn.getInputStream());
                JSONObject obj = new JSONObject(json);
                String playUrl = obj.optString("play_url", null);
                String title = obj.optString("title", "Без названия");

                if (playUrl == null || playUrl.isEmpty()) {
                    showError("Сервер не вернул ссылку на поток");
                    return;
                }

                mainHandler.post(() -> {
                    playMedia(playUrl, title);
                    if (seekPosition > 0 && player != null) {
                        player.seekTo(seekPosition);
                    }
                });
            } catch (Exception e) {
                Log.e(TAG, "startStream failed", e);
                showError("Ошибка: " + e.getMessage());
            } finally {
                if (conn != null) conn.disconnect();
            }
        });
    }

    private void initMediaSessionAndNotification() {
        mediaSession = new MediaSessionCompat(this, "SpiTube");
        mediaSession.setActive(true);

        MediaSessionConnector connector = new MediaSessionConnector(mediaSession);
        connector.setPlayer(player);

        notificationManager = new PlayerNotificationManager.Builder(this, 1001, "spitube_channel")
                .setMediaDescriptionAdapter(new PlayerNotificationManager.MediaDescriptionAdapter() {
                    @Override
                    public CharSequence getCurrentContentTitle(Player player) {
                        return currentTitle != null ? currentTitle : "SpiTube";
                    }

                    @Nullable
                    @Override
                    public PendingIntent createCurrentContentIntent(Player player) {
                        Intent intent = new Intent(MainActivity.this, MainActivity.class);
                        return PendingIntent.getActivity(
                                MainActivity.this,
                                0,
                                intent,
                                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE
                        );
                    }

                    @Override
                    public CharSequence getCurrentContentText(Player player) {
                        return "Воспроизведение";
                    }

                    @Nullable
                    @Override
                    public Bitmap getCurrentLargeIcon(
                            Player player,
                            PlayerNotificationManager.BitmapCallback callback
                    ) {
                        return null;
                    }
                })
                .setChannelNameResourceId(R.string.app_name)
                .setChannelDescriptionResourceId(R.string.app_name)
                .build();

        notificationManager.setMediaSessionToken(mediaSession.getSessionToken());
        notificationManager.setUseNextAction(false);
        notificationManager.setUsePreviousAction(false);
        notificationManager.setUseFastForwardAction(true);
        notificationManager.setUseRewindAction(true);
        notificationManager.setPlayer(player);
    }

    private void playMedia(String playUrl, String title) {
        try {
            currentPlayUrl = playUrl;
            currentTitle = title;

            player.setMediaItem(MediaItem.fromUri(playUrl));
            player.prepare();
            player.setPlayWhenReady(true);

            if (bottomPanel != null) {
                bottomPanel.setVisibility(View.GONE);
            }

            Toast.makeText(this, "Старт: " + title, Toast.LENGTH_SHORT).show();
            hideSystemUI();
        } catch (Exception e) {
            Log.e(TAG, "playMedia error", e);
            showError("Не удалось начать воспроизведение");
        }
    }

    private void hideSystemUI() {
        getWindow().getDecorView().setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                        | View.SYSTEM_UI_FLAG_FULLSCREEN
                        | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                        | View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                        | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                        | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
        );
    }

    private void showLoading() {
        mainHandler.post(() -> progressBar.setVisibility(View.VISIBLE));
    }

    private void hideLoading() {
        mainHandler.post(() -> progressBar.setVisibility(View.GONE));
    }

    private void showError(String msg) {
        mainHandler.post(() -> {
            progressBar.setVisibility(View.GONE);
            Toast.makeText(this, msg, Toast.LENGTH_LONG).show();
            if (bottomPanel != null) {
                bottomPanel.setVisibility(View.VISIBLE);
            }
        });
    }

    private String readStream(InputStream is) {
        if (is == null) return "";
        try (Scanner scanner = new Scanner(is, StandardCharsets.UTF_8.name())) {
            scanner.useDelimiter("\\A");
            return scanner.hasNext() ? scanner.next() : "";
        }
    }

    @Override
    protected void onDestroy() {
        if (notificationManager != null) {
            notificationManager.setPlayer(null);
        }
        if (mediaSession != null) {
            mediaSession.release();
        }
        if (player != null) {
            player.release();
            player = null;
        }
        executor.shutdownNow();
        super.onDestroy();
    }

    @Override
    public void onBackPressed() {
        if (player != null && player.isPlaying()) {
            moveTaskToBack(true);
        } else {
            super.onBackPressed();
        }
    }
}
