package com.jondude1.orbit.ar

import android.app.Activity
import android.content.Context
import android.opengl.GLES11Ext
import android.opengl.GLES20
import android.opengl.GLSurfaceView
import android.os.Build
import android.view.Surface
import android.view.WindowManager
import com.google.ar.core.ArCoreApk
import com.google.ar.core.Config
import com.google.ar.core.Coordinates2d
import com.google.ar.core.DepthPoint
import com.google.ar.core.Frame
import com.google.ar.core.Plane
import com.google.ar.core.Point
import com.google.ar.core.Session
import com.google.ar.core.TrackingFailureReason
import com.google.ar.core.TrackingState
import com.google.ar.core.exceptions.CameraNotAvailableException
import com.google.ar.core.exceptions.UnavailableDeviceNotCompatibleException
import com.google.ar.core.exceptions.UnavailableException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10

/** What the center of the screen is pointing at. */
enum class Aim { FLOOR, WALL, CEILING, OTHER }

data class Reticle(val at: World, val aim: Aim)

/** One camera frame's worth of what the overlay needs. */
data class ArFrame(
    val tracking: Boolean = false,
    val note: String? = "Starting the camera…",
    val viewProj: FloatArray? = null,
    val width: Int = 0,
    val height: Int = 0,
    /** Height of the floor in the camera's world, once a floor has been seen. */
    val floorY: Double? = null,
    /** Outlines of the floor the camera has found, to show it is working. */
    val floors: List<List<World>> = emptyList(),
    val reticle: Reticle? = null,
    val depth: Boolean = false,
) {
    override fun equals(other: Any?) = this === other
    override fun hashCode() = System.identityHashCode(this)
}

/** Whether this device can run ARCore, so the app only offers the camera where it works. */
object ArSupport {
    fun check(context: Context): ArCoreApk.Availability? =
        runCatching { ArCoreApk.getInstance().checkAvailability(context) }.getOrNull()

    fun usable(a: ArCoreApk.Availability?): Boolean = a?.isSupported == true

    /**
     * Makes sure Google Play Services for AR is installed and current. Returns
     * false while the Play Store is asking the person to install it.
     */
    fun ready(activity: Activity, askToInstall: Boolean): Boolean =
        ArCoreApk.getInstance().requestInstall(activity, askToInstall) == ArCoreApk.InstallStatus.INSTALLED
}

/**
 * Runs an ARCore session and draws the camera picture. Everything else is
 * drawn by Compose on top, from [frame].
 */
class ArEngine(private val context: Context) : GLSurfaceView.Renderer {
    private val _frame = MutableStateFlow(ArFrame())
    val frame: StateFlow<ArFrame> = _frame

    @Volatile private var session: Session? = null
    @Volatile private var textureSet = false
    private var viewW = 0
    private var viewH = 0
    @Volatile private var geometryChanged = false
    private val background = Background()
    private var floorY: Double? = null

    /** Opens the camera. Returns a sentence for the person when it can't. */
    fun resume(): String? {
        try {
            val s = session ?: Session(context).also { s ->
                val config = Config(s).apply {
                    planeFindingMode = Config.PlaneFindingMode.HORIZONTAL_AND_VERTICAL
                    focusMode = Config.FocusMode.AUTO
                    updateMode = Config.UpdateMode.LATEST_CAMERA_IMAGE
                    lightEstimationMode = Config.LightEstimationMode.DISABLED
                    if (s.isDepthModeSupported(Config.DepthMode.AUTOMATIC)) depthMode = Config.DepthMode.AUTOMATIC
                }
                s.configure(config)
                session = s
                textureSet = false
                geometryChanged = true
            }
            s.resume()
            return null
        } catch (e: UnavailableDeviceNotCompatibleException) {
            return "This device can't do room scanning."
        } catch (e: UnavailableException) {
            return "Google Play Services for AR isn't ready on this device."
        } catch (e: CameraNotAvailableException) {
            return "Another app is using the camera."
        } catch (e: SecurityException) {
            return "Orbit needs the camera to scan."
        } catch (e: Exception) {
            return "The camera didn't start (${e.javaClass.simpleName})."
        }
    }

    fun pause() {
        session?.pause()
    }

