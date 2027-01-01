package com.tencent.wecarnavi;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.opengl.EGL14;
import android.opengl.EGLConfig;
import android.opengl.EGLContext;
import android.opengl.EGLDisplay;
import android.opengl.EGLSurface;
import android.opengl.GLES20;
import android.opengl.GLUtils;
import android.util.Log;
import android.view.Surface;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;

/**
 * 纯净 EGL14 + GLES20 Bitmap 上传渲染器：
 * 通过全屏四边形贴图绘制复用的 ARGB_8888 Bitmap 到 Surface，
 * releaseSurface() 会完整 eglMakeCurrent(NO_SURFACE) + eglDestroySurface() 断开 NATIVE_WINDOW_API_EGL，
 * 避免 Android 7.1 Surface.lockCanvas() 占用 NATIVE_WINDOW_API_CPU 后导致 MediaCodec 无法连接同一 Surface。
 */
final class EglBitmapRenderer {
    private static final String TAG = "WeCarNaviEgl";

    private static final String VERT_SRC =
            "attribute vec4 aPos;\n"
                    + "attribute vec2 aTex;\n"
                    + "varying vec2 vTex;\n"
                    + "void main() {\n"
                    + "  gl_Position = aPos;\n"
                    + "  vTex = aTex;\n"
                    + "}\n";

    private static final String FRAG_SRC =
            "precision mediump float;\n"
                    + "varying vec2 vTex;\n"
                    + "uniform sampler2D uTex;\n"
                    + "void main() {\n"
                    + "  gl_FragColor = texture2D(uTex, vTex);\n"
                    + "}\n";

    private static final float[] QUAD_VERTICES = new float[]{
            -1f, -1f, 0f, 1f,
             1f, -1f, 1f, 1f,
            -1f,  1f, 0f, 0f,
             1f,  1f, 1f, 0f
    };

    private EGLDisplay display = EGL14.EGL_NO_DISPLAY;
    private EGLContext context = EGL14.EGL_NO_CONTEXT;
    private EGLConfig eglConfig;
    private EGLSurface eglSurface = EGL14.EGL_NO_SURFACE;
    private int program = 0;
    private int textureId = 0;
    private int aPosLoc = -1;
    private int aTexLoc = -1;
    private int uTexLoc = -1;
    private FloatBuffer vertexBuffer;

    private Bitmap bitmap;
    private Canvas canvas;
    private int width;
    private int height;

    boolean attachSurface(Surface surface, int w, int h) {
        if (surface == null || !surface.isValid()) {
            return false;
        }
        releaseSurface();
        try {
            if (!ensureContext()) {
                return false;
            }
            int[] surfAttr = new int[]{EGL14.EGL_NONE};
            eglSurface = EGL14.eglCreateWindowSurface(display, eglConfig, surface, surfAttr, 0);
            if (eglSurface == null || eglSurface == EGL14.EGL_NO_SURFACE) {
                Log.w(TAG, "eglCreateWindowSurface failed: 0x" + Integer.toHexString(EGL14.eglGetError()));
                eglSurface = EGL14.EGL_NO_SURFACE;
                return false;
            }
            if (!EGL14.eglMakeCurrent(display, eglSurface, eglSurface, context)) {
                Log.w(TAG, "eglMakeCurrent failed: 0x" + Integer.toHexString(EGL14.eglGetError()));
                EGL14.eglDestroySurface(display, eglSurface);
                eglSurface = EGL14.EGL_NO_SURFACE;
                return false;
            }
            int safeW = w > 0 ? w : 715;
            int safeH = h > 0 ? h : 510;
            if (bitmap == null || width != safeW || height != safeH) {
                if (bitmap != null && !bitmap.isRecycled()) {
                    bitmap.recycle();
                }
                bitmap = Bitmap.createBitmap(safeW, safeH, Bitmap.Config.ARGB_8888);
                canvas = new Canvas(bitmap);
                width = safeW;
                height = safeH;
            }
            ensureProgramAndTexture();
            GLES20.glViewport(0, 0, width, height);
            return true;
        } catch (Throwable t) {
            Log.w(TAG, "attachSurface err: " + t);
            releaseSurface();
            return false;
        }
    }

    Bitmap getBitmap() {
        return bitmap;
    }

    Canvas getCanvas() {
        return canvas;
    }

