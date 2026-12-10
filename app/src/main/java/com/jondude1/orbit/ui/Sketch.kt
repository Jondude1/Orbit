package com.jondude1.orbit.ui

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties

private const val STROKE_PX = 6f

/**
 * A quick sketch pad. Works with a finger or the S Pen; once the pen
 * touches the page, finger and palm touches are ignored so a resting hand
 * doesn't draw.
 */
@Composable
fun SketchDialog(onDismiss: () -> Unit, onSave: (Bitmap) -> Unit) {
    val strokes = remember { mutableStateListOf<List<Offset>>() }
    var current by remember { mutableStateOf<List<Offset>>(emptyList()) }
    var penSeen by remember { mutableStateOf(false) }
    var size by remember { mutableStateOf(IntSize.Zero) }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(color = MaterialTheme.colorScheme.surfaceContainerHigh, modifier = Modifier.fillMaxSize()) {
            Column(Modifier.fillMaxSize().padding(16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Sketch it", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                    TextButton(onClick = { if (strokes.isNotEmpty()) strokes.removeAt(strokes.lastIndex) }, enabled = strokes.isNotEmpty()) { Text("Undo") }
                    TextButton(onClick = { strokes.clear() }, enabled = strokes.isNotEmpty()) { Text("Clear") }
                    TextButton(onClick = onDismiss) { Text("Cancel") }
                    TextButton(
                        onClick = { onSave(render(strokes, size)) },
                        enabled = strokes.isNotEmpty() && size.width > 0,
                    ) { Text("Use sketch") }
                }
                Box(
                    Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .padding(top = 8.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(Color.White)
                        .onSizeChanged { size = it }
                        .pointerInput(Unit) {
                            awaitPointerEventScope {
                                while (true) {
                                    val event = awaitPointerEvent()
                                    val change = event.changes.firstOrNull() ?: continue
                                    val isPen = change.type == PointerType.Stylus || change.type == PointerType.Eraser
                                    if (isPen) penSeen = true
                                    if (penSeen && !isPen) continue
                                    when {
                                        change.pressed && !change.previousPressed -> current = listOf(change.position)
                                        change.pressed -> current = current + change.position
                                        change.previousPressed -> {
                                            if (current.isNotEmpty()) strokes.add(current + change.position)
                                            current = emptyList()
                                        }
                                    }
                                    change.consume()
                                }
                            }
                        },
                ) {
                    Canvas(Modifier.fillMaxSize()) {
                        (strokes + listOf(current)).forEach { pts ->
                            if (pts.isEmpty()) return@forEach
                            drawPath(pathOf(pts), Color.Black, style = Stroke(STROKE_PX, cap = StrokeCap.Round, join = StrokeJoin.Round))
                        }
                    }
                }
            }
        }
    }
}

private fun pathOf(pts: List<Offset>): Path = Path().apply {
    moveTo(pts.first().x, pts.first().y)
    if (pts.size == 1) lineTo(pts.first().x + 0.1f, pts.first().y) else pts.drop(1).forEach { lineTo(it.x, it.y) }
}

/** Draws the strokes onto a white bitmap the size of the pad. */
private fun render(strokes: List<List<Offset>>, size: IntSize): Bitmap {
    val bmp = Bitmap.createBitmap(size.width, size.height, Bitmap.Config.ARGB_8888)
    val canvas = android.graphics.Canvas(bmp)
    canvas.drawColor(android.graphics.Color.WHITE)
    val paint = android.graphics.Paint().apply {
        color = android.graphics.Color.BLACK
        style = android.graphics.Paint.Style.STROKE
        strokeWidth = STROKE_PX
        strokeCap = android.graphics.Paint.Cap.ROUND
        strokeJoin = android.graphics.Paint.Join.ROUND
        isAntiAlias = true
    }
    strokes.filter { it.isNotEmpty() }.forEach { pts ->
        val p = android.graphics.Path()
        p.moveTo(pts.first().x, pts.first().y)
        if (pts.size == 1) p.lineTo(pts.first().x + 0.1f, pts.first().y) else pts.drop(1).forEach { p.lineTo(it.x, it.y) }
        canvas.drawPath(p, paint)
    }
    return bmp
}
