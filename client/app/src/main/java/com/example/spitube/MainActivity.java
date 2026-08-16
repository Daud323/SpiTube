package com.example.spitube;

import android.content.Intent;
import  android.os.*;
import android.util.Log;
import android.view.View;

import android.widget.*;

import androidx.appcompat.app.AppCompatActivity;

import com.google.android.exoplayer2.DefaultLoadControl;
import com.google.android.exoplayer2.ExoPlayer;
import com.google.android.exoplayer2.MediaItem;
import com.google.android.exoplayer2.PlaybackException;
import com.google.android.exoplayer2.Player;
import com.google.android.exoplayer2.ui.PlayerView;
import com.google.android.exoplayer2.upstream.DefaultHttpDataSource;

import org.json.JSONObject;

import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.*;
import android.widget.PopupMenu;
import android.widget.ImageButton;
import com.google.android.exoplayer2.source.DefaultMediaSourceFactory;




public class MainActivity extends AppCompatActivity {

    private static final String TAG = "SpiTube";

    private static final String BASE_URL = "http://109.69.61.232:8000/";

    private ExoPlayer player;
    private PlayerView playerView;
    private ProgressBar progressBar;
    private EditText editUrl;
    private Button btnPlay;
    private Button btnAudioOnly;
    private LinearLayout bottomPanel;
    private TextView statusText;
    private int currentMaxHeight = 480;

    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final ExecutorService executor = Executors.newSingleThreadExecutor();

    private boolean preferAudioOnly = true;
    private Button btnSave;
    private String currentPlayUrl = null;
    private String currentTitle = null;
    private String currentYoutubeUrl = null;


    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        playerView = findViewById(R.id.playerView);
        progressBar = findViewById(R.id.progressBar);
        editUrl = findViewById(R.id.editUrl);
        btnPlay = findViewById(R.id.btnPlay);
        bottomPanel = findViewById(R.id.bottomPanel);
//        statusText = findViewById(R.id.statusText);
//


        playerView.setPlayer(player);
        playerView.setUseController(true);



        playerView.post(() -> {
            // Кнопка настроек
            ImageButton btnSettings = playerView.findViewById(R.id.btnSettings);
            if (btnSettings != null) {
                btnSettings.setOnClickListener(v -> showSettingsMenu(v));
            }

            // Кнопка полного экрана
            ImageButton btnFullscreen = playerView.findViewById(R.id.btnFullscreen);
            if (btnFullscreen != null) {
                btnFullscreen.setOnClickListener(v -> toggleFullscreen());
            }
        });
//
//        if (btnMore != null) {
//            btnMore.setOnClickListener(v -> showSettingsMenu(v));
//        }

//        if (btnBack != null) {
//            btnBack.setOnClickListener(v -> {
//                if (player != null && player.isPlaying()) {
//                    moveTaskToBack(true);
//                } else {
//                    finish();
//                }
//            });
//        }




        // Настройки буфера — больше запас данных
        DefaultLoadControl loadControl = new DefaultLoadControl.Builder()
                .setBufferDurationsMs(
                        20000,  // minBufferMs      (минимум 15 сек)
                        60000,  // maxBufferMs      (максимум 50 сек)
                        1500,   // bufferForPlaybackMs
                        4000    // bufferForPlaybackAfterRebufferMs
                )
                .build();

        DefaultHttpDataSource.Factory dataSourceFactory = new DefaultHttpDataSource.Factory()
                .setUserAgent("Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36")
                .setAllowCrossProtocolRedirects(true)
                .setConnectTimeoutMs(15000)
                .setReadTimeoutMs(30000)
                .setDefaultRequestProperties(java.util.Map.of(
                        "Referer", "https://www.youtube.com/",
                        "Origin", "https://www.youtube.com"
                ));

        DefaultMediaSourceFactory mediaSourceFactory = new DefaultMediaSourceFactory(dataSourceFactory);

