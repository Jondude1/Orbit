package com.jondude1.orbit.ar

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.PackageManager
import android.opengl.GLSurfaceView
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import kotlinx.coroutines.delay

fun Context.findActivity(): Activity? {
    var c: Context? = this
    while (c is ContextWrapper) {
        if (c is Activity) return c
        c = c.baseContext
    }
    return null
}

/** True once this device is known to run ARCore; the camera buttons only show then. */
@Composable
fun rememberArSupported(): Boolean {
    val context = LocalContext.current
    val supported by produceState(false) {
        repeat(10) {
            val a = ArSupport.check(context)
            if (a != null && !a.isTransient) {
                value = ArSupport.usable(a)
                return@produceState
            }
            delay(400)
        }
    }
    return supported
}

/**
 * The live camera with ARCore running, full size. Asks for the camera and for
 * Google Play Services for AR first when needed. [content] draws on top.
 */
@Composable
fun ArCamera(engine: ArEngine, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val context = LocalContext.current
    val activity = remember(context) { context.findActivity() }
    var granted by remember {
        mutableStateOf(ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED)
    }
    var asked by remember { mutableStateOf(false) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        granted = ok
        asked = true
    }
    LaunchedEffect(Unit) { if (!granted) ask.launch(Manifest.permission.CAMERA) }

    if (!granted) {
        Message(
            if (asked) "Orbit needs the camera to scan the room. You can allow it in the phone's settings for Orbit." else "Orbit needs the camera to scan the room.",
            if (asked) null else ("Allow the camera" to { ask.launch(Manifest.permission.CAMERA) }),
        )
        return
    }

    var installAsked by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<String?>(null) }
    var running by remember { mutableStateOf(false) }
    val view = remember { mutableStateOf<GLSurfaceView?>(null) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle

    fun start() {
        val act = activity ?: run { problem = "The camera can't start here."; return }
        val ready = try {
            ArSupport.ready(act, askToInstall = !installAsked)
        } catch (e: Exception) {
            problem = "Google Play Services for AR isn't installed. It's free in the Play Store."
            return
        }
        installAsked = true
        if (!ready) return
        problem = engine.resume()
        running = problem == null
        if (running) view.value?.onResume()
    }

    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, e ->
            when (e) {
                Lifecycle.Event.ON_RESUME -> start()
                Lifecycle.Event.ON_PAUSE -> {
                    view.value?.onPause()
                    engine.pause()
                    running = false
                }
                else -> Unit
            }
        }
        lifecycle.addObserver(observer)
        if (lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) start()
        onDispose {
            lifecycle.removeObserver(observer)
            view.value?.onPause()
            engine.pause()
            engine.close()
        }
    }

    Box(modifier) {
        AndroidView(
            factory = { ctx ->
                GLSurfaceView(ctx).apply {
                    preserveEGLContextOnPause = true
                    setEGLContextClientVersion(2)
                    setEGLConfigChooser(8, 8, 8, 8, 16, 0)
                    setRenderer(engine)
                    renderMode = GLSurfaceView.RENDERMODE_CONTINUOUSLY
                    view.value = this
                    if (running) onResume()
                }
            },
            modifier = Modifier.fillMaxSize(),
        )
        problem?.let { Message(it, "Try again" to { start() }) } ?: content()
    }
}

@Composable
private fun Message(text: String, action: Pair<String, () -> Unit>?) {
    Box(Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Text(text, style = MaterialTheme.typography.titleMedium, color = Color.White)
            action?.let { (label, go) -> Button(onClick = go) { Text(label) } }
        }
    }
}

// ---- Drawing on top of the camera -----------------------------------------------------

/** Projects world points for one frame. */
class ArPainter(private val frame: ArFrame) {
    private val vp = frame.viewProj
    private val w = frame.width.toFloat()
    private val h = frame.height.toFloat()

    fun at(p: World): Offset? {
        val m = vp ?: return null
        val s = ArMath.project(m, p, w, h) ?: return null
        return Offset(s.x, s.y)
    }

    fun depth(p: World): Float? = vp?.let { ArMath.project(it, p, w, h)?.depth }

    fun DrawScope.line(a: World, b: World, color: Color, width: Float = 4f) {
        val pa = at(a) ?: return
        val pb = at(b) ?: return
        drawLine(color, pa, pb, width)
    }

    fun DrawScope.polygon(pts: List<World>, fill: Color?, stroke: Color?, width: Float = 3f) {
        val s = pts.map { at(it) ?: return }
        if (s.size < 3) return
        val path = Path().apply {
            moveTo(s[0].x, s[0].y)
            s.drop(1).forEach { lineTo(it.x, it.y) }
            close()
        }
        fill?.let { drawPath(path, it) }
        stroke?.let { drawPath(path, it, style = Stroke(width)) }
    }

    fun DrawScope.dot(p: World, color: Color, radius: Float = 10f) {
        at(p)?.let {
            drawCircle(Color.Black.copy(alpha = 0.5f), radius + 3f, it)
            drawCircle(color, radius, it)
        }
    }

    fun DrawScope.label(measurer: TextMeasurer, text: String, p: World, color: Color = Color.White) {
        val at = at(p) ?: return
        val layout = measurer.measure(text, TextStyle(color = color, fontSize = 14.sp))
        val tl = Offset(at.x - layout.size.width / 2f, at.y - layout.size.height / 2f)
        drawRect(Color.Black.copy(alpha = 0.55f), tl - Offset(8f, 4f), androidx.compose.ui.geometry.Size(layout.size.width + 16f, layout.size.height + 8f))
        drawText(layout, topLeft = tl)
    }

    /**
     * A box standing on the floor: [footprint] corners (world, at its bottom),
     * [bottom] and [top] heights in meters above the camera's origin.
     */
    fun DrawScope.box(footprint: List<World>, bottom: Double, top: Double, fill: Color, edge: Color, width: Float = 3f) {
        if (footprint.size < 3) return
        val lo = footprint.map { it.copy(y = bottom) }
        val hi = footprint.map { it.copy(y = top) }
        val faces = ArrayList<List<World>>()
        faces += lo
        faces += hi
        for (i in footprint.indices) {
            val j = (i + 1) % footprint.size
            faces += listOf(lo[i], lo[j], hi[j], hi[i])
        }
        faces.mapNotNull { f -> f.map { depth(it) ?: return@mapNotNull null }.average().let { d -> f to d } }
            .sortedByDescending { it.second }
            .forEach { (f, _) -> polygon(f, fill, edge, width) }
    }

    /** The aiming cross in the middle of the screen. */
    fun DrawScope.crosshair(color: Color) {
        val c = Offset(size.width / 2, size.height / 2)
        drawCircle(Color.Black.copy(alpha = 0.4f), 22f, c, style = Stroke(7f))
        drawCircle(color, 22f, c, style = Stroke(3f))
        drawLine(color, c - Offset(34f, 0f), c - Offset(12f, 0f), 3f)
        drawLine(color, c + Offset(12f, 0f), c + Offset(34f, 0f), 3f)
        drawLine(color, c - Offset(0f, 34f), c - Offset(0f, 12f), 3f)
        drawLine(color, c + Offset(0f, 12f), c + Offset(0f, 34f), 3f)
    }
}
