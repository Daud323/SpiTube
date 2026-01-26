package com.example.spitube;

import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import android.view.MotionEvent;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.Toast;
import androidx.appcompat.app.AppCompatActivity;
import com.google.android.exoplayer2.ExoPlayer;
import com.google.android.exoplayer2.MediaItem;
import com.google.android.exoplayer2.ui.PlayerView;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;
import org.json.JSONObject;
import java.io.File;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.Scanner;
import java.io.FileOutputStream;
import android.Manifest;
import android.content.ComponentName;
import android.content.ServiceConnection;
import android.content.pm.PackageManager;
import android.os.Environment;
import android.os.IBinder;

public class MainActivity extends AppCompatActivity {

    private static final String TAG = "SpiTubeClient";
    private static final String BASE_URL = "http://46.243.1.242:8000/";

    private ExoPlayer player;
    private ProgressBar progressBar;
    private EditText editUrl;
    private Button btnPlay;
    private Button btnSave;
    private LinearLayout bottomPanel;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private Runnable pollTask;
    private static final int STORAGE_PERMISSION_CODE = 1;
    private  String currentTaskId = null;
    private String currentVideoUrl = null;
    private long currentPosition = 0;
    private boolean isSaving = false;
    private MediaService mediaService;
    private boolean bound = false;
    private ServiceConnection serviceConnection = new ServiceConnection() {
        @Override
        public void onServiceConnected(ComponentName name, IBinder service) {
            MediaService.LocalBinder binder = (MediaService.LocalBinder) service;
            mediaService = binder.getService();
            mediaService.setPlayer(player);
            bound = true;
        }

        @Override
        public void onServiceDisconnected(ComponentName name) {
            bound = false;
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        PlayerView playerView = findViewById(R.id.playerView);
        progressBar = findViewById(R.id.progressBar);
        editUrl = findViewById(R.id.editUrl);
        btnPlay = findViewById(R.id.btnPlay);
        btnSave = findViewById(R.id.btnSave);
        bottomPanel = findViewById(R.id.bottomPanel);

        player = new ExoPlayer.Builder(this).build();
        playerView.setPlayer(player);

        // Запуск MediaService
        Intent serviceIntent = new Intent(this, MediaService.class);
        startService(serviceIntent);
        bindService(serviceIntent, serviceConnection, BIND_AUTO_CREATE);

        if (savedInstanceState !=null) {
            currentTaskId = savedInstanceState.getString("task_id");
            currentPosition = savedInstanceState.getLong("position");

            if (currentTaskId != null){

                pollStatus(currentTaskId);
                player.seekTo(currentPosition);
            }
        }


        cleanOldVideos();
        playerView.setUseController(true);

        btnPlay.setOnClickListener(v -> {
            String url = editUrl.getText().toString().trim();
            if (!url.isEmpty()) startVideo(url);
        });

        btnSave.setOnClickListener(v -> {
            if (currentVideoUrl != null && currentTaskId != null) {
                saveVideoToClient(currentVideoUrl, currentTaskId);
            } else {
                Toast.makeText(this, "Нет видео для сохранения", Toast.LENGTH_SHORT).show();
            }
        });

        btnSave.setOnTouchListener((v, event) -> {
            switch (event.getAction()) {
                case MotionEvent.ACTION_DOWN:
                    v.setAlpha(0.5f);
                    break;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    v.setAlpha(1.0f);
                    break;
            }
            return false;
        });

        // Автозапуск по "Поделиться"
        Intent intent = getIntent();
        if (Intent.ACTION_SEND.equals(intent.getAction()) && intent.getType() != null) {
            String shared = intent.getStringExtra(Intent.EXTRA_TEXT);
            if (shared != null && shared.contains("http")) {
                editUrl.setText(shared);
                startVideo(shared);
            }
        }

        // Запрос разрешения на хранение
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED) {
            ActivityCompat.requestPermissions(this, new String[]{Manifest.permission.WRITE_EXTERNAL_STORAGE}, STORAGE_PERMISSION_CODE);



        }

        handleSharedIntent(getIntent());
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handleSharedIntent(intent);
    }
    private void startVideo(String videoUrl) {
        progressBar.setVisibility(ProgressBar.VISIBLE);
        player.stop();

        runOnUiThread(() ->  bottomPanel.setVisibility(View.GONE));

        new Thread(() -> {
            int retries = 3;
            for (int i = 0; i < retries; i++) {
                try {
                    String encoded = URLEncoder.encode(videoUrl, StandardCharsets.UTF_8.toString());
                    URL url = new URL(BASE_URL + "download?url=" + encoded);
                    Log.d(TAG, "Attempting to connect to: " + url.toString());
                    HttpURLConnection conn = (HttpURLConnection) url.openConnection();
                    conn.setConnectTimeout(40000);
                    conn.setReadTimeout(45000);

                    int code = conn.getResponseCode();
                    if (code != 200) {
                        showError("Сервер: " + code);
                        return;
                    }

                    String response = readStream(conn.getInputStream());
                    String taskId = new JSONObject(response).getString("task_id");
                    conn.disconnect();

                    if (pollTask != null) {
                        handler.removeCallbacks(pollTask);
                        pollTask = null;
                    }

                    pollStatus(taskId);
                    break;
                } catch (Exception e) {
                    if (i == retries - 1) {
                        Log.e(TAG, "Failed to connect in startVideo after retries", e);
                        showError("Ошибка после ретраев: " + e.getMessage());
                    } else {
                        try {
                            Thread.sleep(5000);
                        } catch (InterruptedException ie) {
                            Thread.currentThread().interrupt();
                            break;
                        }
                    }
                }
            }
        }).start();
    }

