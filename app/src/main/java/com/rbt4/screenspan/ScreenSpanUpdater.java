package com.rbt4.screenspan;

import android.app.Activity;
import android.app.PendingIntent;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.content.pm.PackageInstaller;
import android.content.pm.PackageManager;
import android.content.pm.Signature;
import android.net.Uri;
import android.os.Build;
import android.provider.Settings;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedInputStream;
import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class ScreenSpanUpdater {
    private static final String RELEASE_API = "https://api.github.com/repos/rbt4/Screenspan/releases/latest";
    private static final int REQUEST_UNKNOWN_SOURCES = 7103;
    private static final long MAX_APK_BYTES = 512L * 1024L * 1024L;
    private static final int MAX_METADATA_BYTES = 1024 * 1024;

    public interface Listener {
        void onUpdateState(boolean available, String message);
    }

    private static final class ReleaseInfo {
        final String versionName;
        final String apkUrl;
        final String shaUrl;

        ReleaseInfo(String versionName, String apkUrl, String shaUrl) {
            this.versionName = versionName;
            this.apkUrl = apkUrl;
            this.shaUrl = shaUrl;
        }
    }

    private final Activity activity;
    private final Listener listener;
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private volatile ReleaseInfo latest;
    private volatile boolean pendingInstall;
    private volatile boolean closed;

    public ScreenSpanUpdater(Activity activity, Listener listener) {
        this.activity = activity;
        this.listener = listener;
    }

    public void check(boolean announceCurrent) {
        post(false, announceCurrent ? "Checking for updates…" : "Updates check automatically");
        worker.execute(() -> {
            try {
                ReleaseInfo release = fetchRelease();
                String current = currentVersionName();
                if (compareVersions(release.versionName, current) > 0) {
                    latest = release;
                    post(true, "ScreenSpan " + release.versionName + " is ready. One Install confirmation is required on each device.");
                } else {
                    latest = null;
                    post(false, announceCurrent ? "ScreenSpan is up to date (" + current + ")." : "Updates check automatically");
                }
            } catch (Exception e) {
                post(false, announceCurrent ? "Update check could not finish: " + readable(e) : "Updates check automatically");
            }
        });
    }

    public void installLatest() {
        if (!activity.getPackageManager().canRequestPackageInstalls()) {
            pendingInstall = true;
            post(true, "Allow ScreenSpan to install updates once, then return here.");
            Intent settings = new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    Uri.parse("package:" + activity.getPackageName()));
            try {
                activity.startActivityForResult(settings, REQUEST_UNKNOWN_SOURCES);
            } catch (ActivityNotFoundException unavailable) {
                activity.startActivityForResult(new Intent(Settings.ACTION_SECURITY_SETTINGS), REQUEST_UNKNOWN_SOURCES);
            }
            return;
        }
        pendingInstall = false;
        post(true, "Downloading and verifying the update…");
        worker.execute(() -> {
            try {
                ReleaseInfo release = latest == null ? fetchRelease() : latest;
                if (compareVersions(release.versionName, currentVersionName()) <= 0) {
                    latest = null;
                    post(false, "ScreenSpan is already up to date.");
                    return;
                }
                File updateDir = new File(activity.getFilesDir(), "updates");
                if (!updateDir.exists() && !updateDir.mkdirs()) throw new IllegalStateException("Could not create update storage");
                String apkName = "ScreenSpan-v" + release.versionName + ".apk";
                File apk = new File(updateDir, apkName);
                String expected = checksumFor(readText(release.shaUrl), apkName);
                download(release.apkUrl, apk);
                String actual = sha256(apk);
                if (!actual.equalsIgnoreCase(expected)) {
                    apk.delete();
                    throw new SecurityException("download checksum did not match");
                }
                verifyPackage(apk);
                installPackage(apk);
                post(true, "Verified. Android will ask you to confirm Install.");
            } catch (Exception e) {
                post(true, "Update stopped safely: " + readable(e));
            }
        });
    }

    public void resumePendingInstall() {
        if (pendingInstall && activity.getPackageManager().canRequestPackageInstalls()) installLatest();
    }

    public boolean hasUpdate() {
        return latest != null;
    }

    public void close() {
        closed = true;
        worker.shutdownNow();
    }

    private ReleaseInfo fetchRelease() throws Exception {
        JSONObject release = new JSONObject(readText(RELEASE_API));
        String tag = release.optString("tag_name", "").trim();
        String version = tag.startsWith("v") ? tag.substring(1) : tag;
        if (version.isEmpty()) throw new IllegalStateException("release version was missing");
        String apkName = "ScreenSpan-v" + version + ".apk";
        String shaName = apkName + ".sha256";
        String apkUrl = null;
        String shaUrl = null;
        JSONArray assets = release.optJSONArray("assets");
        if (assets != null) {
            for (int i = 0; i < assets.length(); i++) {
                JSONObject asset = assets.getJSONObject(i);
                String name = asset.optString("name", "");
                String url = asset.optString("browser_download_url", "");
                if (apkName.equals(name)) apkUrl = url;
                if (shaName.equals(name)) shaUrl = url;
            }
        }
        if (apkUrl == null || shaUrl == null) throw new IllegalStateException("release files were incomplete");
        return new ReleaseInfo(version, apkUrl, shaUrl);
    }

    private String currentVersionName() throws Exception {
        PackageInfo info = activity.getPackageManager().getPackageInfo(activity.getPackageName(), 0);
        return info.versionName == null ? "0" : info.versionName;
    }

    private void verifyPackage(File apk) throws Exception {
        PackageManager manager = activity.getPackageManager();
        int signatureFlags = Build.VERSION.SDK_INT >= 28
                ? PackageManager.GET_SIGNING_CERTIFICATES
                : PackageManager.GET_SIGNATURES;
        PackageInfo archive = manager.getPackageArchiveInfo(apk.getAbsolutePath(), signatureFlags);
        PackageInfo installed = manager.getPackageInfo(activity.getPackageName(), signatureFlags);
        if (archive == null || !activity.getPackageName().equals(archive.packageName)) {
            throw new SecurityException("update belongs to a different app");
        }
        long incoming = Build.VERSION.SDK_INT >= 28 ? archive.getLongVersionCode() : archive.versionCode;
        long current = Build.VERSION.SDK_INT >= 28 ? installed.getLongVersionCode() : installed.versionCode;
        if (incoming <= current) throw new SecurityException("update version is not newer");
        byte[][] installedCerts = certificateDigests(installed);
        byte[][] archiveCerts = certificateDigests(archive);
        if (!sameCertificates(installedCerts, archiveCerts)) {
            throw new SecurityException("update signature does not match ScreenSpan");
        }
    }

    private static byte[][] certificateDigests(PackageInfo info) throws Exception {
        Signature[] signatures;
        if (Build.VERSION.SDK_INT >= 28 && info.signingInfo != null) {
            signatures = info.signingInfo.getApkContentsSigners();
        } else {
            signatures = info.signatures;
        }
        if (signatures == null || signatures.length == 0) throw new SecurityException("signing certificate missing");
        byte[][] results = new byte[signatures.length][];
        for (int i = 0; i < signatures.length; i++) {
            results[i] = MessageDigest.getInstance("SHA-256").digest(signatures[i].toByteArray());
        }
        Arrays.sort(results, ScreenSpanUpdater::compareBytes);
        return results;
    }

    private static int compareBytes(byte[] first, byte[] second) {
        int length = Math.min(first.length, second.length);
        for (int i = 0; i < length; i++) {
            int comparison = Integer.compare(first[i] & 0xff, second[i] & 0xff);
            if (comparison != 0) return comparison;
        }
        return Integer.compare(first.length, second.length);
    }

    private static boolean sameCertificates(byte[][] first, byte[][] second) {
        if (first.length != second.length) return false;
        int diff = 0;
        for (int i = 0; i < first.length; i++) {
            if (first[i].length != second[i].length) return false;
            for (int j = 0; j < first[i].length; j++) diff |= first[i][j] ^ second[i][j];
        }
        return diff == 0;
    }

    private void installPackage(File apk) throws Exception {
        PackageInstaller installer = activity.getPackageManager().getPackageInstaller();
        PackageInstaller.SessionParams params = new PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL);
        params.setAppPackageName(activity.getPackageName());
        if (Build.VERSION.SDK_INT >= 31) params.setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_REQUIRED);
        int sessionId = installer.createSession(params);
        try {
            try (PackageInstaller.Session session = installer.openSession(sessionId);
                 InputStream input = new BufferedInputStream(new FileInputStream(apk));
                 OutputStream output = session.openWrite("ScreenSpan.apk", 0, apk.length())) {
                byte[] buffer = new byte[128 * 1024];
                int read;
                while ((read = input.read(buffer)) >= 0) output.write(buffer, 0, read);
                session.fsync(output);
                Intent result = new Intent(activity, UpdateResultReceiver.class)
                        .setAction(UpdateResultReceiver.ACTION_INSTALL_RESULT);
                PendingIntent pending = PendingIntent.getBroadcast(activity, sessionId, result,
                        PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_MUTABLE);
                session.commit(pending.getIntentSender());
            }
        } catch (Exception failure) {
            try { installer.abandonSession(sessionId); } catch (Exception ignored) {}
            throw failure;
        }
    }

    private static void download(String url, File destination) throws Exception {
        HttpURLConnection connection = open(url);
        long expectedLength = connection.getContentLengthLong();
        if (expectedLength > MAX_APK_BYTES) throw new SecurityException("update file was unexpectedly large");
        File partial = new File(destination.getParentFile(), destination.getName() + ".part");
        if (partial.exists()) partial.delete();
        boolean complete = false;
        try (InputStream input = new BufferedInputStream(connection.getInputStream());
             OutputStream output = new FileOutputStream(partial)) {
            byte[] buffer = new byte[128 * 1024];
            long total = 0;
            int read;
            while ((read = input.read(buffer)) >= 0) {
                total += read;
                if (total > MAX_APK_BYTES) throw new SecurityException("update file was unexpectedly large");
                output.write(buffer, 0, read);
            }
            if (expectedLength > 0 && total != expectedLength) throw new IllegalStateException("download was incomplete");
            complete = true;
        } finally {
            connection.disconnect();
            if (!complete) partial.delete();
        }
        if (destination.exists() && !destination.delete()) throw new IllegalStateException("old update file could not be removed");
        if (!partial.renameTo(destination)) throw new IllegalStateException("update file could not be finalized");
    }

    private static String readText(String url) throws Exception {
        HttpURLConnection connection = open(url);
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(connection.getInputStream(), StandardCharsets.UTF_8))) {
            StringBuilder result = new StringBuilder();
            char[] buffer = new char[8192];
            int read;
            while ((read = reader.read(buffer)) >= 0) {
                if (result.length() + read > MAX_METADATA_BYTES) throw new SecurityException("update metadata was unexpectedly large");
                result.append(buffer, 0, read);
            }
            return result.toString();
        } finally {
            connection.disconnect();
        }
    }

    private static HttpURLConnection open(String url) throws Exception {
        URI uri = URI.create(url);
        if (!"https".equalsIgnoreCase(uri.getScheme())) throw new SecurityException("update URL was not HTTPS");
        HttpURLConnection connection = (HttpURLConnection) uri.toURL().openConnection();
        connection.setConnectTimeout(10_000);
        connection.setReadTimeout(45_000);
        connection.setInstanceFollowRedirects(true);
        connection.setRequestProperty("Accept", "application/vnd.github+json");
        connection.setRequestProperty("User-Agent", "ScreenSpan-Android-Updater");
        int code = connection.getResponseCode();
        if (code < 200 || code >= 300) throw new IllegalStateException("update server returned HTTP " + code);
        return connection;
    }

    private static String sha256(File file) throws Exception {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        try (InputStream input = new BufferedInputStream(new FileInputStream(file))) {
            byte[] buffer = new byte[128 * 1024];
            int read;
            while ((read = input.read(buffer)) >= 0) digest.update(buffer, 0, read);
        }
        StringBuilder result = new StringBuilder();
        for (byte value : digest.digest()) result.append(String.format(Locale.US, "%02x", value));
        return result.toString();
    }

    static String checksumFor(String text, String expectedFileName) {
        String trimmed = text == null ? "" : text.trim();
        String[] fields = trimmed.split("\\s+", 2);
        String token = fields.length == 0 ? "" : fields[0];
        if (!token.matches("[0-9a-fA-F]{64}")) throw new SecurityException("release checksum was invalid");
        if (fields.length > 1) {
            String listed = fields[1].trim();
            while (listed.startsWith("*") || listed.startsWith("./")) {
                listed = listed.startsWith("*") ? listed.substring(1) : listed.substring(2);
            }
            int slash = Math.max(listed.lastIndexOf('/'), listed.lastIndexOf('\\'));
            String baseName = slash >= 0 ? listed.substring(slash + 1) : listed;
            if (!baseName.isEmpty() && !expectedFileName.equals(baseName)) {
                throw new SecurityException("release checksum named a different file");
            }
        }
        return token;
    }

    static int compareVersions(String left, String right) {
        String[] a = left.replaceAll("[^0-9.]", "").split("\\.");
        String[] b = right.replaceAll("[^0-9.]", "").split("\\.");
        int length = Math.max(a.length, b.length);
        for (int i = 0; i < length; i++) {
            int av = i < a.length && !a[i].isEmpty() ? Integer.parseInt(a[i]) : 0;
            int bv = i < b.length && !b[i].isEmpty() ? Integer.parseInt(b[i]) : 0;
            if (av != bv) return Integer.compare(av, bv);
        }
        return 0;
    }

    private void post(boolean available, String message) {
        if (closed) return;
        activity.runOnUiThread(() -> {
            if (!closed) listener.onUpdateState(available, message);
        });
    }

    private static String readable(Exception error) {
        String message = error.getMessage();
        return message == null || message.isBlank() ? error.getClass().getSimpleName() : message;
    }
}
