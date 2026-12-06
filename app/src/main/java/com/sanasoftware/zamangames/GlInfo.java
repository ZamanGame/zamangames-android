package com.sanasoftware.zamangames;

import android.opengl.EGL14;
import android.opengl.EGLConfig;
import android.opengl.EGLContext;
import android.opengl.EGLDisplay;
import android.opengl.EGLSurface;
import android.opengl.GLES30;

/** Reads what the phone's GPU offers, on a throw-away off-screen context, and writes it to the log. Used before PS2 starts: the Play! core's shaders need framebuffer-fetch extensions. */
final class GlInfo {
    private GlInfo() { }

    /** Writes renderer, version and the extensions Play! needs to the log. Returns "ok", or the missing extension names (space separated), or "unknown". Never throws. */
    static android.content.Context ctxApp;
    static String logForPlay(android.content.Context c) { ctxApp = c.getApplicationContext(); return logForPlay(); }

    static String logForPlay() {
        EGLDisplay d = EGL14.EGL_NO_DISPLAY; EGLContext ctx = EGL14.EGL_NO_CONTEXT; EGLSurface sf = EGL14.EGL_NO_SURFACE;
        try {
            d = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY);
            int[] v = new int[2];
            if (!EGL14.eglInitialize(d, v, 0, v, 1)) { ZgLog.w("gl", "egl init failed"); return "unknown"; }
            int[] cfgAttr = {EGL14.EGL_RENDERABLE_TYPE, 0x40 /* EGL_OPENGL_ES3_BIT */, EGL14.EGL_SURFACE_TYPE, EGL14.EGL_PBUFFER_BIT, EGL14.EGL_NONE};
            EGLConfig[] cfg = new EGLConfig[1]; int[] n = new int[1];
            if (!EGL14.eglChooseConfig(d, cfgAttr, 0, cfg, 0, 1, n, 0) || n[0] < 1) { ZgLog.w("gl", "no GLES3 egl config"); return "unknown"; }
            ctx = EGL14.eglCreateContext(d, cfg[0], EGL14.EGL_NO_CONTEXT, new int[]{EGL14.EGL_CONTEXT_CLIENT_VERSION, 3, EGL14.EGL_NONE}, 0);
            sf = EGL14.eglCreatePbufferSurface(d, cfg[0], new int[]{EGL14.EGL_WIDTH, 16, EGL14.EGL_HEIGHT, 16, EGL14.EGL_NONE}, 0);
            if (ctx == EGL14.EGL_NO_CONTEXT || sf == EGL14.EGL_NO_SURFACE || !EGL14.eglMakeCurrent(d, sf, sf, ctx)) { ZgLog.w("gl", "egl context failed err=" + EGL14.eglGetError()); return "unknown"; }
            String ext = " " + GLES30.glGetString(GLES30.GL_EXTENSIONS) + " ";
            try { Diag.noteGpu(ctxApp, GLES30.glGetString(GLES30.GL_RENDERER), GLES30.glGetString(GLES30.GL_VERSION)); } catch (Throwable ignored) { }
            ZgLog.w("gl", "renderer=" + GLES30.glGetString(GLES30.GL_RENDERER) + " vendor=" + GLES30.glGetString(GLES30.GL_VENDOR) + " version=" + GLES30.glGetString(GLES30.GL_VERSION));
            String[] want = {"GL_EXT_shader_framebuffer_fetch", "GL_ARM_shader_framebuffer_fetch", "GL_ARM_shader_framebuffer_fetch_depth_stencil", "GL_EXT_texture_buffer", "GL_EXT_color_buffer_float"};
            StringBuilder have = new StringBuilder(), miss = new StringBuilder();
            for (String w : want) { if (ext.contains(" " + w + " ")) have.append(w).append(' '); else miss.append(w).append(' '); }
            ZgLog.w("gl", "have: " + have.toString().trim() + " | missing: " + miss.toString().trim());
            boolean need1 = ext.contains(" GL_EXT_shader_framebuffer_fetch ");
            boolean need2 = ext.contains(" GL_ARM_shader_framebuffer_fetch_depth_stencil ");
            return need1 && need2 ? "ok" : ((need1 ? "" : "GL_EXT_shader_framebuffer_fetch ") + (need2 ? "" : "GL_ARM_shader_framebuffer_fetch_depth_stencil")).trim();
        } catch (Throwable t) { ZgLog.w("gl", "probe failed", t); return "unknown"; }
        finally {
            try { EGL14.eglMakeCurrent(d, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT); if (sf != EGL14.EGL_NO_SURFACE) EGL14.eglDestroySurface(d, sf); if (ctx != EGL14.EGL_NO_CONTEXT) EGL14.eglDestroyContext(d, ctx); } catch (Throwable ignored) { }
        }
    }
}