    private void pollStatus(String taskId) {
        currentTaskId = taskId;
        final String playUrl = BASE_URL + "play/" + taskId + ".mp4";

        pollTask = new Runnable() {
            @Override
            public void run() {
                new Thread(() -> {
                    try {
                        URL url = new URL(BASE_URL + "status/" + taskId);
                        Log.d(TAG, "Polling status from: " + url.toString());
                        HttpURLConnection conn = (HttpURLConnection) url.openConnection();
                        conn.setConnectTimeout(38000);
                        conn.setReadTimeout(50000);

                        if (conn.getResponseCode() == 200) {
                            String json = readStream(conn.getInputStream());
                            JSONObject obj = new JSONObject(json);
                            String status = obj.optString("status");

                            String finalUrl = obj.optString("play_url", playUrl);
                            if (!"no_file".equals(finalUrl)) {
                                currentVideoUrl = finalUrl;
                                currentTaskId = taskId;
                                runOnUiThread(() -> {
                                    progressBar.setVisibility(ProgressBar.GONE);
                                    player.setMediaItem(MediaItem.fromUri(finalUrl));
                                    player.prepare();
                                    player.setPlayWhenReady(true);
                                    bottomPanel.setVisibility(View.VISIBLE);
                                    editUrl.setVisibility(View.GONE);
                                    btnPlay.setVisibility(View.GONE);
                                    btnSave.setVisibility(View.VISIBLE);
                                });

                                return; // видео пошло — выходим из опроса
                            }
                        }
                        conn.disconnect();
                        handler.postDelayed(this, 4000);

                    } catch (Exception e) {
                        Log.e(TAG, "Error in pollStatus", e);
                        handler.postDelayed(this, 4000);
                    }
                }).start();
            }
        };
        handler.post(pollTask);
    }

