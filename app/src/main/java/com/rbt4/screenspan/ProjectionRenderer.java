package com.rbt4.screenspan;

import android.graphics.SurfaceTexture;
import android.opengl.GLES11Ext;
import android.opengl.GLES20;
import android.opengl.GLSurfaceView;
import android.opengl.Matrix;
import android.view.Surface;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import java.util.Arrays;
import java.util.concurrent.atomic.AtomicBoolean;

public final class ProjectionRenderer implements GLSurfaceView.Renderer, SurfaceTexture.OnFrameAvailableListener {
    private static final float[] VERTICES = {
            -1f, -1f, 0f, 1f,
             1f, -1f, 1f, 1f,
            -1f,  1f, 0f, 0f,
             1f,  1f, 1f, 0f
    };

    private static final String VERTEX_SHADER =
            "attribute vec2 aPosition;\n" +
            "attribute vec2 aUv;\n" +
            "varying vec2 vUv;\n" +
            "void main(){ gl_Position=vec4(aPosition,0.0,1.0); vUv=aUv; }\n";

    private static final String FRAGMENT_SHADER =
            "#extension GL_OES_EGL_image_external : require\n" +
            "precision highp float;\n" +
            "uniform samplerExternalOES uVideo;\n" +
            "uniform mat3 uInvH;\n" +
            "uniform mat4 uTexMatrix;\n" +
            "uniform float uVideoAspect;\n" +
            "uniform float uScreenAspect;\n" +
            "uniform float uBrightness;\n" +
            "uniform int uMode;\n" +
            "uniform int uHasVideo;\n" +
            "uniform int uCalibration;\n" +
            "uniform int uScan;\n" +
            "varying vec2 vUv;\n" +
            "vec4 videoSample(vec2 uv){\n" +
            "  vec4 t=uTexMatrix*vec4(clamp(uv,0.001,0.999),0.0,1.0);\n" +
            "  return texture2D(uVideo,t.xy);\n" +
            "}\n" +
            "vec3 saturateColor(vec3 c,float s){ float l=dot(c,vec3(0.2126,0.7152,0.0722)); return mix(vec3(l),c,s); }\n" +
            "vec2 contentUv(vec2 screenUv){\n" +
            "  vec2 uv=screenUv;\n" +
            "  if(uVideoAspect>uScreenAspect){ float h=uScreenAspect/uVideoAspect; uv.y=(uv.y-(1.0-h)*0.5)/h; }\n" +
            "  else { float w=uVideoAspect/uScreenAspect; uv.x=(uv.x-(1.0-w)*0.5)/w; }\n" +
            "  return uv;\n" +
            "}\n" +
            "vec4 blurred(vec2 uv,float radius){\n" +
            "  vec2 x=vec2(radius,0.0); vec2 y=vec2(0.0,radius*0.58);\n" +
            "  vec4 c=videoSample(uv)*0.34;\n" +
            "  c+=videoSample(uv+x)*0.16; c+=videoSample(uv-x)*0.16;\n" +
            "  c+=videoSample(uv+y)*0.17; c+=videoSample(uv-y)*0.17;\n" +
            "  return c;\n" +
            "}\n" +
            "float circle(vec2 p,vec2 c,float r){ return 1.0-smoothstep(r,r+0.004,distance(p,c)); }\n" +
            "void main(){\n" +
            "  vec3 mapped=uInvH*vec3(vUv,1.0);\n" +
            "  vec2 s=mapped.xy/max(mapped.z,0.00001);\n" +
            "  bool inScreen=s.x>=0.0&&s.x<=1.0&&s.y>=0.0&&s.y<=1.0;\n" +
            "  vec4 color=vec4(0.0,0.0,0.0,1.0);\n" +
            "  if(uScan==1){\n" +
            "    float cx=step(0.5,fract(vUv.x*8.0)); float cy=step(0.5,fract(vUv.y*5.0));\n" +
            "    float shade=0.18+0.055*abs(cx-cy);\n" +
            "    color=vec4(vec3(shade),1.0);\n" +
            "  } else if(uHasVideo==1){\n" +
            "    if(inScreen){\n" +
            "      vec2 uv=contentUv(s);\n" +
            "      if(uv.x>=0.0&&uv.x<=1.0&&uv.y>=0.0&&uv.y<=1.0) color=videoSample(uv);\n" +
            "    } else if(uMode>0 && s.y>=-0.08 && s.y<=1.08){\n" +
            "      vec2 edge=contentUv(vec2(clamp(s.x,0.0,1.0),clamp(s.y,0.0,1.0)));\n" +
            "      float dist=0.0;\n" +
            "      if(s.x<0.0){ dist=-s.x; edge.x=clamp(dist*(uMode==3?0.82:0.40),0.0,0.42); }\n" +
            "      else if(s.x>1.0){ dist=s.x-1.0; edge.x=1.0-clamp(dist*(uMode==3?0.82:0.40),0.0,0.42); }\n" +
            "      else { dist=1.0; }\n" +
            "      if(edge.y>=0.0&&edge.y<=1.0&&dist<1.15){\n" +
            "        float radius=(uMode==1?0.030:(uMode==2?0.014:0.005));\n" +
            "        vec4 ext=blurred(edge,radius);\n" +
            "        float fade=(1.0-smoothstep(0.25,1.10,dist))*smoothstep(-0.08,0.08,s.y)*(1.0-smoothstep(0.92,1.08,s.y));\n" +
            "        ext.rgb=saturateColor(ext.rgb,uMode==1?0.72:0.88)*uBrightness;\n" +
            "        color=vec4(ext.rgb*fade,1.0);\n" +
            "      }\n" +
            "    }\n" +
            "  } else {\n" +
            "    float gx=step(0.94,fract(vUv.x*16.0)); float gy=step(0.94,fract(vUv.y*9.0));\n" +
            "    color=vec4(vec3(0.055+0.10*max(gx,gy)),1.0);\n" +
            "  }\n" +
            "  if(uCalibration==1){\n" +
            "    float border=0.0;\n" +
            "    if(s.x>-0.03&&s.x<1.03&&s.y>-0.03&&s.y<1.03){\n" +
            "      border=1.0-smoothstep(0.008,0.018,min(min(abs(s.x),abs(s.x-1.0)),min(abs(s.y),abs(s.y-1.0))));\n" +
            "    }\n" +
            "    color=mix(color,vec4(1.0,0.18,0.12,1.0),border);\n" +
            "  }\n" +
            "  if(uScan==1){\n" +
            "    float tl=circle(vUv,vec2(0.06,0.06),0.034);\n" +
            "    float tr=circle(vUv,vec2(0.94,0.06),0.034);\n" +
            "    float br=circle(vUv,vec2(0.94,0.94),0.034);\n" +
            "    float bl=circle(vUv,vec2(0.06,0.94),0.034);\n" +
            "    color=mix(color,vec4(1.0,0.0,0.9,1.0),tl);\n" +
            "    color=mix(color,vec4(0.0,0.9,1.0,1.0),tr);\n" +
            "    color=mix(color,vec4(1.0,0.85,0.0,1.0),br);\n" +
            "    color=mix(color,vec4(0.1,1.0,0.25,1.0),bl);\n" +
            "  }\n" +
            "  gl_FragColor=color;\n" +
            "}\n";