        player = new ExoPlayer.Builder(this)
                .setMediaSourceFactory(mediaSourceFactory)
                .setLoadControl(loadControl)
                .build();
        player = new ExoPlayer.Builder(this)
                .setMediaSourceFactory(mediaSourceFactory)
                .build();

        playerView.setPlayer(player);
        playerView.setUseController(true);


        player.addListener(new Player.Listener() {
            @Override
            public void onPlaybackStateChanged(int state) {
                if (state == Player.STATE_READY) {
                    hideLoading();
                    setStatus("Играет");
                } else if (state == Player.STATE_BUFFERING) {
                    setStatus("Буферизация...");
                }
            }

            @Override
            public void onPlayerError(PlaybackException error) {
                Log.e(TAG, "Player error", error);
                hideLoading();
                showError("Ошибка воспроизведения: " + error.getMessage());
            }
        });


        btnPlay.setOnClickListener(v -> {
            String url = editUrl.getText().toString().trim();
            if (!url.isEmpty()) {
                startStream(url);
            } else {
                Toast.makeText(this, "Вставь ссылку на YouTube", Toast.LENGTH_SHORT).show();
            }
        });

//        if (btnAudioOnly != null) {
//            btnAudioOnly.setOnClickListener(v -> {
//                preferAudioOnly = !preferAudioOnly;
//                btnAudioOnly.setText(preferAudioOnly ? "Только звук ✓" : "Видео + звук");
//                Toast.makeText(this,
//                        preferAudioOnly ? "Режим: только аудио (лучше для фона)" : "Режим: видео",
//                        Toast.LENGTH_SHORT).show();
//            });
//            btnAudioOnly.setText("Только звук ✓");
//        }

//        btnSave = findViewById(R.id.btnSave);

//        btnSave.setOnClickListener(v -> {
//            if (currentPlayUrl != null) {
//                saveVideoToPhone(currentPlayUrl, currentTitle);
//            } else {
//                Toast.makeText(this, "Сначала запусти видео", Toast.LENGTH_SHORT).show();
//            }
//        });

