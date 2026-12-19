package com.asser.launcher;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.media.MediaPlayer;
import android.net.Uri;
import android.os.Bundle;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.MediaController;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;
import android.widget.VideoView;

import com.asser.launcher.lan.RemoteKeyDispatcher;
import com.asser.launcher.util.DiagnosticLogger;
import com.asser.launcher.util.InstallerHelper;

/**
 * Ultra-light built-in video stream player (VideoView + MediaController, zero ExoPlayer bloat).
 */
public final class CastPlayerActivity extends Activity {
    public static final String EXTRA_URL = "extra_url";
    public static final String EXTRA_TITLE = "extra_title";

    private VideoView videoView;
    private ProgressBar spinner;
    private TextView titleView;
    private String currentUrl;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);

        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Color.BLACK);

        videoView = new VideoView(this);
        FrameLayout.LayoutParams vlp = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT,
                Gravity.CENTER
        );
        root.addView(videoView, vlp);

        MediaController controller = new MediaController(this);
        controller.setAnchorView(videoView);
        videoView.setMediaController(controller);

        spinner = new ProgressBar(this);
        FrameLayout.LayoutParams slp = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER
        );
        root.addView(spinner, slp);

        titleView = new TextView(this);
        titleView.setTextColor(Color.WHITE);
        titleView.setBackgroundColor(0x88000000);
        titleView.setPadding(24, 12, 24, 12);
        titleView.setTextSize(16f);
        FrameLayout.LayoutParams tlp = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.TOP | Gravity.LEFT
        );
        tlp.setMargins(20, 20, 20, 20);
        root.addView(titleView, tlp);

        setContentView(root);
        playIntent(getIntent());
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        playIntent(intent);
    }

    private void playIntent(Intent intent) {
        if (intent == null) {
            finish();
            return;
        }
        String url = intent.getStringExtra(EXTRA_URL);
        String title = intent.getStringExtra(EXTRA_TITLE);
        if (url == null || url.trim().isEmpty()) {
            finish();
            return;
        }
        currentUrl = url.trim();
        titleView.setText(title != null && !title.isEmpty() ? title : currentUrl);
        spinner.setVisibility(View.VISIBLE);

        videoView.setOnPreparedListener(new MediaPlayer.OnPreparedListener() {
            @Override
            public void onPrepared(MediaPlayer mp) {
                spinner.setVisibility(View.GONE);
                titleView.postDelayed(new Runnable() {
                    @Override
                    public void run() {
                        titleView.setVisibility(View.GONE);
                    }
                }, 4000L);
                videoView.start();
                DiagnosticLogger.log("CAST", "Playing stream");
            }
        });

        videoView.setOnErrorListener(new MediaPlayer.OnErrorListener() {
            @Override
            public boolean onError(MediaPlayer mp, int what, int extra) {
                spinner.setVisibility(View.GONE);
                DiagnosticLogger.log("CAST", "VideoView error " + what + "/" + extra + ", opening external");
                Toast.makeText(CastPlayerActivity.this, "تعذر التشغيل الداخلي، جاري الفتح خارجياً...", Toast.LENGTH_SHORT).show();
                InstallerHelper.openExternalUrl(CastPlayerActivity.this, currentUrl);
                finish();
                return true;
            }
        });

        videoView.setOnCompletionListener(new MediaPlayer.OnCompletionListener() {
            @Override
            public void onCompletion(MediaPlayer mp) {
                finish();
            }
        });

        try {
            videoView.setVideoURI(Uri.parse(currentUrl));
            videoView.requestFocus();
        } catch (Exception e) {
            DiagnosticLogger.log("CAST", "setVideoURI failed: " + e.getMessage());
            InstallerHelper.openExternalUrl(this, currentUrl);
            finish();
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        RemoteKeyDispatcher.setForegroundActivity(this);
    }

    @Override
    protected void onPause() {
        RemoteKeyDispatcher.clearForegroundActivity(this);
        super.onPause();
    }

    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        if (keyCode == KeyEvent.KEYCODE_DPAD_CENTER || keyCode == KeyEvent.KEYCODE_ENTER || keyCode == KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE) {
            if (videoView.isPlaying()) {
                videoView.pause();
            } else {
                videoView.start();
            }
            return true;
        }
        return super.onKeyDown(keyCode, event);
    }

    @Override
    protected void onDestroy() {
        try {
            videoView.stopPlayback();
        } catch (Exception ignored) {
        }
        super.onDestroy();
    }
}