    private void saveVideoToClient(String videoUrl, String taskId) {
        if (isSaving) return;
        new Thread(() -> {
            try {
                isSaving = true;
                URL url = new URL(videoUrl);
                HttpURLConnection conn = (HttpURLConnection) url.openConnection();
                conn.setConnectTimeout(40000);
                conn.setReadTimeout(50000);

                if (conn.getResponseCode() != 200) {
                    return;
                }

                InputStream input = conn.getInputStream();
                File dir = new File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES), "SpiTube");
                if (!dir.exists()) {
                    dir.mkdirs();
                }
                File file = new File(dir, taskId + ".mp4");
                FileOutputStream output = new FileOutputStream(file);

                byte[] buffer = new byte[4096];
                int bytesRead;
                while ((bytesRead = input.read(buffer)) != -1) {
                    output.write(buffer, 0, bytesRead);
                }

                output.close();
                input.close();
                conn.disconnect();
                isSaving = false;

                runOnUiThread(() -> Toast.makeText(this, "Видео сохранено в Movies/SpiTube", Toast.LENGTH_LONG).show());

            } catch (Exception e) {
                isSaving = false;
                runOnUiThread(() -> Toast.makeText(this, "Ошибка сохранения: " + e.getMessage(), Toast.LENGTH_LONG).show());
            }
        }).start();
    }

    private String readStream(InputStream is) {
        if (is == null) return "";
        Scanner scanner = new Scanner(is, StandardCharsets.UTF_8.toString());
        scanner.useDelimiter("\\A");
        String result = scanner.hasNext() ? scanner.next() : "";
        scanner.close();
        return result;
    }

    private void showError(String msg) {
        runOnUiThread(() -> {
            progressBar.setVisibility(ProgressBar.GONE);
            bottomPanel.setVisibility(View.VISIBLE);
            editUrl.setVisibility(View.VISIBLE);
            btnPlay.setVisibility(View.VISIBLE);
            btnSave.setVisibility(View.GONE);
            Toast.makeText(this, msg, Toast.LENGTH_LONG).show();
        });
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == STORAGE_PERMISSION_CODE) {
            if (grantResults.length > 0 && grantResults[0] != PackageManager.PERMISSION_GRANTED) {
//                Toast.makeText(this, "Разрешение на хранение не дано", Toast.LENGTH_LONG).show();
            }
        }
    }

    @Override
    protected void onDestroy() {
        if (player != null) {
            currentPosition = player.getCurrentPosition(); //cохраняем позицию
            player.release();
        }
        if (pollTask != null) handler.removeCallbacks(pollTask);
        if (bound) {
            unbindService(serviceConnection);
            bound = false;
        }
        stopService(new Intent(this, MediaService.class));
        super.onDestroy();
    }


    private void cleanOldVideos() {
        File dir = new File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES), "SpiTube");
        if (!dir.exists()) return;

        File[] files = dir.listFiles();
        if (files == null) return;

        long now = System.currentTimeMillis();
        int maxFiles = 10;  // удаляем, если больше 10 файлов
        long maxAge = 24 * 60 * 60 * 1000;  // 24 часа в миллисекундах

        // Сортируем файлы по дате (старые первыми)
        java.util.Arrays.sort(files, (f1, f2) -> Long.compare(f1.lastModified(), f2.lastModified()));

        for (File file : files) {
            if (files.length > maxFiles || (now - file.lastModified()) > maxAge) {
                if (file.delete()) {
                    Log.d(TAG, "Удалено старое видео: " + file.getName());
                }
            }
        }
    }


    @Override
    public void onSaveInstanceState(Bundle  onState) {
        super.onSaveInstanceState(onState);

        onState.putString("tast_id" , currentTaskId);
        onState.putLong("position" , currentPosition);
    }

    private void handleSharedIntent(Intent intent){
        if (Intent.ACTION_SEND.equals(intent.getAction()) && intent.getType() !=null){
            String sharedText = intent.getStringExtra(Intent.EXTRA_TEXT);
            if (sharedText != null && sharedText.contains("http")){
                editUrl.setText(sharedText);
                startVideo(sharedText);
            }
        }

    }
}