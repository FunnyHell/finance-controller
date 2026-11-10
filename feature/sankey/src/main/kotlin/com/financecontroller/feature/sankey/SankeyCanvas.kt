package com.financecontroller.feature.sankey

import androidx.compose.animation.core.AnimationState
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.animateDecay
import androidx.compose.animation.core.exponentialDecay
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.financecontroller.core.designsystem.OneUi
import com.financecontroller.core.domain.sankey.NodeBox
import com.financecontroller.core.domain.sankey.Ribbon
import com.financecontroller.core.domain.sankey.SankeyGraph
import com.financecontroller.core.domain.sankey.SankeyLayoutEngine
import com.financecontroller.core.domain.sankey.SankeyLayoutParams
import com.financecontroller.core.domain.sankey.SankeyLayoutResult
import com.financecontroller.core.domain.util.Money
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

private const val MIN_SCALE = 1f
private const val MAX_SCALE = 3f

private const val ALPHA_SOURCE = 0.5f
private const val ALPHA_TARGET = 0.35f
private const val ALPHA_HIGHLIGHT = 0.8f
private const val ALPHA_DIMMED = 0.1f

/**
 * Sankey diagram drawn directly on a Compose Canvas.
 *
 * Touch: tap a node to highlight everything upstream and downstream of it, drag to pan with
 * inertia, pinch to zoom between 1× and 3×. S Pen hover (Air View) and mouse hover show a
 * tooltip for the node or ribbon under the pointer without selecting anything.
 */