    boolean present() {
        if (display == EGL14.EGL_NO_DISPLAY || eglSurface == EGL14.EGL_NO_SURFACE || bitmap == null) {
            return false;
        }
        try {
            if (!EGL14.eglMakeCurrent(display, eglSurface, eglSurface, context)) {
                return false;
            }
            GLES20.glViewport(0, 0, width, height);
            GLES20.glClearColor(0.05f, 0.08f, 0.06f, 1f);
            GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT);

            GLES20.glUseProgram(program);
            GLES20.glActiveTexture(GLES20.GL_TEXTURE0);
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, textureId);
            GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, bitmap, 0);
            GLES20.glUniform1i(uTexLoc, 0);

            vertexBuffer.position(0);
            GLES20.glEnableVertexAttribArray(aPosLoc);
            GLES20.glVertexAttribPointer(aPosLoc, 2, GLES20.GL_FLOAT, false, 16, vertexBuffer);

            vertexBuffer.position(2);
            GLES20.glEnableVertexAttribArray(aTexLoc);
            GLES20.glVertexAttribPointer(aTexLoc, 2, GLES20.GL_FLOAT, false, 16, vertexBuffer);

            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4);

            GLES20.glDisableVertexAttribArray(aPosLoc);
            GLES20.glDisableVertexAttribArray(aTexLoc);
            return EGL14.eglSwapBuffers(display, eglSurface);
        } catch (Throwable t) {
            Log.w(TAG, "present err: " + t);
            return false;
        }
    }

    void releaseSurface() {
        if (display != EGL14.EGL_NO_DISPLAY) {
            try {
                EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT);
            } catch (Throwable ignored) {
            }
            if (eglSurface != EGL14.EGL_NO_SURFACE) {
                try {
                    EGL14.eglDestroySurface(display, eglSurface);
                } catch (Throwable ignored) {
                }
                eglSurface = EGL14.EGL_NO_SURFACE;
            }
        }
    }

    private boolean ensureContext() {
        if (display != EGL14.EGL_NO_DISPLAY && context != EGL14.EGL_NO_CONTEXT && eglConfig != null) {
            return true;
        }
        display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY);
        if (display == EGL14.EGL_NO_DISPLAY) {
            return false;
        }
        int[] vers = new int[2];
        if (!EGL14.eglInitialize(display, vers, 0, vers, 1)) {
            display = EGL14.EGL_NO_DISPLAY;
            return false;
        }
        int[] cfgAttr = new int[]{
                EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT,
                EGL14.EGL_RED_SIZE, 8,
                EGL14.EGL_GREEN_SIZE, 8,
                EGL14.EGL_BLUE_SIZE, 8,
                EGL14.EGL_ALPHA_SIZE, 8,
                EGL14.EGL_NONE
        };
        EGLConfig[] configs = new EGLConfig[1];
        int[] num = new int[1];
        if (!EGL14.eglChooseConfig(display, cfgAttr, 0, configs, 0, 1, num, 0) || num[0] <= 0) {
            return false;
        }
        eglConfig = configs[0];
        int[] ctxAttr = new int[]{EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE};
        context = EGL14.eglCreateContext(display, eglConfig, EGL14.EGL_NO_CONTEXT, ctxAttr, 0);
        return context != null && context != EGL14.EGL_NO_CONTEXT;
    }

    private void ensureProgramAndTexture() {
        if (program == 0) {
            int vs = compileShader(GLES20.GL_VERTEX_SHADER, VERT_SRC);
            int fs = compileShader(GLES20.GL_FRAGMENT_SHADER, FRAG_SRC);
            program = GLES20.glCreateProgram();
            GLES20.glAttachShader(program, vs);
            GLES20.glAttachShader(program, fs);
            GLES20.glLinkProgram(program);
            GLES20.glDeleteShader(vs);
            GLES20.glDeleteShader(fs);
            aPosLoc = GLES20.glGetAttribLocation(program, "aPos");
            aTexLoc = GLES20.glGetAttribLocation(program, "aTex");
            uTexLoc = GLES20.glGetUniformLocation(program, "uTex");
        }
        if (textureId == 0) {
            int[] ids = new int[1];
            GLES20.glGenTextures(1, ids, 0);
            textureId = ids[0];
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, textureId);
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR);
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR);
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE);
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE);
        }
        if (vertexBuffer == null) {
            ByteBuffer bb = ByteBuffer.allocateDirect(QUAD_VERTICES.length * 4);
            bb.order(ByteOrder.nativeOrder());
            vertexBuffer = bb.asFloatBuffer();
            vertexBuffer.put(QUAD_VERTICES);
            vertexBuffer.position(0);
        }
    }

    private int compileShader(int type, String src) {
        int s = GLES20.glCreateShader(type);
        GLES20.glShaderSource(s, src);
        GLES20.glCompileShader(s);
        return s;
    }
}
