package com.financecontroller.feature.planning

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import com.financecontroller.core.designsystem.OneUi
import com.financecontroller.core.domain.engine.RunwayProjection

/** Projected balance line with the safety buffer as a dashed rule and gap days marked in red. */
@Composable
internal fun RunwayChart(projection: RunwayProjection, modifier: Modifier = Modifier, days: Int = 30) {
    Canvas(modifier = modifier) {
        val points = projection.days.take(days)
        if (points.size < 2) return@Canvas
        val inset = 6.dp.toPx()
        val values = points.map { it.balanceMinor }
        val max = maxOf(values.max(), projection.safetyBufferMinor).toFloat()
        val min = minOf(values.min(), projection.safetyBufferMinor, 0L).toFloat()
        val range = (max - min).takeIf { it > 0f } ?: 1f
        fun x(index: Int) = inset + index * (size.width - 2 * inset) / (points.size - 1)
        fun y(value: Long) = inset + (max - value) / range * (size.height - 2 * inset)

        drawLine(
            color = OneUi.Outline,
            start = Offset(inset, y(projection.safetyBufferMinor)),
            end = Offset(size.width - inset, y(projection.safetyBufferMinor)),
            strokeWidth = 1.dp.toPx(),
            pathEffect = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 4.dp.toPx())),
        )
        val line = Path()
        values.forEachIndexed { index, value ->
            if (index == 0) line.moveTo(x(index), y(value)) else line.lineTo(x(index), y(value))
        }
        val fill = Path().apply {
            addPath(line)
            lineTo(x(values.lastIndex), size.height)
            lineTo(x(0), size.height)
            close()
        }
        drawPath(fill, Brush.verticalGradient(listOf(OneUi.Accent.copy(alpha = 0.3f), OneUi.Accent.copy(alpha = 0f))))
        drawPath(line, OneUi.Accent, style = Stroke(width = 2.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
        points.forEachIndexed { index, day ->
            if (day.isGap) drawCircle(OneUi.Negative, radius = 3.5.dp.toPx(), center = Offset(x(index), y(day.balanceMinor)))
        }
    }
}
