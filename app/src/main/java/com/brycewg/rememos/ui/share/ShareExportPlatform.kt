package com.brycewg.rememos.ui.share

import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.GLES20

private const val FALLBACK_MAX_TEXTURE_SIZE_PX = 4096

@Volatile
private var cachedMaxTextureSize: Int? = null

/**
 * Queries GL_MAX_TEXTURE_SIZE once per process so exported card bitmaps stay within the GPU
 * texture limit as well as the 12000px app cap. Falls back conservatively if EGL is unavailable.
 */
fun resolveShareExportHeightLimitPx(): Int {
    val maxTexture = cachedMaxTextureSize ?: synchronized(ShareExportPlatformLock) {
        cachedMaxTextureSize ?: queryMaxTextureSizePx().also { cachedMaxTextureSize = it }
    }
    return shareExportHeightLimit(maxTexture ?: FALLBACK_MAX_TEXTURE_SIZE_PX)
}

private val ShareExportPlatformLock = Any()

private fun queryMaxTextureSizePx(): Int? {
    return try {
        val display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
        if (display == EGL14.EGL_NO_DISPLAY) return null
        val version = IntArray(2)
        if (!EGL14.eglInitialize(display, version, 0, version, 1)) return null
        val renderable = intArrayOf(
            EGL14.EGL_RENDERABLE_TYPE,
            EGL14.EGL_OPENGL_ES2_BIT,
            EGL14.EGL_NONE,
        )
        val configs = arrayOfNulls<EGLConfig>(1)
        val configCount = IntArray(1)
        if (!EGL14.eglChooseConfig(display, renderable, 0, configs, 0, 1, configCount, 0) ||
            configCount[0] <= 0
        ) {
            return null
        }
        val config = configs[0] ?: return null
        val contextAttrs = intArrayOf(
            EGL14.EGL_CONTEXT_CLIENT_VERSION,
            2,
            EGL14.EGL_NONE,
        )
        val context = EGL14.eglCreateContext(
            display,
            config,
            EGL14.EGL_NO_CONTEXT,
            contextAttrs,
            0,
        )
        if (context == null || context == EGL14.EGL_NO_CONTEXT) return null
        val surfaceAttrs = intArrayOf(
            EGL14.EGL_WIDTH,
            1,
            EGL14.EGL_HEIGHT,
            1,
            EGL14.EGL_NONE,
        )
        val surface = EGL14.eglCreatePbufferSurface(display, config, surfaceAttrs, 0)
        if (surface == null || surface == EGL14.EGL_NO_SURFACE) {
            EGL14.eglDestroyContext(display, context)
            return null
        }
        try {
            if (!EGL14.eglMakeCurrent(display, surface, surface, context)) return null
            val out = IntArray(1)
            GLES20.glGetIntegerv(GLES20.GL_MAX_TEXTURE_SIZE, out, 0)
            out[0].takeIf { it > 0 }
        } finally {
            EGL14.eglMakeCurrent(
                display,
                EGL14.EGL_NO_SURFACE,
                EGL14.EGL_NO_SURFACE,
                EGL14.EGL_NO_CONTEXT,
            )
            EGL14.eglDestroySurface(display, surface)
            EGL14.eglDestroyContext(display, context)
        }
    } catch (_: Throwable) {
        null
    }
}
