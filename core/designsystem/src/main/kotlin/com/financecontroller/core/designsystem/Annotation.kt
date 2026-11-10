package com.financecontroller.core.designsystem

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp

/** Strokes are stored in coordinates normalised to the layer size, so they scale across devices. */
object StrokeCodec {
    fun encode(strokes: List<List<Offset>>): String = strokes.joinToString("|") { stroke ->
        stroke.joinToString(";") { point -> "${point.x},${point.y}" }
    }

    fun decode(encoded: String?): List<List<Offset>> {
        if (encoded.isNullOrBlank()) return emptyList()
        return encoded.split('|').mapNotNull { stroke ->
            stroke.split(';').mapNotNull { point ->
                val parts = point.split(',')
                val x = parts.getOrNull(0)?.toFloatOrNull()
                val y = parts.getOrNull(1)?.toFloatOrNull()
                if (x != null && y != null) Offset(x, y) else null
            }.takeIf { it.isNotEmpty() }
        }
    }
}

/**
 * Transparent drawing layer for S Pen notes over charts and reports. While [enabled] it takes
 * stylus (and finger) input; the S Pen eraser end removes the strokes it touches.
 * When disabled it only renders and lets every pointer through.
 */
@Composable
fun AnnotationLayer(
    strokes: List<List<Offset>>,
    enabled: Boolean,
    onStrokesChange: (List<List<Offset>>) -> Unit,
    modifier: Modifier = Modifier,
    color: Color = OneUi.Warning,
) {
    val currentStrokes by rememberUpdatedState(strokes)
    val currentOnChange by rememberUpdatedState(onStrokesChange)
    var inProgress by remember { mutableStateOf<List<Offset>>(emptyList()) }

    val input = if (enabled) {
        Modifier.pointerInput(Unit) {
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false)
                down.consume()
                val erasing = down.type == PointerType.Eraser
                val width = size.width.toFloat().coerceAtLeast(1f)
                val height = size.height.toFloat().coerceAtLeast(1f)
                fun normalised(position: Offset) = Offset(position.x / width, position.y / height)

                fun erase(position: Offset) {
                    val radius = 24.dp.toPx()
                    val remaining = currentStrokes.filterNot { stroke ->
                        stroke.any { point -> (Offset(point.x * width, point.y * height) - position).getDistance() < radius }
                    }
                    if (remaining.size != currentStrokes.size) currentOnChange(remaining)
                }

                if (erasing) erase(down.position) else inProgress = listOf(normalised(down.position))
                while (true) {
                    val event = awaitPointerEvent()
                    val change = event.changes.firstOrNull { it.id == down.id } ?: break
                    if (!change.pressed) break
                    change.consume()
                    if (erasing) erase(change.position) else inProgress = inProgress + normalised(change.position)
                }
                if (!erasing && inProgress.isNotEmpty()) currentOnChange(currentStrokes + listOf(inProgress))
                inProgress = emptyList()
            }
        }
    } else {
        Modifier
    }

    Canvas(modifier = modifier.fillMaxSize().then(input)) {
        val style = Stroke(width = 3.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
        fun draw(stroke: List<Offset>) {
            if (stroke.size == 1) {
                drawCircle(color, radius = 2.dp.toPx(), center = Offset(stroke[0].x * size.width, stroke[0].y * size.height))
                return
            }
            val path = Path()
            stroke.forEachIndexed { index, point ->
                val x = point.x * size.width
                val y = point.y * size.height
                if (index == 0) path.moveTo(x, y) else path.lineTo(x, y)
            }
            drawPath(path, color, style = style)
        }
        strokes.forEach(::draw)
        if (inProgress.isNotEmpty()) draw(inProgress)
    }
}
