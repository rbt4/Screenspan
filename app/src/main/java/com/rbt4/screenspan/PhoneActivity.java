package com.rbt4.screenspan;

import android.app.Activity;
import android.content.Intent;
import android.content.ContentValues;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.PointF;
import android.net.Uri;
import android.os.Bundle;
import android.provider.MediaStore;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.io.InputStream;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class PhoneActivity extends Activity implements NsdLink.Listener {
    private static final int REQUEST_PHOTO = 4001;
    private final ExecutorService worker = Executors.newSingleThreadExecutor();

    private NsdLink nsd;
    private NsdLink.Endpoint tvEndpoint;
    private Uri pendingMediaUri;
    private Uri photoUri;
    private Bitmap scanBitmap;
    private SmartCalibrator.Result scanResult;

    private FrameLayout root;
    private TextView status;
    private Button scanButton;
    private Button stremioButton;
    private Button updateButton;
    private TextView updateStatus;
    private ScreenSpanUpdater updater;

    @Override protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        pendingMediaUri = IntentUtils.mediaUri(getIntent());
        buildMainScreen();
        nsd = new NsdLink(this, this);
        nsd.discover();
        updater = new ScreenSpanUpdater(this, this::onUpdateState);
        updater.check(false);
    }

    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        Uri incoming = IntentUtils.mediaUri(intent);
        if (incoming != null) {
            pendingMediaUri = incoming;
            setStatus("Movie received from Stremio. Connecting to the projector…");
            sendPendingWhenReady();
        }
    }

    @Override protected void onResume() {
        super.onResume();
        if (updater != null) updater.resumePendingInstall();
    }

    @Override protected void onDestroy() {
        if (nsd != null) nsd.close();
        if (updater != null) updater.close();
        cleanupPhoto();
        worker.shutdownNow();
        super.onDestroy();
    }

    private void buildMainScreen() {
        root = new FrameLayout(this);
        root.setBackgroundColor(Color.rgb(5, 16, 24));
        ScrollView scroll = new ScrollView(this);
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(22), dp(28), dp(22), dp(28));
        scroll.addView(content);
        root.addView(scroll, new FrameLayout.LayoutParams(-1, -1));
        setContentView(root);

        TextView title = text("ScreenSpan", 31, Color.WHITE);
        title.setTypeface(null, android.graphics.Typeface.BOLD);
        content.addView(title);
        TextView subtitle = text("Your phone is the remote, camera and Stremio bridge. The Chromecast only plays and maps the picture.", 16, 0xffa8c5d5);
        subtitle.setPadding(0, dp(8), 0, dp(20));
        content.addView(subtitle);

        status = text("Looking for ScreenSpan on your TV…", 18, Color.WHITE);
        status.setPadding(dp(16), dp(16), dp(16), dp(16));
        status.setBackgroundColor(0xff102a38);
        content.addView(status, matchWrap(dp(12)));

        scanButton = button("Smart Scan — point and confirm", v -> beginSmartScan());
        scanButton.setEnabled(false);
        content.addView(scanButton, matchWrap(dp(12)));

        stremioButton = button("Open Stremio", v -> openStremio());
        content.addView(stremioButton, matchWrap(dp(12)));

        updateButton = button("Check for updates", v -> updateBoth());
        content.addView(updateButton, matchWrap(dp(6)));
        updateStatus = text("Updates check automatically", 14, 0xffa8c5d5);
        updateStatus.setPadding(dp(6), 0, dp(6), dp(14));
        content.addView(updateStatus, matchWrap(dp(10)));

        TextView normalFlow = text("NORMAL USE\n1. Leave ScreenSpan open on Chromecast.\n2. Open Stremio on this phone.\n3. Pick a movie and choose ScreenSpan as the external player.\n4. Playback begins on the projector automatically.", 16, 0xffd9edf6);
        normalFlow.setPadding(dp(16), dp(16), dp(16), dp(16));
        normalFlow.setBackgroundColor(0xff0b202b);
        content.addView(normalFlow, matchWrap(dp(18)));

        Button reconnect = button("Find Chromecast again", v -> {
            tvEndpoint = null;
            scanButton.setEnabled(false);
            setStatus("Looking for ScreenSpan TV…");
            if (nsd != null) nsd.restartDiscovery();
        });
        content.addView(reconnect, matchWrap(dp(12)));
    }

    private void beginSmartScan() {
        if (tvEndpoint == null) {
            setStatus("Open ScreenSpan on Chromecast first, then reconnect.");
            return;
        }
        scanButton.setEnabled(false);
        setStatus("Preparing a structured-light calibration pattern…");
        worker.execute(() -> {
            try {
                HttpCommandClient.get(tvEndpoint, "/scan/start");
                runOnUiThread(() -> root.postDelayed(this::launchCamera, 450L));
            } catch (Exception e) {
                runOnUiThread(() -> {
                    scanButton.setEnabled(true);
                    setStatus("Could not start TV scan: " + e.getMessage());
                });
            }
        });
    }

    private void launchCamera() {
        try {
            ContentValues values = new ContentValues();
            values.put(MediaStore.Images.Media.DISPLAY_NAME, "screenspan-calibration-" + System.currentTimeMillis() + ".jpg");
            values.put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg");
            photoUri = getContentResolver().insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values);
            if (photoUri == null) throw new IllegalStateException("Could not create photo destination");
            Intent camera = new Intent(MediaStore.ACTION_IMAGE_CAPTURE);
            camera.putExtra(MediaStore.EXTRA_OUTPUT, photoUri);
            camera.addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION | Intent.FLAG_GRANT_READ_URI_PERMISSION);
            startActivityForResult(camera, REQUEST_PHOTO);
        } catch (Exception e) {
            scanButton.setEnabled(true);
            setStatus("Could not open the camera: " + e.getMessage());
        }
    }

    @Override protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != REQUEST_PHOTO) return;
        if (resultCode != RESULT_OK || photoUri == null) {
            cleanupPhoto();
            scanButton.setEnabled(true);
            setStatus("Scan cancelled. Nothing changed on the TV.");
            return;
        }
        setStatus("Analyzing beam markers, screen edges, perspective and confidence…");
        worker.execute(() -> {
            try (InputStream input = getContentResolver().openInputStream(photoUri)) {
                scanBitmap = BitmapFactory.decodeStream(input);
                scanResult = SmartCalibrator.analyze(scanBitmap);
                runOnUiThread(this::showCalibrationReview);
            } catch (Exception e) {
                runOnUiThread(() -> {
                    scanButton.setEnabled(true);
                    setStatus("Scan analysis failed: " + e.getMessage());
                });
            } finally {
                cleanupPhoto();
            }
        });
    }

    private void showCalibrationReview() {
        root.removeAllViews();
        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setPadding(dp(14), dp(14), dp(14), dp(14));
        root.addView(layout, new FrameLayout.LayoutParams(-1, -1));

        TextView header = text(scanResult.message + "\nConfidence: " + Math.round(scanResult.confidence * 100) + "%", 16, Color.WHITE);
        header.setPadding(dp(10), dp(8), dp(10), dp(10));
        layout.addView(header, new LinearLayout.LayoutParams(-1, -2));

        CalibrationReviewView review = new CalibrationReviewView(this);
        review.setData(scanBitmap, scanResult.markerCenters, scanResult.screenCorners);
        layout.addView(review, new LinearLayout.LayoutParams(-1, 0, 1f));

        TextView directions = text(scanResult.screenFound
                ? "The red outline should follow the physical screen. Drag any red corner that is wrong."
                : "The beam was detected. Tap the four physical screen corners; ScreenSpan calculates the perspective.",
                14, 0xffb7d4e2);
        directions.setPadding(0, dp(8), 0, dp(8));
        layout.addView(directions);

        LinearLayout buttons = new LinearLayout(this);
        buttons.setOrientation(LinearLayout.HORIZONTAL);
        Button clear = button("Clear", v -> review.clearCorners());
        buttons.addView(clear, new LinearLayout.LayoutParams(0, dp(56), 0.8f));
        Button retake = button("Retake", v -> {
            buildMainScreen();
            onEndpoint(tvEndpoint);
            beginSmartScan();
        });
        buttons.addView(retake, new LinearLayout.LayoutParams(0, dp(56), 1f));
        Button apply = button("Use this screen", v -> applyReview(review));
        buttons.addView(apply, new LinearLayout.LayoutParams(0, dp(56), 1.5f));
        layout.addView(buttons, new LinearLayout.LayoutParams(-1, dp(56)));
    }

    private void applyReview(CalibrationReviewView review) {
        PointF[] corners = review.getCorners();
        if (corners == null) {
            toastStatus("Tap all four screen corners first.");
            return;
        }
        worker.execute(() -> {
            try {
                float[] quad = SmartCalibrator.mapManualScreenCorners(corners, scanResult.markerCenters);
                StringBuilder encoded = new StringBuilder();
                for (int i = 0; i < quad.length; i++) {
                    if (i > 0) encoded.append(',');
                    encoded.append(String.format(Locale.US, "%.7f", quad[i]));
                }
                HttpCommandClient.get(tvEndpoint, "/apply?q=" + HttpCommandClient.encode(encoded.toString()));
                HttpCommandClient.get(tvEndpoint, "/scan/finish");
                runOnUiThread(() -> {
                    buildMainScreen();
                    onEndpoint(tvEndpoint);
                    setStatus("Calibration saved. Do not recalibrate unless the projector or screen moves.\nNow open Stremio and choose ScreenSpan.");
                });
            } catch (Exception e) {
                runOnUiThread(() -> toastStatus("Could not apply calibration: " + e.getMessage()));
            }
        });
    }

    private void openStremio() {
        String[] packages = {"com.stremio.one", "com.stremio.two"};
        for (String packageName : packages) {
            Intent launch = getPackageManager().getLaunchIntentForPackage(packageName);
            if (launch != null) {
                startActivity(launch);
                return;
            }
        }
        setStatus("Open Stremio manually. When Android asks for an external player, choose ScreenSpan.");
    }

    private void sendPendingWhenReady() {
        if (pendingMediaUri == null || tvEndpoint == null) return;
        Uri source = pendingMediaUri;
        pendingMediaUri = null;
        setStatus("Sending movie to ScreenSpan TV…");
        if (needsRelay(source)) {
            RelayService.start(this, source);
            waitForRelay(source, 0);
        } else {
            sendPlayCommand(source.toString());
        }
    }

    private void waitForRelay(Uri original, int attempt) {
        String relay = RelayService.currentUrl();
        if (relay != null) {
            sendPlayCommand(relay);
            return;
        }
        if (attempt > 30) {
            pendingMediaUri = original;
            setStatus("Phone relay could not start. Try the movie again or choose a direct HTTP source.");
            return;
        }
        root.postDelayed(() -> waitForRelay(original, attempt + 1), 100L);
    }

    private void sendPlayCommand(String uri) {
        worker.execute(() -> {
            try {
                HttpCommandClient.get(tvEndpoint, "/play?uri=" + HttpCommandClient.encode(uri));
                runOnUiThread(() -> setStatus("Playing on ScreenSpan. You can lock the phone; keep it on the same Wi-Fi."));
            } catch (Exception e) {
                runOnUiThread(() -> setStatus("Could not start playback on TV: " + e.getMessage()));
            }
        });
    }

    private static boolean needsRelay(Uri uri) {
        String scheme = uri.getScheme();
        if (scheme == null) return true;
        if ("content".equalsIgnoreCase(scheme) || "file".equalsIgnoreCase(scheme)) return true;
        String host = uri.getHost();
        return host == null || "localhost".equalsIgnoreCase(host) || "127.0.0.1".equals(host) || "::1".equals(host);
    }

    @Override public void onEndpoint(NsdLink.Endpoint endpoint) {
        runOnUiThread(() -> {
            tvEndpoint = endpoint;
            scanButton.setEnabled(true);
            setStatus("Connected to ScreenSpan TV");
            sendPendingWhenReady();
        });
    }

    private void updateBoth() {
        if (updater == null) return;
        if (!updater.hasUpdate()) {
            updater.check(true);
            return;
        }
        updateButton.setEnabled(false);
        if (tvEndpoint == null) {
            setStatus("Chromecast is not connected, so this will update the phone only. Open ScreenSpan on TV and update it afterward.");
            updater.installLatest();
            return;
        }
        setStatus("Starting the Chromecast update first…");
        worker.execute(() -> {
            String tvResult;
            try {
                HttpCommandClient.get(tvEndpoint, "/update");
                tvResult = "Chromecast update started. Confirm Install on the TV when prompted; the phone update is starting now.";
            } catch (Exception e) {
                tvResult = "Chromecast update did not start (" + e.getMessage() + "). The phone update can still continue.";
            }
            String finalTvResult = tvResult;
            runOnUiThread(() -> {
                setStatus(finalTvResult);
                updater.installLatest();
            });
        });
    }

    private void onUpdateState(boolean available, String message) {
        if (updateStatus != null) updateStatus.setText(message);
        if (updateButton != null) {
            updateButton.setEnabled(true);
            updateButton.setText(available ? "Update phone + Chromecast" : "Check for updates");
        }
    }

    private void cleanupPhoto() {
        Uri uri = photoUri;
        photoUri = null;
        if (uri != null) {
            try { getContentResolver().delete(uri, null, null); } catch (Exception ignored) {}
        }
    }

    @Override public void onStatus(String text) {
        runOnUiThread(() -> setStatus(text));
    }

    private void setStatus(String text) {
        if (status != null) status.setText(text);
    }

    private void toastStatus(String text) {
        android.widget.Toast.makeText(this, text, android.widget.Toast.LENGTH_LONG).show();
    }

    private TextView text(String value, int sizeSp, int color) {
        TextView view = new TextView(this);
        view.setText(value);
        view.setTextSize(sizeSp);
        view.setTextColor(color);
        view.setLineSpacing(0, 1.12f);
        return view;
    }

    private Button button(String label, View.OnClickListener listener) {
        Button button = new Button(this);
        button.setText(label);
        button.setTextSize(15f);
        button.setAllCaps(false);
        button.setOnClickListener(listener);
        return button;
    }

    private LinearLayout.LayoutParams matchWrap(int bottomMargin) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.bottomMargin = bottomMargin;
        return params;
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