        // Обработка Share
        handleSharedIntent(getIntent());
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handleSharedIntent(intent);
    }

    private void handleSharedIntent(Intent intent) {
        if (intent == null) return;

        if (Intent.ACTION_SEND.equals(intent.getAction()) && intent.getType() != null) {
            String sharedText = intent.getStringExtra(Intent.EXTRA_TEXT);
            if (sharedText != null && sharedText.contains("http")) {
                String url = extractUrl(sharedText);
                editUrl.setText(url);
                startStream(url);
                currentYoutubeUrl = url;
            }
        }
    }

    private String extractUrl(String text) {
        String[] parts = text.split("\\s+");
        for (String part : parts) {
            if (part.startsWith("http://") || part.startsWith("https://")) {
                return part.trim();
            }
        }
        return text.trim();
    }

    private boolean isFullscreen = false;

    private void toggleFullscreen() {
        if (isFullscreen) {
            // Выходим из полноэкранного режима
            setRequestedOrientation(android.content.pm.ActivityInfo.SCREEN_ORIENTATION_PORTRAIT);
            if (bottomPanel != null) bottomPanel.setVisibility(View.VISIBLE);
            isFullscreen = false;
        } else {
            // Входим в полноэкранный режим
            setRequestedOrientation(android.content.pm.ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE);
            if (bottomPanel != null) bottomPanel.setVisibility(View.GONE);
            isFullscreen = true;
        }
    }

    private void showSettingsMenu(View anchor) {
        PopupMenu popup = new PopupMenu(this, anchor);
        popup.getMenu().add(0, 4, 0, "Скорость: 1.0x");
        popup.getMenu().add(0, 5, 0, "Скорость: 1.25x");
        popup.getMenu().add(0, 6, 0, "Скорость: 1.5x");
        popup.getMenu().add(0, 7, 0, "Субтитры: Выкл.");

        popup.setOnMenuItemClickListener(item -> {
            switch (item.getItemId()) {
                case 4:
                    if (player != null) player.setPlaybackSpeed(1.0f);
                    break;
                case 5:
                    if (player != null) player.setPlaybackSpeed(1.25f);
                    break;
                case 6:
                    if (player != null) player.setPlaybackSpeed(1.5f);
                    break;
                case 7:
                    Toast.makeText(this, "Субтитры пока не поддерживаются", Toast.LENGTH_SHORT).show();
                    break;
            }
            return true;
        });
        popup.show();
    }

    private void changeQuality(int height) {
        if (currentMaxHeight == height) return;

        currentMaxHeight = height;
        Toast.makeText(this, "Переключаю на " + height + "p...", Toast.LENGTH_SHORT).show();

        // Берём текущую ссылку из поля ввода
        String url = editUrl.getText().toString().trim();
        if (url.isEmpty() && currentPlayUrl != null) {
            // Можно сохранять оригинальную youtube-ссылку отдельно
            Toast.makeText(this, "Нет ссылки для переключения", Toast.LENGTH_SHORT).show();
            return;
        }

        // Сохраняем текущую позицию
        long position = player != null ? player.getCurrentPosition() : 0;

        // Запускаем заново с новым качеством
        startStreamWithQuality(url, height, position);
    }

    private void startStream(String videoUrl) {
        startStreamWithQuality(videoUrl, currentMaxHeight, 0);
    }

    private void startStreamWithQuality(String videoUrl, int maxHeight, long seekPosition) {
        showLoading("Получаю поток...");
        if (player != null) {
            player.stop();
            player.clearMediaItems();
        }

        executor.execute(() -> {
            try {
                String encoded = URLEncoder.encode(videoUrl, StandardCharsets.UTF_8.name());
                String endpoint = BASE_URL + "stream?url=" + encoded
                        + "&audio_only=" + preferAudioOnly
                        + "&max_height=" + maxHeight;

                Log.d(TAG, "Request: " + endpoint);

                URL url = new URL(endpoint);
                HttpURLConnection conn = (HttpURLConnection) url.openConnection();
                conn.setConnectTimeout(8000);
                conn.setReadTimeout(15000);
                conn.setRequestMethod("GET");

                int code = conn.getResponseCode();
                if (code != 200) {
                    String err = readStream(conn.getErrorStream());
                    showError("Сервер " + code + ": " + err);
                    return;
                }

                String json = readStream(conn.getInputStream());
                conn.disconnect();

                JSONObject obj = new JSONObject(json);
                String playUrl = obj.optString("play_url", null);
                String title = obj.optString("title", "Без названия");

                if (playUrl == null || playUrl.isEmpty()) {
                    showError("Сервер не вернул ссылку на поток");
                    return;
                }

                final String finalPlayUrl = playUrl;
                final String finalTitle = title;
                final long finalSeek = seekPosition;

                mainHandler.post(() -> {
                    playMedia(finalPlayUrl, finalTitle);
                    if (finalSeek > 0 && player != null) {
                        player.seekTo(finalSeek);
                    }
                });

            } catch (Exception e) {
                Log.e(TAG, "startStream failed", e);
                showError("Ошибка: " + e.getMessage());
            }
        });
    }
    private void hideSystemUI() {
        View decorView = getWindow().getDecorView();
        decorView.setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                        | View.SYSTEM_UI_FLAG_FULLSCREEN
                        | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                        | View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                        | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                        | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
        );
    }

    private void showSystemUI() {
        View decorView = getWindow().getDecorView();
        decorView.setSystemUiVisibility(View.SYSTEM_UI_FLAG_VISIBLE);
    }

    private void playMedia(String playUrl, String title) {
        try {
            currentPlayUrl = playUrl;
            currentTitle = title;

            MediaItem mediaItem = MediaItem.fromUri(playUrl);
            player.setMediaItem(mediaItem);
            player.prepare();
            player.setPlayWhenReady(true);

            if (bottomPanel != null) {
                bottomPanel.setVisibility(View.GONE);
            }

//
//            if (btnSave != null) {
//                btnSave.setVisibility(View.VISIBLE);
//            }

            setStatus("▶ " + (title.length() > 40 ? title.substring(0, 40) + "…" : title));
            Toast.makeText(this, "Старт: " + title, Toast.LENGTH_SHORT).show();
            hideSystemUI();

        } catch (Exception e) {
            Log.e(TAG, "playMedia error", e);
            showError("Не удалось начать воспроизведение");
        }
    }