    private final GLSurfaceView view;
    private final ProjectionSurfaceView.SurfaceListener listener;
    private final FloatBuffer vertexBuffer;
    private final AtomicBoolean frameAvailable = new AtomicBoolean(false);
    private final float[] textureMatrix = new float[16];

    private volatile float[] inverseH = Homography.inverseForQuad(new float[] {
            0.22f,0.18f, 0.80f,0.16f, 0.84f,0.82f, 0.18f,0.85f
    });
    private volatile float videoAspect = 16f / 9f;
    private volatile float brightness = 0.48f;
    private volatile int effectMode = 2;
    private volatile boolean calibrationVisible = true;
    private volatile boolean scanVisible = false;
    private volatile boolean hasVideo = false;

    private int program;
    private int textureId;
    private SurfaceTexture surfaceTexture;
    private Surface surface;

    ProjectionRenderer(GLSurfaceView view, ProjectionSurfaceView.SurfaceListener listener) {
        this.view = view;
        this.listener = listener;
        vertexBuffer = ByteBuffer.allocateDirect(VERTICES.length * 4)
                .order(ByteOrder.nativeOrder()).asFloatBuffer();
        vertexBuffer.put(VERTICES).position(0);
        Matrix.setIdentityM(textureMatrix, 0);
    }

    @Override public void onSurfaceCreated(javax.microedition.khronos.opengles.GL10 gl,
                                           javax.microedition.khronos.egl.EGLConfig config) {
        program = createProgram(VERTEX_SHADER, FRAGMENT_SHADER);
        textureId = createExternalTexture();
        surfaceTexture = new SurfaceTexture(textureId);
        surfaceTexture.setOnFrameAvailableListener(this);
        surface = new Surface(surfaceTexture);
        listener.onVideoSurfaceReady(surface);
        GLES20.glClearColor(0f, 0f, 0f, 1f);
    }

    @Override public void onSurfaceChanged(javax.microedition.khronos.opengles.GL10 gl, int width, int height) {
        GLES20.glViewport(0, 0, width, height);
    }

    @Override public void onDrawFrame(javax.microedition.khronos.opengles.GL10 gl) {
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT);
        if (frameAvailable.compareAndSet(true, false) && surfaceTexture != null) {
            try {
                surfaceTexture.updateTexImage();
                surfaceTexture.getTransformMatrix(textureMatrix);
                hasVideo = true;
            } catch (RuntimeException ignored) {
                hasVideo = false;
            }
        }

