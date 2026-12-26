package com.rbt4.screenspan;

import android.app.UiModeManager;
import android.content.Context;
import android.content.res.Configuration;

public final class DeviceMode {
    private DeviceMode() {}

    public static boolean isTelevision(Context context) {
        UiModeManager manager = (UiModeManager) context.getSystemService(Context.UI_MODE_SERVICE);
        return manager != null && manager.getCurrentModeType() == Configuration.UI_MODE_TYPE_TELEVISION;
    }
}
