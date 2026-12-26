package com.rbt4.screenspan;

import android.content.Intent;
import android.net.Uri;

public final class IntentUtils {
    public static final String EXTRA_MEDIA_URI = "screenspan_media_uri";

    private IntentUtils() {}

    public static Uri mediaUri(Intent intent) {
        if (intent == null) return null;
        Uri data = intent.getData();
        if (data != null) return data;
        Object stream = intent.getParcelableExtra(Intent.EXTRA_STREAM);
        if (stream instanceof Uri) return (Uri) stream;
        String text = intent.getStringExtra(Intent.EXTRA_TEXT);
        if (text != null && !text.trim().isEmpty()) {
            try { return Uri.parse(text.trim()); } catch (Exception ignored) {}
        }
        String explicit = intent.getStringExtra(EXTRA_MEDIA_URI);
        if (explicit != null && !explicit.trim().isEmpty()) {
            try { return Uri.parse(explicit); } catch (Exception ignored) {}
        }
        return null;
    }

    public static Intent forwardTo(Class<?> activity, android.content.Context context, Uri uri) {
        Intent result = new Intent(context, activity);
        result.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        if (uri != null) result.putExtra(EXTRA_MEDIA_URI, uri.toString());
        return result;
    }
}
