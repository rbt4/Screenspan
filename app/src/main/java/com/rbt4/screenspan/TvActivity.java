package com.rbt4.screenspan;

import android.app.Activity;
import android.graphics.Color;
import android.net.Uri;
import android.os.Bundle;
import android.content.SharedPreferences;
import android.util.Base64;

import java.security.SecureRandom;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.Surface;
import android.view.View;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.TextView;

import androidx.media3.common.MediaItem;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.Player;
import androidx.media3.common.VideoSize;
import androidx.media3.exoplayer.ExoPlayer;

public final class TvActivity extends Activity implements ProjectionSurfaceView.SurfaceListener,
        ScreenSpanHttpServer.Controller, NsdLink.Listener {

    public static final int SERVER_PORT = 8765;

    private ProjectionSurfaceView projectionView;
    private ProjectionRenderer renderer;
    private CalibrationState calibration;
    private ScreenSpanHttpServer server;
    private NsdLink nsd;
    private ExoPlayer player;
    private Surface videoSurface;
    private Uri pendingUri;
    private boolean calibrationVisible;
    private TextView status;
    private ScreenSpanUpdater updater;
    private boolean updateAvailable;

    @Override protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        immersive();

        calibration = new CalibrationState(this);
        calibrationVisible = !calibration.isCalibrated();

        FrameLayout root = new FrameLayout(this);
        projectionView = new ProjectionSurfaceView(this, this);
        renderer = projectionView.renderer();
        renderer.setQuad(calibration.getQuad());
        renderer.setEffectMode(calibration.getEffectMode());
        renderer.setBrightness(calibration.getBrightness());
        renderer.setCalibrationVisible(calibrationVisible);
        root.addView(projectionView, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

        status = new TextView(this);
        status.setTextColor(Color.WHITE);
        status.setTextSize(18f);
        status.setGravity(Gravity.CENTER);
        status.setPadding(dp(24), dp(18), dp(24), dp(18));
        status.setBackgroundColor(Color.argb(205, 2, 11, 17));
        FrameLayout.LayoutParams statusParams = new FrameLayout.LayoutParams(dp(640), FrameLayout.LayoutParams.WRAP_CONTENT);
        statusParams.gravity = Gravity.CENTER;
        root.addView(status, statusParams);
        setContentView(root);

        updater = new ScreenSpanUpdater(this, this::onUpdateState);
        updater.check(false);

        player = new ExoPlayer.Builder(this).build();
        player.addListener(new Player.Listener() {
            @Override public void onVideoSizeChanged(VideoSize size) {
                if (size.height > 0) {
                    float aspect = (size.width * size.pixelWidthHeightRatio) / size.height;
                    renderer.setVideoAspect(aspect);
                }
            }

            @Override public void onPlayerError(PlaybackException error) {
                runOnUiThread(() -> showStatus("Playback failed: " + error.getErrorCodeName() +
                        "\nTry a different Stremio source."));
            }

            @Override public void onPlaybackStateChanged(int state) {
                if (state == Player.STATE_READY) runOnUiThread(() -> hideStatusSoon());
                if (state == Player.STATE_BUFFERING) runOnUiThread(() -> showStatus("Buffering…"));
            }
        });

        try {
            String token = controlToken();
            server = new ScreenSpanHttpServer(this, SERVER_PORT, token);
            server.start();
            nsd = new NsdLink(this, this);
            nsd.advertise(SERVER_PORT, token);
            showStatus(calibration.isCalibrated()
                    ? "ScreenSpan ready\nOpen Stremio on your phone and choose ScreenSpan"
                    : "ScreenSpan needs one smart scan\nOpen ScreenSpan on your phone");
        } catch (Exception e) {
            showStatus("ScreenSpan network setup failed: " + e.getMessage());
        }

        Uri uri = IntentUtils.mediaUri(getIntent());
        if (uri != null) play(uri);
    }

    @Override protected void onNewIntent(android.content.Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        Uri uri = IntentUtils.mediaUri(intent);
        if (uri != null) play(uri);
    }

    @Override protected void onResume() {
        super.onResume();
        projectionView.onResume();
        immersive();
        if (updater != null) updater.resumePendingInstall();
    }

    @Override protected void onPause() {
        projectionView.onPause();
        super.onPause();
    }

    @Override protected void onDestroy() {
        if (nsd != null) nsd.close();
        if (server != null) server.stop();
        if (updater != null) updater.close();
        if (player != null) player.release();
        if (renderer != null) renderer.release();
        super.onDestroy();
    }

    @Override public void onVideoSurfaceReady(Surface surface) {
        videoSurface = surface;
        runOnUiThread(() -> {
            player.setVideoSurface(surface);
            startPendingVideo();
        });
    }

    @Override public String stateJson() {
        return calibration.toJson(server == null ? "" : server.address(), calibrationVisible);
    }

    @Override public void apply(float[] quad) {
        runOnUiThread(() -> {
            calibration.setQuad(quad, true);
            renderer.setQuad(quad);
            calibrationVisible = true;
            renderer.setScanVisible(false);
            renderer.setCalibrationVisible(true);
            showStatus("Smart scan applied\nCheck the red outline on the screen, then confirm on your phone");
        });
    }

    @Override public void reset() {
        runOnUiThread(() -> {
            calibration.reset();
            renderer.setQuad(calibration.getQuad());
            renderer.setEffectMode(calibration.getEffectMode());
            renderer.setBrightness(calibration.getBrightness());
            showCalibration(true);
        });
    }

    @Override public void setMode(int mode) {
        runOnUiThread(() -> {
            calibration.setEffectMode(mode);
            renderer.setEffectMode(calibration.getEffectMode());
        });
    }

    @Override public void setBrightness(float brightness) {
        runOnUiThread(() -> {
            calibration.setBrightness(brightness);
            renderer.setBrightness(calibration.getBrightness());
        });
    }

    @Override public void showCalibration(boolean visible) {
        runOnUiThread(() -> {
            calibrationVisible = visible;
            renderer.setScanVisible(false);
            renderer.setCalibrationVisible(visible);
            if (visible) {
                if (player != null) player.pause();
                showStatus("Smart scan mode\nPoint your phone at the complete projection");
            } else {
                status.setVisibility(View.GONE);
                if (player != null && player.getMediaItemCount() > 0) player.play();
            }
        });
    }

    @Override public void startScan() {
        runOnUiThread(() -> {
            if (player != null) player.pause();
            calibrationVisible = false;
            renderer.setCalibrationVisible(false);
            renderer.setScanVisible(true);
            showStatus("Smart scan mode\nPoint your phone at the complete projection");
        });
    }

    @Override public void finishScan() {
        runOnUiThread(() -> {
            renderer.setScanVisible(false);
            calibrationVisible = false;
            renderer.setCalibrationVisible(false);
            status.setVisibility(View.GONE);
            if (player != null && player.getMediaItemCount() > 0) player.play();
        });
    }

    @Override public void play(Uri uri) {
        runOnUiThread(() -> {
            pendingUri = uri;
            showStatus("Movie received from phone\nPreparing playback…");
            startPendingVideo();
        });
    }

    @Override public void startUpdate() {
        runOnUiThread(() -> {
            showStatus("Update requested from phone\nDownloading and verifying…");
            if (updater != null) updater.installLatest();
        });
    }

    private void startPendingVideo() {
        if (pendingUri == null || videoSurface == null || player == null) return;
        Uri uri = pendingUri;
        pendingUri = null;
        player.setMediaItem(MediaItem.fromUri(uri));
        player.prepare();
        if (calibration.isCalibrated()) {
            calibrationVisible = false;
            renderer.setCalibrationVisible(false);
            player.play();
        } else {
            calibrationVisible = true;
            renderer.setCalibrationVisible(true);
            player.pause();
            showStatus("Movie is ready but the screen is not calibrated\nRun Smart Scan from your phone");
        }
    }

    @Override public boolean onKeyDown(int keyCode, KeyEvent event) {
        switch (keyCode) {
            case KeyEvent.KEYCODE_DPAD_CENTER:
            case KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE:
                if (player.isPlaying()) player.pause(); else player.play();
                return true;
            case KeyEvent.KEYCODE_DPAD_LEFT:
                player.seekTo(Math.max(0L, player.getCurrentPosition() - 30_000L));
                return true;
            case KeyEvent.KEYCODE_DPAD_RIGHT:
                player.seekTo(player.getCurrentPosition() + 30_000L);
                return true;
            case KeyEvent.KEYCODE_DPAD_UP:
                if (updater != null) {
                    if (updateAvailable) updater.installLatest(); else updater.check(true);
                }
                return true;
            case KeyEvent.KEYCODE_DPAD_DOWN:
                int next = (calibration.getEffectMode() + 1) % 4;
                setMode(next);
                showStatus("Effect: " + modeName(next));
                hideStatusSoon();
                return true;
            case KeyEvent.KEYCODE_MENU:
            case KeyEvent.KEYCODE_SETTINGS:
                showCalibration(!calibrationVisible);
                return true;
            default:
                return super.onKeyDown(keyCode, event);
        }
    }

    @Override public void onEndpoint(NsdLink.Endpoint endpoint) {}

    private void onUpdateState(boolean available, String message) {
        updateAvailable = available;
        if (available) showStatus(message + "\nPress UP to update, or use Update both on your phone.");
    }

    private String controlToken() {
        SharedPreferences preferences = getSharedPreferences("screenspan_control", MODE_PRIVATE);
        String existing = preferences.getString("token", null);
        if (existing != null && existing.length() >= 32) return existing;
        byte[] bytes = new byte[32];
        new SecureRandom().nextBytes(bytes);
        String token = Base64.encodeToString(bytes, Base64.URL_SAFE | Base64.NO_WRAP | Base64.NO_PADDING);
        preferences.edit().putString("token", token).apply();
        return token;
    }

    @Override public void onStatus(String text) {
        runOnUiThread(() -> showStatus(text));
    }

    private void showStatus(String text) {
        status.setText(text);
        status.setVisibility(View.VISIBLE);
    }

    private void hideStatusSoon() {
        status.removeCallbacks(hideStatus);
        status.postDelayed(hideStatus, 2200L);
    }

    private final Runnable hideStatus = () -> status.setVisibility(View.GONE);

    private void immersive() {
        getWindow().getDecorView().setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY |
                        View.SYSTEM_UI_FLAG_FULLSCREEN |
                        View.SYSTEM_UI_FLAG_HIDE_NAVIGATION |
                        View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN |
                        View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION |
                        View.SYSTEM_UI_FLAG_LAYOUT_STABLE);
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private static String modeName(int mode) {
        return switch (mode) {
            case 0 -> "Off";
            case 1 -> "Ambient";
            case 3 -> "Panorama";
            default -> "Cinema Extend";
        };
    }
}