//    private void saveVideoToPhone(String videoUrl, String title) {
//        Toast.makeText(this, "Начинаю сохранение...", Toast.LENGTH_SHORT).show();
//        btnSave.setEnabled(false);
//        btnSave.setText("Сохраняю...");
//
//        executor.execute(() -> {
//            try {
//                URL url = new URL(videoUrl);
//                HttpURLConnection conn = (HttpURLConnection) url.openConnection();
//                conn.setConnectTimeout(15000);
//                conn.setReadTimeout(30000);
//                conn.setRequestProperty("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36");
//
//                if (conn.getResponseCode() != 200) {
//                    throw new Exception("Ошибка сервера: " + conn.getResponseCode());
//                }
//
//                // Создаём папку
//                File dir = new File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES), "SpiTube");
//                if (!dir.exists()) {
//                    dir.mkdirs();
//                }
//
//                // Имя файла
//                String safeTitle = title.replaceAll("[^a-zA-Zа-яА-Я0-9\\s]", "").trim();
//                if (safeTitle.length() > 50) safeTitle = safeTitle.substring(0, 50);
//                if (safeTitle.isEmpty()) safeTitle = "video";
//                String fileName = safeTitle + "_" + System.currentTimeMillis() + ".mp4";
//
//                File file = new File(dir, fileName);
//
//                try (InputStream input = conn.getInputStream();
//                     FileOutputStream output = new FileOutputStream(file)) {
//
//                    byte[] buffer = new byte[8192];
//                    int bytesRead;
//                    while ((bytesRead = input.read(buffer)) != -1) {
//                        output.write(buffer, 0, bytesRead);
//                    }
//                }
//
//                conn.disconnect();
//
//                mainHandler.post(() -> {
//                    btnSave.setEnabled(true);
//                    btnSave.setText("Сохранить");
//                    Toast.makeText(this, "Сохранено в Movies/SpiTube", Toast.LENGTH_LONG).show();
//                });
//
//            } catch (Exception e) {
//                Log.e(TAG, "Ошибка сохранения", e);
//                mainHandler.post(() -> {
//                    btnSave.setEnabled(true);
//                    btnSave.setText("Сохранить");
//                    Toast.makeText(this, "Ошибка сохранения: " + e.getMessage(), Toast.LENGTH_LONG).show();
//                });
//            }
//        });
//    }

    private void showLoading(String msg) {
        mainHandler.post(() -> {
            progressBar.setVisibility(View.VISIBLE);
            if (statusText != null) statusText.setText(msg);
        });
    }

    private void hideLoading() {
        mainHandler.post(() -> progressBar.setVisibility(View.GONE));
    }

    private void setStatus(String msg) {
        mainHandler.post(() -> {
            if (statusText != null) statusText.setText(msg);
        });
    }

    private void showError(String msg) {
        mainHandler.post(() -> {
            progressBar.setVisibility(View.GONE);
            if (statusText != null) statusText.setText("Ошибка");
            Toast.makeText(this, msg, Toast.LENGTH_LONG).show();
            if (bottomPanel != null) bottomPanel.setVisibility(View.VISIBLE);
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
    protected void onStart() {
        super.onStart();
        if (player != null) {
            player.setPlayWhenReady(true);
        }
    }

    @Override
    protected void onStop() {
        // Не останавливаем плеер
        super.onStop();
    }

    @Override
    protected void onDestroy() {
        if (player != null) {
            player.release();
            player = null;
        }
        executor.shutdownNow();
        showSystemUI();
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