package com.rbt4.screenspan;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.Arrays;

public final class CalibrationState {
    private static final String PREFS = "screenspan_calibration";
    private static final String KEY_QUAD = "quad";
    private static final String KEY_CALIBRATED = "calibrated";
    private static final String KEY_MODE = "effect_mode";
    private static final String KEY_BRIGHTNESS = "effect_brightness";

    private static final float[] DEFAULT_QUAD = {
            0.22f, 0.18f,
            0.80f, 0.16f,
            0.84f, 0.82f,
            0.18f, 0.85f
    };

    private final SharedPreferences preferences;
    private float[] quad;
    private boolean calibrated;
    private int effectMode;
    private float brightness;

    public CalibrationState(Context context) {
        preferences = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        quad = parseQuad(preferences.getString(KEY_QUAD, null));
        calibrated = preferences.getBoolean(KEY_CALIBRATED, false);
        effectMode = clampMode(preferences.getInt(KEY_MODE, 2));
        brightness = clamp(preferences.getFloat(KEY_BRIGHTNESS, 0.48f), 0.1f, 1.0f);
    }

    public synchronized float[] getQuad() {
        return Arrays.copyOf(quad, quad.length);
    }

    public synchronized boolean isCalibrated() {
        return calibrated;
    }

    public synchronized int getEffectMode() {
        return effectMode;
    }

    public synchronized float getBrightness() {
        return brightness;
    }

    public synchronized void setQuad(float[] value, boolean markCalibrated) {
        validateQuad(value);
        quad = Arrays.copyOf(value, value.length);
        if (markCalibrated) calibrated = true;
        save();
    }

    public synchronized void nudge(int point, float dx, float dy) {
        if (point < 0 || point > 3) return;
        quad[point * 2] = clamp(quad[point * 2] + dx, -0.25f, 1.25f);
        quad[point * 2 + 1] = clamp(quad[point * 2 + 1] + dy, -0.25f, 1.25f);
        calibrated = true;
        save();
    }

    public synchronized void setEffectMode(int mode) {
        effectMode = clampMode(mode);
        save();
    }

    public synchronized void setBrightness(float value) {
        brightness = clamp(value, 0.1f, 1.0f);
        save();
    }

    public synchronized void reset() {
        quad = Arrays.copyOf(DEFAULT_QUAD, DEFAULT_QUAD.length);
        calibrated = false;
        effectMode = 2;
        brightness = 0.48f;
        save();
    }

    public synchronized String toJson(String address, boolean calibrationVisible) {
        try {
            JSONObject object = new JSONObject();
            JSONArray array = new JSONArray();
            for (float v : quad) array.put((double) v);
            object.put("quad", array);
            object.put("calibrated", calibrated);
            object.put("effectMode", effectMode);
            object.put("brightness", brightness);
            object.put("address", address);
            object.put("calibrationVisible", calibrationVisible);
            return object.toString();
        } catch (JSONException impossible) {
            return "{}";
        }
    }

    private void save() {
        try {
            JSONArray array = new JSONArray();
            for (float v : quad) array.put((double) v);
            preferences.edit()
                    .putString(KEY_QUAD, array.toString())
                    .putBoolean(KEY_CALIBRATED, calibrated)
                    .putInt(KEY_MODE, effectMode)
                    .putFloat(KEY_BRIGHTNESS, brightness)
                    .apply();
        } catch (JSONException impossible) {
            // JSONArray only rejects non-finite numbers; calibrated coordinates are finite.
        }
    }

    private static float[] parseQuad(String encoded) {
        if (encoded == null) return Arrays.copyOf(DEFAULT_QUAD, DEFAULT_QUAD.length);
        try {
            JSONArray array = new JSONArray(encoded);
            if (array.length() != 8) return Arrays.copyOf(DEFAULT_QUAD, DEFAULT_QUAD.length);
            float[] result = new float[8];
            for (int i = 0; i < 8; i++) result[i] = (float) array.getDouble(i);
            validateQuad(result);
            return result;
        } catch (Exception ignored) {
            return Arrays.copyOf(DEFAULT_QUAD, DEFAULT_QUAD.length);
        }
    }

    private static void validateQuad(float[] q) {
        if (q == null || q.length != 8) throw new IllegalArgumentException("quad requires 8 values");
        for (float value : q) {
            if (!Float.isFinite(value) || value < -0.5f || value > 1.5f) {
                throw new IllegalArgumentException("invalid quad coordinate");
            }
        }
        Homography.inverseForQuad(q);
    }

    private static int clampMode(int mode) {
        return Math.max(0, Math.min(3, mode));
    }

    private static float clamp(float value, float min, float max) {
        return Math.max(min, Math.min(max, value));
    }
}
