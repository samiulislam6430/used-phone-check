package com.example.hardware

import android.opengl.GLES20
import android.opengl.GLSurfaceView
import android.os.SystemClock
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10

/**
 * Extreme OpenGL ES 2.0 renderer that uses a high-resolution offscreen Framebuffer Object (FBO)
 * so the GPU actually shades millions of pixels per frame even inside a compact preview card.
 *
 * - Standard devices (heavy mode): 2 passes per frame into a 1280x1280 FBO (~3.3M pixels/frame)
 *   with a 64-iteration coupled trigonometric/exponential fragment shader.
 * - Low-RAM devices (heavy mode): 1 pass into a 640x640 FBO with 32 iterations.
 * - Idle / standby mode: lightweight 6-iteration direct pass.
 */
class GpuStressRenderer(
    private val onFpsUpdated: (Float) -> Unit,
) : GLSurfaceView.Renderer {

    @Volatile
    var isHeavyMode: Boolean = false

    @Volatile
    var isLowRamDevice: Boolean = false

    private var stressProgramId: Int = 0
    private var uTimeLoc: Int = -1
    private var uResLoc: Int = -1
    private var uHeavyLoc: Int = -1
    private var uPassLoc: Int = -1
    private var aPosLoc: Int = -1

    private var blitProgramId: Int = 0
    private var blitAPosLoc: Int = -1
    private var blitTexLoc: Int = -1

    private var fboId: Int = 0
    private var fboTexId: Int = 0
    private var fboSize: Int = 0

    private var viewWidth: Int = 1
    private var viewHeight: Int = 1
    private var startTimeMs: Long = SystemClock.elapsedRealtime()
    private var lastFpsTimestampMs: Long = SystemClock.elapsedRealtime()
    private var framesSinceLastFps: Int = 0

    private val quadVertices = floatArrayOf(
        -1f, -1f,
         1f, -1f,
        -1f,  1f,
         1f,  1f,
    )

    private val vertexBuffer: FloatBuffer = ByteBuffer
        .allocateDirect(quadVertices.size * 4)
        .order(ByteOrder.nativeOrder())
        .asFloatBuffer()
        .put(quadVertices)
        .apply { position(0) }

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        GLES20.glClearColor(0.04f, 0.06f, 0.08f, 1f)

        val stressVert = compileShader(GLES20.GL_VERTEX_SHADER, VERTEX_SHADER)
        val stressFrag = compileShader(GLES20.GL_FRAGMENT_SHADER, STRESS_FRAGMENT_SHADER)
        stressProgramId = GLES20.glCreateProgram().also { program ->
            GLES20.glAttachShader(program, stressVert)
            GLES20.glAttachShader(program, stressFrag)
            GLES20.glLinkProgram(program)
        }
        aPosLoc = GLES20.glGetAttribLocation(stressProgramId, "aPosition")
        uTimeLoc = GLES20.glGetUniformLocation(stressProgramId, "uTime")
        uResLoc = GLES20.glGetUniformLocation(stressProgramId, "uResolution")
        uHeavyLoc = GLES20.glGetUniformLocation(stressProgramId, "uHeavy")
        uPassLoc = GLES20.glGetUniformLocation(stressProgramId, "uPassOffset")

        val blitVert = compileShader(GLES20.GL_VERTEX_SHADER, VERTEX_SHADER)
        val blitFrag = compileShader(GLES20.GL_FRAGMENT_SHADER, BLIT_FRAGMENT_SHADER)
        blitProgramId = GLES20.glCreateProgram().also { program ->
            GLES20.glAttachShader(program, blitVert)
            GLES20.glAttachShader(program, blitFrag)
            GLES20.glLinkProgram(program)
        }
        blitAPosLoc = GLES20.glGetAttribLocation(blitProgramId, "aPosition")
        blitTexLoc = GLES20.glGetUniformLocation(blitProgramId, "uTexture")

        fboId = 0
        fboTexId = 0
        fboSize = 0
        startTimeMs = SystemClock.elapsedRealtime()
        lastFpsTimestampMs = startTimeMs
        framesSinceLastFps = 0
    }

    override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
        viewWidth = width.coerceAtLeast(1)
        viewHeight = height.coerceAtLeast(1)
        GLES20.glViewport(0, 0, viewWidth, viewHeight)
    }

    private fun ensureFbo(targetSize: Int): Boolean {
        if (fboId != 0 && fboSize == targetSize) return true
        if (fboId != 0) {
            GLES20.glDeleteFramebuffers(1, intArrayOf(fboId), 0)
            fboId = 0
        }
        if (fboTexId != 0) {
            GLES20.glDeleteTextures(1, intArrayOf(fboTexId), 0)
            fboTexId = 0
        }

        val texIds = IntArray(1)
        GLES20.glGenTextures(1, texIds, 0)
        fboTexId = texIds[0]
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, fboTexId)
        GLES20.glTexImage2D(
            GLES20.GL_TEXTURE_2D,
            0,
            GLES20.GL_RGBA,
            targetSize,
            targetSize,
            0,
            GLES20.GL_RGBA,
            GLES20.GL_UNSIGNED_BYTE,
            null,
        )
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)

        val fboIds = IntArray(1)
        GLES20.glGenFramebuffers(1, fboIds, 0)
        fboId = fboIds[0]
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, fboId)
        GLES20.glFramebufferTexture2D(
            GLES20.GL_FRAMEBUFFER,
            GLES20.GL_COLOR_ATTACHMENT0,
            GLES20.GL_TEXTURE_2D,
            fboTexId,
            0,
        )
        val ok = GLES20.glCheckFramebufferStatus(GLES20.GL_FRAMEBUFFER) == GLES20.GL_FRAMEBUFFER_COMPLETE
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, 0)
        fboSize = if (ok) targetSize else 0
        return ok
    }

    override fun onDrawFrame(gl: GL10?) {
        if (stressProgramId == 0) return

        val now = SystemClock.elapsedRealtime()
        val timeSec = (now - startTimeMs) / 1000f

        if (isHeavyMode) {
            val targetSize = if (isLowRamDevice) 640 else 1280
            val passes = if (isLowRamDevice) 1 else 2
            val shaderLevel = if (isLowRamDevice) 0.5f else 1.0f

            if (ensureFbo(targetSize) && blitProgramId != 0) {
                GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, fboId)
                GLES20.glViewport(0, 0, targetSize, targetSize)
                GLES20.glUseProgram(stressProgramId)
                GLES20.glUniform1f(uTimeLoc, timeSec)
                GLES20.glUniform2f(uResLoc, targetSize.toFloat(), targetSize.toFloat())
                GLES20.glUniform1f(uHeavyLoc, shaderLevel)
                GLES20.glEnableVertexAttribArray(aPosLoc)
                GLES20.glVertexAttribPointer(aPosLoc, 2, GLES20.GL_FLOAT, false, 0, vertexBuffer)

                for (p in 0 until passes) {
                    GLES20.glUniform1f(uPassLoc, p * 0.73f)
                    GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
                }
                GLES20.glDisableVertexAttribArray(aPosLoc)

                // Blit offscreen FBO texture back onto the preview surface
                GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0)
                GLES20.glViewport(0, 0, viewWidth, viewHeight)
                GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
                GLES20.glUseProgram(blitProgramId)
                GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
                GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, fboTexId)
                GLES20.glUniform1i(blitTexLoc, 0)
                GLES20.glEnableVertexAttribArray(blitAPosLoc)
                GLES20.glVertexAttribPointer(blitAPosLoc, 2, GLES20.GL_FLOAT, false, 0, vertexBuffer)
                GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
                GLES20.glDisableVertexAttribArray(blitAPosLoc)
                GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, 0)
            } else {
                drawDirect(timeSec, shaderLevel)
            }
        } else {
            drawDirect(timeSec, 0.0f)
        }

        framesSinceLastFps++
        val elapsed = now - lastFpsTimestampMs
        if (elapsed >= 500L) {
            val fps = (framesSinceLastFps * 1000f) / elapsed.toFloat()
            framesSinceLastFps = 0
            lastFpsTimestampMs = now
            onFpsUpdated(fps)
        }
    }

    private fun drawDirect(timeSec: Float, shaderLevel: Float) {
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0)
        GLES20.glViewport(0, 0, viewWidth, viewHeight)
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
        GLES20.glUseProgram(stressProgramId)
        GLES20.glUniform1f(uTimeLoc, timeSec)
        GLES20.glUniform2f(uResLoc, viewWidth.toFloat(), viewHeight.toFloat())
        GLES20.glUniform1f(uHeavyLoc, shaderLevel)
        GLES20.glUniform1f(uPassLoc, 0f)
        GLES20.glEnableVertexAttribArray(aPosLoc)
        GLES20.glVertexAttribPointer(aPosLoc, 2, GLES20.GL_FLOAT, false, 0, vertexBuffer)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        GLES20.glDisableVertexAttribArray(aPosLoc)
    }

    private fun compileShader(type: Int, code: String): Int {
        val shader = GLES20.glCreateShader(type)
        GLES20.glShaderSource(shader, code)
        GLES20.glCompileShader(shader)
        return shader
    }

    companion object {
        private const val VERTEX_SHADER = """
            attribute vec2 aPosition;
            varying vec2 vUv;
            void main() {
                vUv = aPosition * 0.5 + 0.5;
                gl_Position = vec4(aPosition, 0.0, 1.0);
            }
        """

        private const val BLIT_FRAGMENT_SHADER = """
            precision mediump float;
            uniform sampler2D uTexture;
            varying vec2 vUv;
            void main() {
                gl_FragColor = texture2D(uTexture, vUv);
            }
        """

        // Heavy 64-iteration coupled trig/exp/raymarch-like ALU shader for real GPU heat soak
        private const val STRESS_FRAGMENT_SHADER = """
            precision highp float;
            uniform float uTime;
            uniform vec2 uResolution;
            uniform float uHeavy;
            uniform float uPassOffset;

            void main() {
                vec2 uv = (gl_FragCoord.xy - 0.5 * uResolution) / min(uResolution.x, uResolution.y);
                vec2 z = uv * 1.65;
                float accum = 0.0;
                float ridge = 0.0;
                int maxIter = uHeavy > 0.8 ? 64 : (uHeavy > 0.2 ? 32 : 6);

                for (int i = 0; i < 64; i++) {
                    if (i >= maxIter) break;
                    float fi = float(i);
                    float a = uTime * 0.52 + fi * 0.31 + uPassOffset;
                    float sx = sin(z.x * 1.92 + a);
                    float cy = cos(z.y * 1.78 - a);
                    float cx = cos(z.x * 1.68 - a * 0.7);
                    float sy = sin(z.y * 1.96 + a * 0.9);
                    vec2 q = vec2(sx * cy + z.x * 0.44, cx * sy + z.y * 0.44);
                    z = q + 0.16 * vec2(sin(q.y * 3.1 + fi), cos(q.x * 3.1 - fi));
                    float d = sqrt(dot(z, z) + 0.001);
                    accum += exp(-abs(d - 0.95) * 3.2);
                    ridge += 0.14 * abs(sin(d * 6.0 - uTime * 1.3 + fi * 0.1));
                }

                float norm = uHeavy > 0.8 ? 16.5 : (uHeavy > 0.2 ? 9.5 : 3.0);
                float intensity = clamp((accum + ridge * 0.55) / norm, 0.0, 1.0);
                vec3 bg = vec3(0.03, 0.05, 0.08);
                vec3 cyan = vec3(0.18, 0.74, 0.98);
                vec3 amber = vec3(0.98, 0.58, 0.16);
                vec3 emerald = vec3(0.06, 0.78, 0.52);
                float mixFactor = clamp(0.5 + 0.5 * sin(uTime * 0.7 + uv.x * 2.2), 0.0, 1.0);
                vec3 glow = uHeavy > 0.8
                    ? mix(cyan, amber, mixFactor)
                    : mix(cyan, emerald, mixFactor);
                vec3 col = mix(bg, glow, intensity * 0.94);
                col += vec3(0.22, 0.34, 0.48) * pow(intensity, 2.6);

                float grid = smoothstep(0.96, 1.0, abs(sin(gl_FragCoord.y * 0.16))) * 0.05;
                gl_FragColor = vec4(col + vec3(grid * 0.6, grid, grid * 1.2), 1.0);
            }
        """
    }
}
