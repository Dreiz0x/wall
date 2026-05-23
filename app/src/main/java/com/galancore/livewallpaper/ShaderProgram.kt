package com.galancore.livewallpaper

import android.opengl.GLES20
import android.util.Log

/**
 * ShaderProgram: helper para compilar y linkear shaders GLSL ES 2.0.
 * Cachea ubicaciones de attribs/uniforms para evitar lookups por frame.
 */
class ShaderProgram(vertexSrc: String, fragmentSrc: String) {

    var programId: Int = 0
        private set

    private val locations = HashMap<String, Int>()

    init {
        val v = compile(GLES20.GL_VERTEX_SHADER, vertexSrc)
        val f = compile(GLES20.GL_FRAGMENT_SHADER, fragmentSrc)
        programId = GLES20.glCreateProgram()
        GLES20.glAttachShader(programId, v)
        GLES20.glAttachShader(programId, f)
        GLES20.glLinkProgram(programId)
        val status = IntArray(1)
        GLES20.glGetProgramiv(programId, GLES20.GL_LINK_STATUS, status, 0)
        if (status[0] == 0) {
            val log = GLES20.glGetProgramInfoLog(programId)
            Log.e(TAG, "Link error: $log")
            GLES20.glDeleteProgram(programId)
            programId = 0
            throw RuntimeException("Shader link failed: $log")
        }
        // Los shaders ya están attached; podemos marcar para borrar tras link.
        GLES20.glDeleteShader(v)
        GLES20.glDeleteShader(f)
    }

    fun use() {
        GLES20.glUseProgram(programId)
    }

    fun attrib(name: String): Int = locations.getOrPut(name) {
        GLES20.glGetAttribLocation(programId, name)
    }

    fun uniform(name: String): Int = locations.getOrPut(name) {
        GLES20.glGetUniformLocation(programId, name)
    }

    fun release() {
        if (programId != 0) {
            GLES20.glDeleteProgram(programId)
            programId = 0
        }
    }

    private fun compile(type: Int, src: String): Int {
        val s = GLES20.glCreateShader(type)
        GLES20.glShaderSource(s, src)
        GLES20.glCompileShader(s)
        val status = IntArray(1)
        GLES20.glGetShaderiv(s, GLES20.GL_COMPILE_STATUS, status, 0)
        if (status[0] == 0) {
            val log = GLES20.glGetShaderInfoLog(s)
            Log.e(TAG, "Compile error ($type): $log\n--- SRC ---\n$src")
            GLES20.glDeleteShader(s)
            throw RuntimeException("Shader compile failed: $log")
        }
        return s
    }

    companion object {
        private const val TAG = "ShaderProgram"
    }
}