    fun close() {
        session?.close()
        session = null
    }

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        GLES20.glClearColor(0f, 0f, 0f, 1f)
        background.create()
        textureSet = false
    }

    override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
        GLES20.glViewport(0, 0, width, height)
        viewW = width
        viewH = height
        geometryChanged = true
    }

    @Suppress("DEPRECATION")
    private fun rotation(): Int =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) context.display?.rotation ?: Surface.ROTATION_0
        else (context.getSystemService(Context.WINDOW_SERVICE) as WindowManager).defaultDisplay.rotation

    override fun onDrawFrame(gl: GL10?) {
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT or GLES20.GL_DEPTH_BUFFER_BIT)
        val s = session ?: return
        if (!textureSet) {
            s.setCameraTextureName(background.texture)
            textureSet = true
        }
        if (geometryChanged && viewW > 0) {
            s.setDisplayGeometry(rotation(), viewW, viewH)
            geometryChanged = false
        }
        val frame: Frame = try {
            s.update()
        } catch (e: Exception) {
            return
        }
        background.draw(frame)
        val cam = frame.camera
        if (cam.trackingState != TrackingState.TRACKING) {
            _frame.value = ArFrame(
                tracking = false,
                note = when (cam.trackingFailureReason) {
                    TrackingFailureReason.INSUFFICIENT_LIGHT -> "Too dark. Turn a light on."
                    TrackingFailureReason.EXCESSIVE_MOTION -> "Move a little slower."
                    TrackingFailureReason.INSUFFICIENT_FEATURES -> "Point at something with more detail, like the floor's edge."
                    TrackingFailureReason.CAMERA_UNAVAILABLE -> "The camera isn't available."
                    else -> "Move the phone slowly to look around."
                },
                width = viewW,
                height = viewH,
                floorY = floorY,
            )
            return
        }
        val proj = FloatArray(16)
        val view = FloatArray(16)
        cam.getProjectionMatrix(proj, 0, 0.05f, 50f)
        cam.getViewMatrix(view, 0)

        // The floor is the lowest large level surface seen; a table is higher.
        val floors = ArrayList<List<World>>()
        var lowest: Double? = null
        for (p in s.getAllTrackables(Plane::class.java)) {
            if (p.trackingState != TrackingState.TRACKING || p.subsumedBy != null) continue
            if (p.type != Plane.Type.HORIZONTAL_UPWARD_FACING) continue
            val y = p.centerPose.ty().toDouble()
            if (p.extentX * p.extentZ > 0.3f && (lowest == null || y < lowest)) lowest = y
        }
        val low = lowest
        if (low != null) {
            val was = floorY
            floorY = if (was == null || low < was - 0.05) low else was * 0.9 + low * 0.1
        }
        val fy = floorY
        if (fy != null) {
            for (p in s.getAllTrackables(Plane::class.java)) {
                if (p.trackingState != TrackingState.TRACKING || p.subsumedBy != null || p.type != Plane.Type.HORIZONTAL_UPWARD_FACING) continue
                if (kotlin.math.abs(p.centerPose.ty() - fy) > 0.1) continue
                val poly = p.polygon
                val pts = ArrayList<World>()
                val pose = p.centerPose
                var i = 0
                while (i + 1 < poly.limit()) {
                    val w = pose.transformPoint(floatArrayOf(poly.get(i), 0f, poly.get(i + 1)))
                    pts += World(w[0].toDouble(), w[1].toDouble(), w[2].toDouble())
                    i += 2
                }
                if (pts.size >= 3) floors += pts
            }
        }

        val reticle = aim(frame, fy)
        _frame.value = ArFrame(
            tracking = true,
            note = if (fy == null) "Point at the floor and move the phone slowly." else null,
            viewProj = ArMath.multiply(proj, view),
            width = viewW,
            height = viewH,
            floorY = fy,
            floors = floors,
            reticle = reticle,
            depth = s.config.depthMode == Config.DepthMode.AUTOMATIC,
        )
    }

    private fun aim(frame: Frame, floorY: Double?): Reticle? {
        if (viewW == 0) return null
        val hits = frame.hitTest(viewW / 2f, viewH / 2f)
        for (h in hits) {
            val pose = h.hitPose
            val at = World(pose.tx().toDouble(), pose.ty().toDouble(), pose.tz().toDouble())
            val nearFloor = floorY != null && kotlin.math.abs(at.y - floorY) < 0.08
            when (val t = h.trackable) {
                is Plane -> {
                    if (!t.isPoseInPolygon(pose)) continue
                    return when (t.type) {
                        Plane.Type.HORIZONTAL_UPWARD_FACING -> Reticle(if (nearFloor) at.copy(y = floorY!!) else at, if (nearFloor || floorY == null) Aim.FLOOR else Aim.OTHER)
                        Plane.Type.VERTICAL -> Reticle(at, Aim.WALL)
                        Plane.Type.HORIZONTAL_DOWNWARD_FACING -> Reticle(at, Aim.CEILING)
                        else -> Reticle(at, Aim.OTHER)
                    }
                }
                is DepthPoint, is Point -> return Reticle(if (nearFloor) at.copy(y = floorY!!) else at, if (nearFloor) Aim.FLOOR else Aim.OTHER)
                else -> continue
            }
        }
        return null
    }

    /** Draws the camera picture behind everything. */
    private class Background {
        var texture = 0
        private var program = 0
        private var aPos = 0
        private var aTex = 0
        private val quad: FloatBuffer = buffer(floatArrayOf(-1f, -1f, 1f, -1f, -1f, 1f, 1f, 1f))
        private val uv: FloatBuffer = buffer(FloatArray(8))

        fun create() {
            val ids = IntArray(1)
            GLES20.glGenTextures(1, ids, 0)
            texture = ids[0]
            val target = GLES11Ext.GL_TEXTURE_EXTERNAL_OES
            GLES20.glBindTexture(target, texture)
            GLES20.glTexParameteri(target, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
            GLES20.glTexParameteri(target, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
            GLES20.glTexParameteri(target, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
            GLES20.glTexParameteri(target, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
            program = GLES20.glCreateProgram().also { p ->
                GLES20.glAttachShader(p, shader(GLES20.GL_VERTEX_SHADER, VERTEX))
                GLES20.glAttachShader(p, shader(GLES20.GL_FRAGMENT_SHADER, FRAGMENT))
                GLES20.glLinkProgram(p)
            }
            aPos = GLES20.glGetAttribLocation(program, "a_Position")
            aTex = GLES20.glGetAttribLocation(program, "a_TexCoord")
        }

        fun draw(frame: Frame) {
            if (frame.hasDisplayGeometryChanged()) {
                quad.position(0)
                uv.position(0)
                frame.transformCoordinates2d(Coordinates2d.OPENGL_NORMALIZED_DEVICE_COORDINATES, quad, Coordinates2d.TEXTURE_NORMALIZED, uv)
            }
            if (frame.timestamp == 0L) return
            quad.position(0)
            uv.position(0)
            GLES20.glDisable(GLES20.GL_DEPTH_TEST)
            GLES20.glDepthMask(false)
            GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
            GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, texture)
            GLES20.glUseProgram(program)
            GLES20.glVertexAttribPointer(aPos, 2, GLES20.GL_FLOAT, false, 0, quad)
            GLES20.glVertexAttribPointer(aTex, 2, GLES20.GL_FLOAT, false, 0, uv)
            GLES20.glEnableVertexAttribArray(aPos)
            GLES20.glEnableVertexAttribArray(aTex)
            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
            GLES20.glDisableVertexAttribArray(aPos)
            GLES20.glDisableVertexAttribArray(aTex)
            GLES20.glDepthMask(true)
            GLES20.glEnable(GLES20.GL_DEPTH_TEST)
        }

        private fun shader(type: Int, code: String): Int = GLES20.glCreateShader(type).also {
            GLES20.glShaderSource(it, code)
            GLES20.glCompileShader(it)
        }

        companion object {
            fun buffer(a: FloatArray): FloatBuffer =
                ByteBuffer.allocateDirect(a.size * 4).order(ByteOrder.nativeOrder()).asFloatBuffer().apply { put(a); position(0) }

            const val VERTEX = """
                attribute vec4 a_Position;
                attribute vec2 a_TexCoord;
                varying vec2 v_TexCoord;
                void main() {
                    gl_Position = a_Position;
                    v_TexCoord = a_TexCoord;
                }
            """
            const val FRAGMENT = """
                #extension GL_OES_EGL_image_external : require
                precision mediump float;
                varying vec2 v_TexCoord;
                uniform samplerExternalOES sTexture;
                void main() {
                    gl_FragColor = texture2D(sTexture, v_TexCoord);
                }
            """
        }
    }
}
