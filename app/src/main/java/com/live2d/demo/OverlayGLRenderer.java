package com.live2d.demo;

import javax.microedition.khronos.egl.EGLConfig;
import javax.microedition.khronos.opengles.GL10;

/** GLSurfaceView renderer for the system overlay; model load begins after a valid surface exists. */
public final class OverlayGLRenderer extends GLRenderer {
    private final String modelPath;
    private final String modelJson;
    private boolean modelRequestSent;

    public OverlayGLRenderer(String modelPath, String modelJson) {
        this.modelPath = modelPath;
        this.modelJson = modelJson;
    }

    @Override public void onSurfaceCreated(GL10 gl, EGLConfig config) {
        JniBridgeJava.nativeOnStart();
        super.onSurfaceCreated(gl, config);
    }

    @Override public void onSurfaceChanged(GL10 gl, int width, int height) {
        super.onSurfaceChanged(gl, width, height);
        if (!modelRequestSent && width > 0 && height > 0) {
            modelRequestSent = true;
            JniBridgeJava.nativeProjectChangeTo(modelPath, modelJson);
        }
    }
}
