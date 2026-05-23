package com.galancore.livewallpaper

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.opengl.GLES20
import android.opengl.GLUtils

/**
 * TextureLoader: utilidad para cargar texturas desde resources sin reescalado
 * automático (drawable-nodpi) y para subir Bitmaps generados en runtime
 * (atlas de glifos, ruido, partículas).
 */
object TextureLoader {

    /** Carga un drawable como textura OpenGL ES 2.0. Devuelve el handle GL. */
    fun loadFromResource(ctx: Context, resId: Int, mipmap: Boolean = true): Int {
        val opts = BitmapFactory.Options().apply {
            inScaled = false
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val bmp = BitmapFactory.decodeResource(ctx.resources, resId, opts)
            ?: throw RuntimeException("No se pudo decodificar el drawable $resId")
        val tex = loadFromBitmap(bmp, mipmap)
        bmp.recycle()
        return tex
    }

    /** Sube un bitmap a una textura OpenGL ES 2.0 y devuelve el handle. */
    fun loadFromBitmap(bmp: Bitmap, mipmap: Boolean = true, clampToEdge: Boolean = true): Int {
        val handles = IntArray(1)
        GLES20.glGenTextures(1, handles, 0)
        val tex = handles[0]
        if (tex == 0) throw RuntimeException("No se pudo crear textura GL")

        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, tex)

        if (mipmap) {
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER,
                GLES20.GL_LINEAR_MIPMAP_LINEAR)
        } else {
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
        }
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
        val wrap = if (clampToEdge) GLES20.GL_CLAMP_TO_EDGE else GLES20.GL_REPEAT
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, wrap)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, wrap)

        GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, bmp, 0)
        if (mipmap) {
            GLES20.glGenerateMipmap(GLES20.GL_TEXTURE_2D)
        }
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, 0)
        return tex
    }

    fun deleteTexture(handle: Int) {
        if (handle != 0) {
            GLES20.glDeleteTextures(1, intArrayOf(handle), 0)
        }
    }
}
