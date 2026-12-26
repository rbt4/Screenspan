package com.rbt4.screenspan;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.IBinder;

public final class RelayService extends Service {
    private static final String CHANNEL = "screenspan_relay";
    private static final int NOTIFICATION_ID = 2202;
    private static final int PORT = 8766;
    private static final String EXTRA_SOURCE = "source";
    private static volatile String currentUrl;
    private StreamRelayServer server;

    public static void start(Context context, Uri source) {
        Intent intent = new Intent(context, RelayService.class);
        intent.putExtra(EXTRA_SOURCE, source.toString());
        context.startForegroundService(intent);
    }

    public static String currentUrl() {
        return currentUrl;
    }

    public static void stop(Context context) {
        context.stopService(new Intent(context, RelayService.class));
    }

    @Override public void onCreate() {
        super.onCreate();
        NotificationManager manager = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        manager.createNotificationChannel(new NotificationChannel(CHANNEL,
                getString(R.string.relay_channel_name), NotificationManager.IMPORTANCE_LOW));
        Notification notification = new Notification.Builder(this, CHANNEL)
                .setSmallIcon(R.drawable.ic_screenspan)
                .setContentTitle(getString(R.string.relay_notification_title))
                .setContentText("Keep the phone on the same Wi-Fi as ScreenSpan")
                .setOngoing(true)
                .build();
        startForeground(NOTIFICATION_ID, notification);
    }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        String source = intent == null ? null : intent.getStringExtra(EXTRA_SOURCE);
        if (source == null) return START_NOT_STICKY;
        try {
            if (server != null) server.stop();
            server = new StreamRelayServer(PORT);
            server.start();
            currentUrl = server.relayUrl(Uri.parse(source));
        } catch (Exception e) {
            currentUrl = null;
            stopSelf();
        }
        return START_STICKY;
    }

    @Override public void onDestroy() {
        currentUrl = null;
        if (server != null) server.stop();
        super.onDestroy();
    }

    @Override public IBinder onBind(Intent intent) {
        return null;
    }
}
