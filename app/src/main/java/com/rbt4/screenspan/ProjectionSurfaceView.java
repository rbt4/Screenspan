package com.rbt4.screenspan;

import android.annotation.SuppressLint;
import android.content.Context;
import android.opengl.GLSurfaceView;
import android.view.Surface;

@SuppressLint("ViewConstructor")
public final class ProjectionSurfaceView extends GLSurfaceView {
    public interface SurfaceListener {
        void onVideoSurfaceReady(Surface surface);
    }

    private final ProjectionRenderer renderer;

    public ProjectionSurfaceView(Context context, SurfaceListener listener) {
        super(context);
        setEGLContextClientVersion(2);
        setPreserveEGLContextOnPause(true);
        renderer = new ProjectionRenderer(this, listener);
        setRenderer(renderer);
        setRenderMode(RENDERMODE_WHEN_DIRTY);
        setFocusable(false);
    }

    public ProjectionRenderer renderer() {
        return renderer;
    }
}
