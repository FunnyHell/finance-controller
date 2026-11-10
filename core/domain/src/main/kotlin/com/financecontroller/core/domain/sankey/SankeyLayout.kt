package com.financecontroller.core.domain.sankey

/** All sizes are in pixels. */
data class SankeyLayoutParams(
    val width: Float,
    val height: Float,
    val paddingLeft: Float,
    val paddingRight: Float,
    val paddingTop: Float,
    val paddingBottom: Float,
    val nodeWidth: Float,
    val nodeGap: Float,
    val minNodeHeight: Float,
)

data class NodeBox(
    val node: SankeyNode,
    val x: Float,
    val y: Float,
    val width: Float,
    val height: Float,
    /** V(u) = max(sum of inflows, sum of outflows). */
    val valueMinor: Long,
) {
    fun contains(px: Float, py: Float, slop: Float = 0f): Boolean =
        px >= x - slop && px <= x + width + slop && py >= y - slop && py <= y + height + slop
}

data class Ribbon(
    val link: SankeyLink,
    val srcX: Float,
    val srcY: Float,
    val dstX: Float,
    val dstY: Float,
    val thickness: Float,
    val sourceColorArgb: Long,
    val targetColorArgb: Long,
) {
    /** Hit test against the band between the upper and lower Bezier edges. */
    fun contains(px: Float, py: Float): Boolean {
        if (px < srcX || px > dstX || dstX <= srcX) return false
        val top = edgeY((px - srcX) / (dstX - srcX))
        return py >= top && py <= top + thickness
    }

    /**
     * Y of the upper edge at horizontal progress [fraction]. The control points sit at half the
     * horizontal distance, so x(t) is solved numerically and then y(t) is evaluated.
     */
    private fun edgeY(fraction: Float): Float {
        var lo = 0f
        var hi = 1f
        repeat(18) {
            val mid = (lo + hi) / 2f
            // x(t) for control points 0, 0.5, 0.5, 1
            val x = 1.5f * mid * (1 - mid) * (1 - mid) + 1.5f * mid * mid * (1 - mid) + mid * mid * mid
            if (x < fraction) lo = mid else hi = mid
        }
        val t = (lo + hi) / 2f
        val blend = 3 * t * t * (1 - t) + t * t * t
        return srcY + (dstY - srcY) * blend
    }
}

data class SankeyLayoutResult(val nodes: List<NodeBox>, val ribbons: List<Ribbon>, val scale: Float) {
    companion object {
        val EMPTY = SankeyLayoutResult(emptyList(), emptyList(), 0f)
    }
}

object SankeyLayoutEngine {

