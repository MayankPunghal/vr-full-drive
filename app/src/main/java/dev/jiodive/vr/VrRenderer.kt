package dev.jiodive.vr

import android.graphics.SurfaceTexture
import android.opengl.GLES11Ext
import android.opengl.GLES20
import android.opengl.Matrix
import android.os.SystemClock
import com.google.cardboard.sdk.CardboardView
import com.google.cardboard.sdk.HeadTransform
import com.google.cardboard.sdk.Viewport
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import javax.microedition.khronos.egl.EGLConfig
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Draws a world-fixed (optionally curved) screen textured from a SurfaceTexture, plus a
 * head-locked reticle. Runs on Cardboard's GL thread, driven by display vsync.
 *
 * Fields marked @Volatile are written by the UI thread and read here, or the other way round.
 */
class VrRenderer(
    private val texWidth: Int,
    private val texHeight: Int,
    private val onSurfaceTexture: (SurfaceTexture) -> Unit,
) : CardboardView.Renderer {

    // Screen shape, metres. Set from UI thread, then meshDirty = true.
    @Volatile var screenWidth = 3f
    @Volatile var distance = 3f
    @Volatile var curve = 0.35f          // 0 = flat, 1 = max curvature (80 degree arc)
    @Volatile var meshDirty = true

    // Interaction state.
    @Volatile var recenterRequested = true
    @Volatile var dragging = false
    @Volatile var dwellProgress = 0f
    @Volatile var hitOk = false
    @Volatile var hitU = 0f
    @Volatile var hitV = 0f
    @Volatile var fps = 0
    // Gaze is low: at the bottom fifth of the screen or below it. Brings the controls back.
    @Volatile var lookingDown = false

    private var yaw = 0f
    private var pitch = 0f
    private var dragYawOffset = 0f
    private var dragPitchOffset = 0f
    private var wasDragging = false
    private var hitDistance = 3f
    private var modelInit = false

    private lateinit var surfaceTexture: SurfaceTexture
    @Volatile private var frameAvailable = false
    private var oesTex = 0
    private val stMatrix = FloatArray(16).also { Matrix.setIdentityM(it, 0) }

    private val headView = FloatArray(16)
    private val model = FloatArray(16)
    private val invModel = FloatArray(16)
    private val tmp = FloatArray(16)
    private val mvp = FloatArray(16)
    private val vec = FloatArray(4)
    private val localDir = FloatArray(4)

    private var screenProg = 0
    private var reticleProg = 0
    private var mesh: FloatBuffer? = null
    private var meshVerts = 0
    private val quad: FloatBuffer = floatBuffer(floatArrayOf(-1f, -1f, 1f, -1f, -1f, 1f, 1f, 1f))

    private var frames = 0
    private var fpsWindowStart = 0L

    override fun onSurfaceCreated(config: EGLConfig?) {
        GLES20.glClearColor(0.008f, 0.008f, 0.012f, 1f) // dark theatre
        screenProg = program(SCREEN_VS, SCREEN_FS)
        reticleProg = program(RETICLE_VS, RETICLE_FS)

        val t = IntArray(1)
        GLES20.glGenTextures(1, t, 0)
        oesTex = t[0]
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, oesTex)
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, 0)

        surfaceTexture = SurfaceTexture(oesTex).apply {
            setDefaultBufferSize(texWidth, texHeight)
            setOnFrameAvailableListener { frameAvailable = true }
        }
        onSurfaceTexture(surfaceTexture)
    }

    override fun onSurfaceChanged(width: Int, height: Int) {}

    override fun onNewFrame(headTransform: HeadTransform) {
        if (frameAvailable) {
            frameAvailable = false
            surfaceTexture.updateTexImage()
            surfaceTexture.getTransformMatrix(stMatrix)
        }
        System.arraycopy(headTransform.headView, 0, headView, 0, 16)

        // Gaze direction in world space: third row of the world->head rotation, negated.
        val dx = -headView[2]; val dy = -headView[6]; val dz = -headView[10]
        val headYaw = atan2(-dx, -dz)
        val headPitch = asin(dy.coerceIn(-1f, 1f))

        var modelDirty = !modelInit
        if (recenterRequested) {
            recenterRequested = false
            yaw = headYaw; pitch = headPitch.coerceIn(-0.6f, 0.6f); modelDirty = true
        }
        val drag = dragging
        if (drag && !wasDragging) { dragYawOffset = yaw - headYaw; dragPitchOffset = pitch - headPitch }
        if (drag) {
            yaw = headYaw + dragYawOffset
            pitch = (headPitch + dragPitchOffset).coerceIn(-1.2f, 1.2f)
            modelDirty = true
        }
        wasDragging = drag

        if (meshDirty) { meshDirty = false; buildMesh() }
        if (modelDirty) {
            modelInit = true
            Matrix.setIdentityM(model, 0)
            Matrix.rotateM(model, 0, Math.toDegrees(yaw.toDouble()).toFloat(), 0f, 1f, 0f)
            Matrix.rotateM(model, 0, Math.toDegrees(pitch.toDouble()).toFloat(), 1f, 0f, 0f)
            Matrix.invertM(invModel, 0, model, 0)
        }
        hitTest(dx, dy, dz)

        frames++
        val now = SystemClock.uptimeMillis()
        if (now - fpsWindowStart >= 1000) {
            fps = (frames * 1000 / (now - fpsWindowStart).coerceAtLeast(1)).toInt()
            frames = 0; fpsWindowStart = now
        }
    }


    override fun onDrawEye(eye: CardboardView.Eye) {
        GLES20.glDisable(GLES20.GL_DEPTH_TEST)
        GLES20.glDisable(GLES20.GL_CULL_FACE)
        eye.applyHeadView(headView)
        val proj = eye.getPerspective(0.05f, 100f)

        // Screen.
        Matrix.multiplyMM(tmp, 0, eye.eyeView, 0, model, 0)
        Matrix.multiplyMM(mvp, 0, proj, 0, tmp, 0)
        GLES20.glUseProgram(screenProg)
        GLES20.glUniformMatrix4fv(GLES20.glGetUniformLocation(screenProg, "uMvp"), 1, false, mvp, 0)
        GLES20.glUniformMatrix4fv(GLES20.glGetUniformLocation(screenProg, "uSt"), 1, false, stMatrix, 0)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, oesTex)
        GLES20.glUniform1i(GLES20.glGetUniformLocation(screenProg, "uTex"), 0)
        val m = mesh ?: return
        val aPos = GLES20.glGetAttribLocation(screenProg, "aPos")
        val aUv = GLES20.glGetAttribLocation(screenProg, "aUv")
        m.position(0)
        GLES20.glVertexAttribPointer(aPos, 3, GLES20.GL_FLOAT, false, 20, m)
        m.position(3)
        GLES20.glVertexAttribPointer(aUv, 2, GLES20.GL_FLOAT, false, 20, m)
        GLES20.glEnableVertexAttribArray(aPos)
        GLES20.glEnableVertexAttribArray(aUv)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, meshVerts)
        GLES20.glDisableVertexAttribArray(aPos)
        GLES20.glDisableVertexAttribArray(aUv)
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, 0)

        // Reticle: head-locked, placed on the screen surface so the eyes converge on it.
        val d = if (hitOk) hitDistance * 0.98f else distance
        val s = d * 0.009f
        Matrix.setIdentityM(tmp, 0)
        Matrix.translateM(tmp, 0, 0f, 0f, -d)
        Matrix.scaleM(tmp, 0, s, s, s)
        Matrix.multiplyMM(mvp, 0, eye.eyeFromHead, 0, tmp, 0)
        Matrix.multiplyMM(tmp, 0, proj, 0, mvp, 0)
        GLES20.glEnable(GLES20.GL_BLEND)
        GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE_MINUS_SRC_ALPHA)
        GLES20.glUseProgram(reticleProg)
        GLES20.glUniformMatrix4fv(GLES20.glGetUniformLocation(reticleProg, "uMvp"), 1, false, tmp, 0)
        GLES20.glUniform1f(GLES20.glGetUniformLocation(reticleProg, "uProg"), dwellProgress)
        GLES20.glUniform1f(GLES20.glGetUniformLocation(reticleProg, "uOn"), if (hitOk || dragging) 1f else 0.45f)
        val aQ = GLES20.glGetAttribLocation(reticleProg, "aPos")
        quad.position(0)
        GLES20.glVertexAttribPointer(aQ, 2, GLES20.GL_FLOAT, false, 8, quad)
        GLES20.glEnableVertexAttribArray(aQ)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        GLES20.glDisableVertexAttribArray(aQ)
        GLES20.glDisable(GLES20.GL_BLEND)
        GLES20.glUseProgram(0)
    }


    override fun onFinishFrame(viewport: Viewport?) {}

    override fun onRendererShutdown() {
        if (::surfaceTexture.isInitialized) surfaceTexture.release()
    }

    private fun screenHeight() = screenWidth * texHeight / texWidth

    /** Arc angle of the screen in radians; 0 means flat. */
    private fun arc() = curve.coerceIn(0f, 1f) * MAX_ARC

    private fun buildMesh() {
        val w = screenWidth; val h = screenHeight(); val d = distance; val theta = arc()
        val n = if (theta < 0.01f) 1 else SEGMENTS
        val r = if (theta < 0.01f) 0f else w / theta
        val data = FloatArray((n + 1) * 2 * 5)
        var k = 0
        for (i in 0..n) {
            val s = i.toFloat() / n - 0.5f
            val x: Float; val z: Float
            if (r == 0f) { x = s * w; z = -d } else {
                val phi = s * theta
                x = r * sin(phi); z = -d + r * (1 - cos(phi))
            }
            val u = s + 0.5f
            // Texture v: SurfaceTexture transform expects 1 = top of the image.
            data[k++] = x; data[k++] = h / 2; data[k++] = z; data[k++] = u; data[k++] = 1f
            data[k++] = x; data[k++] = -h / 2; data[k++] = z; data[k++] = u; data[k++] = 0f
        }
        mesh = floatBuffer(data)
        meshVerts = (n + 1) * 2
    }

    /** Intersects the gaze ray with the screen; writes hitOk/hitU/hitV (v measured from top). */
    private fun hitTest(dx: Float, dy: Float, dz: Float) {
        vec[0] = dx; vec[1] = dy; vec[2] = dz; vec[3] = 0f
        Matrix.multiplyMV(localDir, 0, invModel, 0, vec, 0)
        val lx = localDir[0]; val ly = localDir[1]; val lz = localDir[2]
        val w = screenWidth; val h = screenHeight(); val d = distance; val theta = arc()
        lookingDown = atan2(ly, sqrt(lx * lx + lz * lz)) < -atan2(h * 0.3f, d)
        val hit = screenHit(lx, ly, lz, w, h, d, theta)
        if (hit == null) { hitOk = false; return }
        hitU = hit[0]; hitV = hit[1]; hitDistance = hit[2]; hitOk = true
    }

    companion object {
        const val SEGMENTS = 64
        const val MAX_ARC = 1.4f // radians, about 80 degrees

        /**
         * Pure geometry, kept static so it can be unit-checked: ray from origin along (lx,ly,lz)
         * in screen-local space against a screen of width w, height h, centred at distance d,
         * curved into an arc of theta radians (0 = flat). Returns [u, vFromTop, t] or null.
         */
        fun screenHit(lx: Float, ly: Float, lz: Float, w: Float, h: Float, d: Float, theta: Float): FloatArray? {
            val u: Float; val t: Float; val py: Float
            if (theta < 0.01f) {
                if (lz >= -1e-4f) return null
                t = -d / lz
                u = t * lx / w + 0.5f
                py = t * ly
            } else {
                val r = w / theta
                val zc = -d + r
                val a = lx * lx + lz * lz
                if (a < 1e-8f) return null
                val b = -2f * lz * zc
                val c = zc * zc - r * r
                val disc = b * b - 4 * a * c
                if (disc < 0) return null
                t = (-b + sqrt(disc)) / (2 * a)
                if (t <= 0) return null
                val px = t * lx; val pz = t * lz
                val phi = atan2(px, -(pz - zc))
                u = phi / theta + 0.5f
                py = t * ly
            }
            val v = 0.5f - py / h
            if (u !in 0f..1f || v !in 0f..1f) return null
            return floatArrayOf(u, v, t)
        }

        private fun floatBuffer(a: FloatArray): FloatBuffer =
            ByteBuffer.allocateDirect(a.size * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()
                .apply { put(a); position(0) }

        private fun shader(type: Int, src: String): Int {
            val s = GLES20.glCreateShader(type)
            GLES20.glShaderSource(s, src)
            GLES20.glCompileShader(s)
            val ok = IntArray(1)
            GLES20.glGetShaderiv(s, GLES20.GL_COMPILE_STATUS, ok, 0)
            check(ok[0] != 0) { "Shader compile failed: " + GLES20.glGetShaderInfoLog(s) }
            return s
        }

        private fun program(vs: String, fs: String): Int {
            val p = GLES20.glCreateProgram()
            GLES20.glAttachShader(p, shader(GLES20.GL_VERTEX_SHADER, vs))
            GLES20.glAttachShader(p, shader(GLES20.GL_FRAGMENT_SHADER, fs))
            GLES20.glLinkProgram(p)
            val ok = IntArray(1)
            GLES20.glGetProgramiv(p, GLES20.GL_LINK_STATUS, ok, 0)
            check(ok[0] != 0) { "Program link failed: " + GLES20.glGetProgramInfoLog(p) }
            return p
        }

        private const val SCREEN_VS = """
            uniform mat4 uMvp; uniform mat4 uSt;
            attribute vec4 aPos; attribute vec2 aUv; varying vec2 vUv;
            void main() { gl_Position = uMvp * aPos; vUv = (uSt * vec4(aUv, 0.0, 1.0)).xy; }
        """
        private const val SCREEN_FS = """
            #extension GL_OES_EGL_image_external : require
            precision mediump float;
            uniform samplerExternalOES uTex; varying vec2 vUv;
            void main() { gl_FragColor = texture2D(uTex, vUv); }
        """
        private const val RETICLE_VS = """
            uniform mat4 uMvp; attribute vec2 aPos; varying vec2 vP;
            void main() { vP = aPos; gl_Position = uMvp * vec4(aPos, 0.0, 1.0); }
        """
        private const val RETICLE_FS = """
            precision mediump float;
            varying vec2 vP; uniform float uProg; uniform float uOn;
            void main() {
                float r = length(vP);
                vec4 c = vec4(0.0);
                if (r < 0.30) c = vec4(vec3(uOn), 1.0);
                else if (r < 0.42) c = vec4(0.0, 0.0, 0.0, 0.6);
                float ang = atan(vP.x, vP.y) / 6.2831853 + 0.5;
                if (uProg > 0.0 && r > 0.62 && r < 0.92 && ang < uProg) c = vec4(0.2, 0.8, 1.0, 1.0);
                if (c.a == 0.0) discard;
                gl_FragColor = c;
            }
        """
    }
}