        GLES20.glUseProgram(program);
        int position = GLES20.glGetAttribLocation(program, "aPosition");
        int uv = GLES20.glGetAttribLocation(program, "aUv");
        vertexBuffer.position(0);
        GLES20.glEnableVertexAttribArray(position);
        GLES20.glVertexAttribPointer(position, 2, GLES20.GL_FLOAT, false, 16, vertexBuffer);
        vertexBuffer.position(2);
        GLES20.glEnableVertexAttribArray(uv);
        GLES20.glVertexAttribPointer(uv, 2, GLES20.GL_FLOAT, false, 16, vertexBuffer);

        GLES20.glActiveTexture(GLES20.GL_TEXTURE0);
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, textureId);
        GLES20.glUniform1i(GLES20.glGetUniformLocation(program, "uVideo"), 0);
        GLES20.glUniformMatrix3fv(GLES20.glGetUniformLocation(program, "uInvH"), 1, false, inverseH, 0);
        GLES20.glUniformMatrix4fv(GLES20.glGetUniformLocation(program, "uTexMatrix"), 1, false, textureMatrix, 0);
        GLES20.glUniform1f(GLES20.glGetUniformLocation(program, "uVideoAspect"), videoAspect);
        GLES20.glUniform1f(GLES20.glGetUniformLocation(program, "uScreenAspect"), 16f / 9f);
        GLES20.glUniform1f(GLES20.glGetUniformLocation(program, "uBrightness"), brightness);
        GLES20.glUniform1i(GLES20.glGetUniformLocation(program, "uMode"), effectMode);
        GLES20.glUniform1i(GLES20.glGetUniformLocation(program, "uHasVideo"), hasVideo ? 1 : 0);
        GLES20.glUniform1i(GLES20.glGetUniformLocation(program, "uCalibration"), calibrationVisible ? 1 : 0);
        GLES20.glUniform1i(GLES20.glGetUniformLocation(program, "uScan"), scanVisible ? 1 : 0);
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4);
        GLES20.glDisableVertexAttribArray(position);
        GLES20.glDisableVertexAttribArray(uv);
    }

    @Override public void onFrameAvailable(SurfaceTexture surfaceTexture) {
        frameAvailable.set(true);
        view.requestRender();
    }

    public void setQuad(float[] quad) {
        try {
            inverseH = Homography.inverseForQuad(Arrays.copyOf(quad, quad.length));
            view.requestRender();
        } catch (IllegalArgumentException ignored) {
        }
    }

    public void setVideoAspect(float aspect) {
        if (Float.isFinite(aspect) && aspect > 0.2f && aspect < 6f) {
            videoAspect = aspect;
            view.requestRender();
        }
    }

    public void setCalibrationVisible(boolean visible) {
        calibrationVisible = visible;
        view.requestRender();
    }

    public void setScanVisible(boolean visible) {
        scanVisible = visible;
        view.requestRender();
    }

    public void setEffectMode(int mode) {
        effectMode = Math.max(0, Math.min(3, mode));
        view.requestRender();
    }

    public void setBrightness(float value) {
        brightness = Math.max(0.1f, Math.min(1f, value));
        view.requestRender();
    }

    public void release() {
        if (surface != null) surface.release();
        if (surfaceTexture != null) surfaceTexture.release();
    }

    private static int createExternalTexture() {
        int[] textures = new int[1];
        GLES20.glGenTextures(1, textures, 0);
        int texture = textures[0];
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, texture);
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR);
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR);
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE);
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE);
        return texture;
    }

    private static int createProgram(String vertex, String fragment) {
        int vs = compile(GLES20.GL_VERTEX_SHADER, vertex);
        int fs = compile(GLES20.GL_FRAGMENT_SHADER, fragment);
        int p = GLES20.glCreateProgram();
        GLES20.glAttachShader(p, vs);
        GLES20.glAttachShader(p, fs);
        GLES20.glLinkProgram(p);
        int[] linked = new int[1];
        GLES20.glGetProgramiv(p, GLES20.GL_LINK_STATUS, linked, 0);
        if (linked[0] == 0) {
            throw new IllegalStateException("GL program link failed: " + GLES20.glGetProgramInfoLog(p));
        }
        GLES20.glDeleteShader(vs);
        GLES20.glDeleteShader(fs);
        return p;
    }

    private static int compile(int type, String source) {
        int shader = GLES20.glCreateShader(type);
        GLES20.glShaderSource(shader, source);
        GLES20.glCompileShader(shader);
        int[] compiled = new int[1];
        GLES20.glGetShaderiv(shader, GLES20.GL_COMPILE_STATUS, compiled, 0);
        if (compiled[0] == 0) {
            throw new IllegalStateException("GL shader failed: " + GLES20.glGetShaderInfoLog(shader));
        }
        return shader;
    }
}