@Composable
fun SankeyCanvas(
    graph: SankeyGraph,
    currency: String,
    selectedNodeId: String?,
    breakdown: Map<String, List<String>>,
    onSelectNode: (String?) -> Unit,
    modifier: Modifier = Modifier,
    gesturesEnabled: Boolean = true,
) {
    val density = LocalDensity.current
    val textMeasurer = rememberTextMeasurer()
    val scope = rememberCoroutineScope()
    val currentOnSelect by rememberUpdatedState(onSelectNode)

    var canvasSize by remember { mutableStateOf(IntSize.Zero) }
    var scale by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }
    var hover by remember { mutableStateOf<Offset?>(null) }
    var flingJob by remember { mutableStateOf<Job?>(null) }

    val labelWidthPx = with(density) { 92.dp.toPx() }
    val layout = remember(graph, canvasSize, density) {
        if (canvasSize.width == 0 || canvasSize.height == 0) {
            SankeyLayoutResult.EMPTY
        } else {
            with(density) {
                SankeyLayoutEngine.layout(
                    graph,
                    SankeyLayoutParams(
                        width = canvasSize.width.toFloat(),
                        height = canvasSize.height.toFloat(),
                        paddingLeft = 12.dp.toPx(),
                        paddingRight = 100.dp.toPx(),
                        paddingTop = 16.dp.toPx(),
                        paddingBottom = 16.dp.toPx(),
                        nodeWidth = 24.dp.toPx(),
                        nodeGap = 12.dp.toPx(),
                        minNodeHeight = 16.dp.toPx(),
                    ),
                )
            }
        }
    }
    val ribbonPaths = remember(layout) { layout.ribbons.map { it to ribbonPath(it) } }
    val labelStyle = remember { TextStyle(color = OneUi.OnSurface, fontSize = 11.sp, fontWeight = FontWeight.Medium, lineHeight = 13.sp) }
    val labels: Map<String, TextLayoutResult> = remember(layout, currency) {
        layout.nodes.associate { box ->
            box.node.id to textMeasurer.measure(
                text = box.node.label + "\n" + Money.formatCompact(box.valueMinor, currency),
                style = labelStyle,
                overflow = TextOverflow.Ellipsis,
                maxLines = 2,
                constraints = Constraints(maxWidth = labelWidthPx.toInt()),
            )
        }
    }
    val connectedNodes = remember(graph, selectedNodeId) { selectedNodeId?.let { SankeyLayoutEngine.connectedNodes(graph, it) } }
    val connectedLinks = remember(graph, selectedNodeId) { selectedNodeId?.let { SankeyLayoutEngine.connectedLinks(graph, it) } }

    fun clamp(candidate: Offset, forScale: Float): Offset {
        val minX = canvasSize.width * (1f - forScale)
        val minY = canvasSize.height * (1f - forScale)
        return Offset(candidate.x.coerceIn(minX, 0f), candidate.y.coerceIn(minY, 0f))
    }

    fun toContent(point: Offset): Offset = (point - offset) / scale

    val hoverInput = Modifier.pointerInput(Unit) {
        awaitPointerEventScope {
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                val change = event.changes.firstOrNull()
                when (event.type) {
                    PointerEventType.Enter, PointerEventType.Move -> {
                        val hovering = change != null && !change.pressed &&
                            (change.type == PointerType.Stylus || change.type == PointerType.Mouse)
                        hover = if (hovering) change?.position else null
                    }
                    PointerEventType.Exit, PointerEventType.Press -> hover = null
                    else -> Unit
                }
            }
        }
    }

    val gestureInput = if (!gesturesEnabled) {
        Modifier
    } else {
        Modifier.pointerInput(layout) {
            val tapSlop = 10.dp.toPx()
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false)
                flingJob?.cancel()
                val tracker = VelocityTracker()
                tracker.addPosition(down.uptimeMillis, down.position)
                var moved = false
                var multiTouch = false
                var totalPan = Offset.Zero
                while (true) {
                    val event = awaitPointerEvent()
                    val pressed = event.changes.filter { it.pressed }
                    if (pressed.isEmpty()) break
                    if (pressed.size > 1) multiTouch = true
                    val zoom = event.calculateZoom()
                    val pan = event.calculatePan()
                    totalPan += pan
                    if (!moved && (totalPan.getDistance() > viewConfiguration.touchSlop || zoom != 1f)) moved = true
                    if (moved) {
                        val centroid = event.calculateCentroid(useCurrent = false).takeIf { it != Offset.Unspecified } ?: Offset.Zero
                        val newScale = (scale * zoom).coerceIn(MIN_SCALE, MAX_SCALE)
                        val applied = newScale / scale
                        offset = clamp(centroid - (centroid - offset) * applied + pan, newScale)
                        scale = newScale
                        event.changes.forEach { if (it.positionChanged()) it.consume() }
                    }
                    pressed.firstOrNull { it.id == down.id }?.let { tracker.addPosition(it.uptimeMillis, it.position) }
                }
                if (!moved) {
                    val point = toContent(down.position)
                    val hit = layout.nodes.firstOrNull { it.contains(point.x, point.y, tapSlop / scale) }
                    currentOnSelect(hit?.node?.id)
                } else if (!multiTouch) {
                    val velocity = tracker.calculateVelocity()
                    flingJob = scope.launch {
                        var last = Offset.Zero
                        AnimationState(
                            typeConverter = Offset.VectorConverter,
                            initialValue = Offset.Zero,
                            initialVelocity = Offset(velocity.x, velocity.y),
                        ).animateDecay(exponentialDecay(frictionMultiplier = 1.6f)) {
                            val delta = value - last
                            last = value
                            offset = clamp(offset + delta, scale)
                        }
                    }
                }
            }
        }
    }

    Canvas(
        modifier = modifier
            .onSizeChanged { canvasSize = it }
            .clipToBounds()
            .then(hoverInput)
            .then(gestureInput),
    ) {
        val hoverPoint = hover?.let(::toContent)
        val hoveredNode = hoverPoint?.let { p -> layout.nodes.firstOrNull { it.contains(p.x, p.y) } }
        val hoveredRibbon = if (hoveredNode == null) hoverPoint?.let { p -> layout.ribbons.lastOrNull { it.contains(p.x, p.y) } } else null

        withTransform({
            translate(offset.x, offset.y)
            this.scale(scale, scale, pivot = Offset.Zero)
        }) {
            ribbonPaths.forEach { (ribbon, path) ->
                val related = connectedLinks?.contains(ribbon.link)
                val (startAlpha, endAlpha) = when {
                    ribbon === hoveredRibbon -> ALPHA_HIGHLIGHT to ALPHA_HIGHLIGHT
                    related == null -> ALPHA_SOURCE to ALPHA_TARGET
                    related == true -> ALPHA_HIGHLIGHT to ALPHA_HIGHLIGHT
                    else -> ALPHA_DIMMED to ALPHA_DIMMED
                }
                drawPath(
                    path = path,
                    brush = Brush.horizontalGradient(
                        colors = listOf(
                            Color(ribbon.sourceColorArgb).copy(alpha = startAlpha),
                            Color(ribbon.targetColorArgb).copy(alpha = endAlpha),
                        ),
                        startX = ribbon.srcX,
                        endX = ribbon.dstX,
                    ),
                )
            }
            val corner = CornerRadius(5.dp.toPx())
            layout.nodes.forEach { box ->
                val dimmed = connectedNodes != null && box.node.id !in connectedNodes
                val alpha = if (dimmed) ALPHA_DIMMED else 1f
                drawRoundRect(
                    color = Color(box.node.colorArgb).copy(alpha = alpha),
                    topLeft = Offset(box.x, box.y),
                    size = Size(box.width, box.height),
                    cornerRadius = corner,
                )
                if (box.node.id == selectedNodeId || box === hoveredNode) {
                    drawRoundRect(
                        color = Color.White,
                        topLeft = Offset(box.x, box.y),
                        size = Size(box.width, box.height),
                        cornerRadius = corner,
                        style = Stroke(width = 1.5.dp.toPx() / scale),
                    )
                }
                labels[box.node.id]?.let { text ->
                    drawText(
                        textLayoutResult = text,
                        topLeft = Offset(box.x + box.width + 6.dp.toPx(), box.y + (box.height - text.size.height) / 2f),
                        alpha = if (dimmed) 0.25f else 1f,
                    )
                }
            }
        }

        val tooltip = when {
            hoveredNode != null -> nodeTooltip(hoveredNode, currency, breakdown)
            hoveredRibbon != null -> ribbonTooltip(hoveredRibbon, layout, currency)
            else -> layout.nodes.firstOrNull { it.node.id == selectedNodeId }?.let { nodeTooltip(it, currency, breakdown) }
        }
        if (tooltip != null) {
            val anchor = hover ?: layout.nodes.firstOrNull { it.node.id == selectedNodeId }?.let { box ->
                Offset(box.x + box.width, box.y) * scale + offset
            } ?: Offset.Zero
            val measured = textMeasurer.measure(
                text = tooltip,
                style = TextStyle(color = OneUi.OnSurface, fontSize = 12.sp, lineHeight = 16.sp),
                constraints = Constraints(maxWidth = (size.width * 0.7f).toInt().coerceAtLeast(1)),
            )
            val padding = 10.dp.toPx()
            val boxSize = Size(measured.size.width + padding * 2, measured.size.height + padding * 2)
            val x = (anchor.x + 14.dp.toPx()).coerceIn(0f, (size.width - boxSize.width).coerceAtLeast(0f))
            val y = (anchor.y - boxSize.height - 10.dp.toPx()).let { if (it < 0f) anchor.y + 18.dp.toPx() else it }
                .coerceIn(0f, (size.height - boxSize.height).coerceAtLeast(0f))
            val radius = CornerRadius(14.dp.toPx())
            drawRoundRect(OneUi.SurfaceHigh, Offset(x, y), boxSize, radius)
            drawRoundRect(OneUi.Outline, Offset(x, y), boxSize, radius, style = Stroke(1.dp.toPx()))
            drawText(measured, topLeft = Offset(x + padding, y + padding))
        }
    }
}

