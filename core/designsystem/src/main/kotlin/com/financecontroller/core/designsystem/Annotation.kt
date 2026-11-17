package com.financecontroller.core.designsystem

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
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
import androidx.compose.ui.input.pointer.PointerButtons
import androidx.compose.ui.input.pointer.PointerEvent
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.isPressed
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.res.stringResource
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

/** What a finger or the pen tip does on the annotation layer. */
enum class AnnotationTool { PEN, ERASER }

/**
 * Transparent drawing layer for notes over charts and reports. While [enabled] it takes finger
 * and stylus input with the chosen [tool]. Like in Samsung Notes, the S Pen erases while its side
 * button is held or when its eraser end is used, whatever tool is selected.
 * When disabled it only renders and lets every pointer through.
 */
@Composable
fun AnnotationLayer(
    strokes: List<List<Offset>>,
    enabled: Boolean,
    onStrokesChange: (List<List<Offset>>) -> Unit,
    modifier: Modifier = Modifier,
    tool: AnnotationTool = AnnotationTool.PEN,
    color: Color = OneUi.Warning,
) {
    val currentStrokes by rememberUpdatedState(strokes)
    val currentOnChange by rememberUpdatedState(onStrokesChange)
    val currentTool by rememberUpdatedState(tool)
    var inProgress by remember { mutableStateOf<List<Offset>>(emptyList()) }

    val input = if (enabled) {
        Modifier.pointerInput(Unit) {
            awaitEachGesture {
                val first = awaitPointerEvent()
                val down = first.changes.firstOrNull { it.pressed && !it.previousPressed } ?: return@awaitEachGesture
                down.consume()
                val width = size.width.toFloat().coerceAtLeast(1f)
                val height = size.height.toFloat().coerceAtLeast(1f)
                fun normalised(position: Offset) = Offset(position.x / width, position.y / height)
                fun erasing(event: PointerEvent, type: PointerType): Boolean =
                    currentTool == AnnotationTool.ERASER || type == PointerType.Eraser ||
                        (type == PointerType.Stylus && event.buttons.stylusButtonPressed())

                var stroke = emptyList<Offset>()
                fun flush() {
                    if (stroke.isNotEmpty()) {
                        currentOnChange(currentStrokes + listOf(stroke))
                        stroke = emptyList()
                        inProgress = emptyList()
                    }
                }
                fun erase(position: Offset) {
                    val radius = 20.dp.toPx()
                    val remaining = currentStrokes.filterNot { line ->
                        line.any { point -> (Offset(point.x * width, point.y * height) - position).getDistance() < radius }
                    }
                    if (remaining.size != currentStrokes.size) currentOnChange(remaining)
                }
                fun step(event: PointerEvent, position: Offset) {
                    if (erasing(event, down.type)) {
                        // Holding the pen button mid-stroke ends the line and starts erasing.
                        flush()
                        erase(position)
                    } else {
                        stroke = stroke + normalised(position)
                        inProgress = stroke
                    }
                }

                step(first, down.position)
                while (true) {
                    val event = awaitPointerEvent()
                    val change = event.changes.firstOrNull { it.id == down.id } ?: break
                    if (!change.pressed) break
                    change.consume()
                    step(event, change.position)
                }
                flush()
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

/** The S Pen side button arrives as the stylus primary button (reported by Compose as the secondary one). */
private fun PointerButtons.stylusButtonPressed(): Boolean =
    isSecondaryPressed || isPressed(STYLUS_PRIMARY_BIT) || isPressed(STYLUS_SECONDARY_BIT)

private const val STYLUS_PRIMARY_BIT = 5 // MotionEvent.BUTTON_STYLUS_PRIMARY = 1 shl 5
private const val STYLUS_SECONDARY_BIT = 6 // MotionEvent.BUTTON_STYLUS_SECONDARY = 1 shl 6

/**
 * Switch for the notes mode with its tools. Collapsed it is a single chip; open it offers pen,
 * eraser, undo and clear, so notes work with a finger as well as with the S Pen.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AnnotationToolbar(
    annotating: Boolean,
    onAnnotatingChange: (Boolean) -> Unit,
    tool: AnnotationTool,
    onToolChange: (AnnotationTool) -> Unit,
    strokes: List<List<Offset>>,
    onStrokesChange: (List<List<Offset>>) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier) {
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        SelectableChip(
            text = stringResource(if (annotating) R.string.notes_done else R.string.annotate),
            selected = annotating,
            onClick = { onAnnotatingChange(!annotating) },
            selectedColor = OneUi.Warning,
        )
        if (annotating) {
            SelectableChip(stringResource(R.string.notes_pen), tool == AnnotationTool.PEN, { onToolChange(AnnotationTool.PEN) }, selectedColor = OneUi.Warning)
            SelectableChip(stringResource(R.string.notes_eraser), tool == AnnotationTool.ERASER, { onToolChange(AnnotationTool.ERASER) }, selectedColor = OneUi.Warning)
            if (strokes.isNotEmpty()) {
                SelectableChip(stringResource(R.string.notes_undo), false, { onStrokesChange(strokes.dropLast(1)) })
                SelectableChip(stringResource(R.string.clear_notes), false, { onStrokesChange(emptyList()) })
            }
        }
    }
    if (annotating) {
        Text(
            stringResource(R.string.notes_hint),
            style = MaterialTheme.typography.bodySmall,
            color = OneUi.OnSurfaceDim,
            modifier = Modifier.padding(top = 4.dp),
        )
    }
    }
}
