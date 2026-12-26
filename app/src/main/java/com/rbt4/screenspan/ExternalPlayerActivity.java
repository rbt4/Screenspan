package com.rbt4.screenspan;

import android.app.Activity;
import android.net.Uri;
import android.os.Bundle;

public final class ExternalPlayerActivity extends Activity {
    @Override protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Uri uri = IntentUtils.mediaUri(getIntent());
        Class<?> target = DeviceMode.isTelevision(this) ? TvActivity.class : PhoneActivity.class;
        startActivity(IntentUtils.forwardTo(target, this, uri));
        finish();
    }
}