/**
 * Closed ribbon outline. Both edges are cubic Beziers whose control points sit at half the
 * horizontal distance, which keeps the tangents horizontal where the ribbon meets the nodes.
 */
private fun ribbonPath(ribbon: Ribbon): Path {
    val dx = ribbon.dstX - ribbon.srcX
    val t = ribbon.thickness
    return Path().apply {
        moveTo(ribbon.srcX, ribbon.srcY)
        cubicTo(ribbon.srcX + 0.5f * dx, ribbon.srcY, ribbon.dstX - 0.5f * dx, ribbon.dstY, ribbon.dstX, ribbon.dstY)
        lineTo(ribbon.dstX, ribbon.dstY + t)
        cubicTo(ribbon.dstX - 0.5f * dx, ribbon.dstY + t, ribbon.srcX + 0.5f * dx, ribbon.srcY + t, ribbon.srcX, ribbon.srcY + t)
        close()
    }
}

private fun nodeTooltip(box: NodeBox, currency: String, breakdown: Map<String, List<String>>): String {
    val lines = ArrayList<String>()
    lines.add(box.node.label + " — " + Money.format(box.valueMinor, currency))
    breakdown[box.node.id]?.let(lines::addAll)
    return lines.joinToString("\n")
}

private fun ribbonTooltip(ribbon: Ribbon, layout: SankeyLayoutResult, currency: String): String {
    val source = layout.nodes.firstOrNull { it.node.id == ribbon.link.sourceId }
    val target = layout.nodes.firstOrNull { it.node.id == ribbon.link.targetId }
    val share = source?.valueMinor?.takeIf { it > 0 }?.let { ribbon.link.valueMinor * 100 / it }
    return buildString {
        append(source?.node?.label ?: "?").append(" → ").append(target?.node?.label ?: "?")
        append('\n').append(Money.format(ribbon.link.valueMinor, currency))
        if (share != null) append("  ·  ").append(share).append("% of ").append(source?.node?.label ?: "?")
    }
}