    fun layout(graph: SankeyGraph, params: SankeyLayoutParams): SankeyLayoutResult {
        if (graph.nodes.isEmpty()) return SankeyLayoutResult.EMPTY
        val usableWidth = params.width - params.paddingLeft - params.paddingRight
        val usableHeight = params.height - params.paddingTop - params.paddingBottom
        if (usableWidth <= params.nodeWidth || usableHeight <= 0f) return SankeyLayoutResult.EMPTY

        val inflow = HashMap<String, Long>()
        val outflow = HashMap<String, Long>()
        graph.links.forEach { link ->
            outflow[link.sourceId] = (outflow[link.sourceId] ?: 0) + link.valueMinor
            inflow[link.targetId] = (inflow[link.targetId] ?: 0) + link.valueMinor
        }
        fun value(node: SankeyNode): Long = maxOf(inflow[node.id] ?: 0, outflow[node.id] ?: 0)

        val columns = (0 until SankeyGraph.RANK_COUNT).map { rank ->
            graph.nodes.filter { it.rank == rank }.sortedByDescending { value(it) }
        }

        // S = min over columns of (H_usable − (|L| − 1) · G_node) / Σ V(u)
        var scale = Float.MAX_VALUE
        columns.forEach { column ->
            val total = column.sumOf { value(it) }
            if (column.isNotEmpty() && total > 0) {
                val available = usableHeight - (column.size - 1) * params.nodeGap
                scale = minOf(scale, available.coerceAtLeast(1f) / total.toFloat())
            }
        }
        if (scale == Float.MAX_VALUE) return SankeyLayoutResult.EMPTY

        // x_i = paddingLeft + i · ((W_usable − W_node) / k)
        val k = (SankeyGraph.RANK_COUNT - 1).coerceAtLeast(1)
        val columnStep = (usableWidth - params.nodeWidth) / k

        val boxes = LinkedHashMap<String, NodeBox>()
        columns.forEachIndexed { rank, column ->
            val heights = column.map { maxOf(value(it) * scale, params.minNodeHeight) }
            val columnHeight = heights.sum() + (column.size - 1).coerceAtLeast(0) * params.nodeGap
            var y = params.paddingTop + (usableHeight - columnHeight) / 2f
            val x = params.paddingLeft + rank * columnStep
            column.forEachIndexed { index, node ->
                boxes[node.id] = NodeBox(node, x, y, params.nodeWidth, heights[index], value(node))
                y += heights[index] + params.nodeGap
            }
        }

        // Stack ribbons along each node edge in the vertical order of the opposite end, so they do not cross needlessly.
        val offsetOut = HashMap<String, Float>()
        val offsetIn = HashMap<String, Float>()
        val targetOffsets = HashMap<SankeyLink, Float>()
        graph.links
            .filter { boxes.containsKey(it.sourceId) && boxes.containsKey(it.targetId) }
            .sortedWith(compareBy({ boxes.getValue(it.targetId).y }, { boxes.getValue(it.sourceId).y }))
            .forEach { link ->
                val offset = offsetIn[link.targetId] ?: 0f
                targetOffsets[link] = offset
                offsetIn[link.targetId] = offset + link.valueMinor * scale
            }
        val ribbons = graph.links
            .filter { targetOffsets.containsKey(it) }
            .sortedWith(compareBy({ boxes.getValue(it.sourceId).y }, { boxes.getValue(it.targetId).y }))
            .map { link ->
                val source = boxes.getValue(link.sourceId)
                val target = boxes.getValue(link.targetId)
                val out = offsetOut[link.sourceId] ?: 0f
                val thickness = link.valueMinor * scale
                offsetOut[link.sourceId] = out + thickness
                Ribbon(
                    link = link,
                    srcX = source.x + source.width,
                    srcY = source.y + out,
                    dstX = target.x,
                    dstY = target.y + targetOffsets.getValue(link),
                    thickness = thickness,
                    sourceColorArgb = source.node.colorArgb,
                    targetColorArgb = target.node.colorArgb,
                )
            }
        return SankeyLayoutResult(boxes.values.toList(), ribbons, scale)
    }

    /** Ids of [nodeId] plus everything upstream and downstream of it. */
    fun connectedNodes(graph: SankeyGraph, nodeId: String): Set<String> {
        val result = HashSet<String>()
        result.add(nodeId)
        fun walk(start: String, forward: Boolean) {
            val queue = ArrayDeque<String>()
            queue.add(start)
            while (queue.isNotEmpty()) {
                val current = queue.removeFirst()
                graph.links.forEach { link ->
                    val next = when {
                        forward && link.sourceId == current -> link.targetId
                        !forward && link.targetId == current -> link.sourceId
                        else -> null
                    }
                    if (next != null && result.add(next)) queue.add(next)
                }
            }
        }
        walk(nodeId, forward = true)
        walk(nodeId, forward = false)
        return result
    }

    /** Links lying on an upstream or downstream path of [nodeId]. */
    fun connectedLinks(graph: SankeyGraph, nodeId: String): Set<SankeyLink> {
        val downstream = HashSet<String>().apply { add(nodeId) }
        val upstream = HashSet<String>().apply { add(nodeId) }
        var changed = true
        while (changed) {
            changed = false
            graph.links.forEach { link ->
                if (link.sourceId in downstream && downstream.add(link.targetId)) changed = true
                if (link.targetId in upstream && upstream.add(link.sourceId)) changed = true
            }
        }
        return graph.links.filter { link ->
            (link.sourceId in downstream && link.targetId in downstream) ||
                (link.sourceId in upstream && link.targetId in upstream)
        }.toSet()
    }
}
