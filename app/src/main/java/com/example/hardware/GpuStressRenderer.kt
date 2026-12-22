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
 * Genuine OpenGL ES 2.0 fragment shader renderer that stresses the device GPU
 * with multi-octave trigonometric plasma & iterative fractal math while measuring real FPS.
 */
class GpuStressRenderer(
    private val onFpsUpdated: (Float) -> Unit,
) : GLSurfaceView.Renderer {

    @Volatile
    var isHeavyMode: Boolean = false

    @Volatile
    var isLowRamDevice: Boolean = false

    private var programId: Int = 0
    private var uTimeLoc: Int = -1
    private var uResLoc: Int = -1
    private var uHeavyLoc: Int = -1
    private var aPosLoc: Int = -1

    private var width: Int = 1
    private var height: Int = 1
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
        val vertShader = compileShader(GLES20.GL_VERTEX_SHADER, VERTEX_SHADER)
        val fragShader = compileShader(GLES20.GL_FRAGMENT_SHADER, FRAGMENT_SHADER)
        programId = GLES20.glCreateProgram().also { program ->
            GLES20.glAttachShader(program, vertShader)
            GLES20.glAttachShader(program, fragShader)
            GLES20.glLinkProgram(program)
        }
        aPosLoc = GLES20.glGetAttribLocation(programId, "aPosition")
        uTimeLoc = GLES20.glGetUniformLocation(programId, "uTime")
        uResLoc = GLES20.glGetUniformLocation(programId, "uResolution")
        uHeavyLoc = GLES20.glGetUniformLocation(programId, "uHeavy")
        startTimeMs = SystemClock.elapsedRealtime()
        lastFpsTimestampMs = startTimeMs
        framesSinceLastFps = 0
    }

    override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
        this.width = width.coerceAtLeast(1)
        this.height = height.coerceAtLeast(1)
        GLES20.glViewport(0, 0, this.width, this.height)
    }

    override fun onDrawFrame(gl: GL10?) {
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
        if (programId == 0) return

        val now = SystemClock.elapsedRealtime()
        val timeSec = (now - startTimeMs) / 1000f

        GLES20.glUseProgram(programId)
        GLES20.glUniform1f(uTimeLoc, timeSec)
        GLES20.glUniform2f(uResLoc, width.toFloat(), height.toFloat())
        val shaderLevel = when {
            !isHeavyMode -> 0.0f
            isLowRamDevice -> 0.5f
            else -> 1.0f
        }
        GLES20.glUniform1f(uHeavyLoc, shaderLevel)

        GLES20.glEnableVertexAttribArray(aPosLoc)
        GLES20.glVertexAttribPointer(aPosLoc, 2, GLES20.GL_FLOAT, false, 0, vertexBuffer)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        GLES20.glDisableVertexAttribArray(aPosLoc)

        framesSinceLastFps++
        val elapsed = now - lastFpsTimestampMs
        if (elapsed >= 500L) {
            val fps = (framesSinceLastFps * 1000f) / elapsed.toFloat()
            framesSinceLastFps = 0
            lastFpsTimestampMs = now
            onFpsUpdated(fps)
        }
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
            void main() {
                gl_Position = vec4(aPosition, 0.0, 1.0);
            }
        """

        // Iterative shader gives controllable real ALU load on mobile GPUs
        private const val FRAGMENT_SHADER = """
            precision highp float;
            uniform float uTime;
            uniform vec2 uResolution;
            uniform float uHeavy;

            void main() {
                vec2 uv = (gl_FragCoord.xy - 0.5 * uResolution) / min(uResolution.x, uResolution.y);
                vec2 z = uv * 1.45;
                float accum = 0.0;
                int maxIter = uHeavy > 0.8 ? 42 : (uHeavy > 0.2 ? 24 : 6);

                for (int i = 0; i < 42; i++) {
                    if (i >= maxIter) break;
                    float fi = float(i);
                    float a = uTime * 0.48 + fi * 0.29;
                    vec2 q = vec2(
                        sin(z.x * 1.85 + a) * cos(z.y * 1.72 - a) + z.x * 0.46,
                        cos(z.x * 1.62 - a) * sin(z.y * 1.88 + a) + z.y * 0.46
                    );
                    z = q + 0.14 * vec2(sin(q.y * 2.7 + fi), cos(q.x * 2.7 - fi));
                    float d = length(z);
                    accum += exp(-abs(d - 0.92) * 3.4) + 0.12 * abs(sin(d * 5.0 - uTime));
                }

                float norm = uHeavy > 0.8 ? 11.5 : (uHeavy > 0.2 ? 7.2 : 3.0);
                float intensity = clamp(accum / norm, 0.0, 1.0);
                vec3 bg = vec3(0.04, 0.06, 0.09);
                vec3 cyan = vec3(0.22, 0.74, 0.97);
                vec3 emerald = vec3(0.06, 0.73, 0.51);
                vec3 glow = mix(cyan, emerald, clamp(0.5 + 0.5 * sin(uTime * 0.8 + uv.x * 2.5), 0.0, 1.0));
                vec3 col = mix(bg, glow, intensity * 0.92);
                col += vec3(0.18, 0.35, 0.45) * pow(intensity, 3.0);

                // Subtle scanline grid for instrument feel
                float grid = smoothstep(0.97, 1.0, abs(sin(gl_FragCoord.y * 0.22))) * 0.06;
                gl_FragColor = vec4(col + vec3(grid * 0.5, grid, grid * 1.2), 1.0);
            }
        """
    }
}
