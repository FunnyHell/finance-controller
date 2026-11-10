package com.financecontroller.feature.widgets

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import com.financecontroller.core.domain.engine.RunwayDay

internal object WidgetBitmaps {

    private const val ACCENT = 0xFF2D7BFF.toInt()
    private const val NEGATIVE = 0xFFFF5C5C.toInt()
    private const val GRID = 0xFF2C2F36.toInt()

    /** Balance trajectory as a vector-drawn line; days under the safety buffer are marked in red. */
    fun sparkline(days: List<RunwayDay>, bufferMinor: Long, widthPx: Int, heightPx: Int, density: Float): Bitmap {
        val width = widthPx.coerceAtLeast(8)
        val height = heightPx.coerceAtLeast(8)
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        if (days.isEmpty()) return bitmap
        val canvas = Canvas(bitmap)
        val inset = 5f * density
        val values = days.map { it.balanceMinor }
        val max = maxOf(values.max(), bufferMinor).toFloat()
        val min = minOf(values.min(), bufferMinor, 0L).toFloat()
        val range = (max - min).takeIf { it > 0f } ?: 1f
        fun x(index: Int): Float =
            if (days.size == 1) width / 2f else inset + index * (width - 2 * inset) / (days.size - 1)
        fun y(value: Long): Float = inset + (max - value) / range * (height - 2 * inset)

        val bufferPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = GRID
            style = Paint.Style.STROKE
            strokeWidth = 1f * density
            pathEffect = DashPathEffect(floatArrayOf(4f * density, 4f * density), 0f)
        }
        canvas.drawLine(inset, y(bufferMinor), width - inset, y(bufferMinor), bufferPaint)

        val line = Path()
        values.forEachIndexed { index, value ->
            if (index == 0) line.moveTo(x(index), y(value)) else line.lineTo(x(index), y(value))
        }
        val fill = Path(line).apply {
            lineTo(x(values.lastIndex), height.toFloat())
            lineTo(x(0), height.toFloat())
            close()
        }
        canvas.drawPath(
            fill,
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = LinearGradient(0f, 0f, 0f, height.toFloat(), 0x552D7BFF, 0x002D7BFF, Shader.TileMode.CLAMP)
            },
        )
        canvas.drawPath(
            line,
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = ACCENT
                style = Paint.Style.STROKE
                strokeWidth = 2.5f * density
                strokeCap = Paint.Cap.ROUND
                strokeJoin = Paint.Join.ROUND
            },
        )
        val gapPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = NEGATIVE }
        days.forEachIndexed { index, day ->
            if (day.isGap) canvas.drawCircle(x(index), y(day.balanceMinor), 3.5f * density, gapPaint)
        }
        return bitmap
    }

    /** Proportional stacked bar; [segments] are (value, ARGB color) pairs. */
    fun stackedBar(segments: List<Pair<Long, Int>>, widthPx: Int, heightPx: Int, density: Float): Bitmap {
        val width = widthPx.coerceAtLeast(8)
        val height = heightPx.coerceAtLeast(4)
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val radius = height / 2f
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        val total = segments.sumOf { it.first }
        val track = RectF(0f, 0f, width.toFloat(), height.toFloat())
        val clip = Path().apply { addRoundRect(track, radius, radius, Path.Direction.CW) }
        canvas.clipPath(clip)
        paint.color = 0xFF22242A.toInt()
        canvas.drawRect(track, paint)
        if (total <= 0) return bitmap
        val gap = 2f * density
        var left = 0f
        segments.filter { it.first > 0 }.forEach { (value, color) ->
            val segmentWidth = width * (value.toFloat() / total)
            paint.color = color
            canvas.drawRect(left, 0f, (left + segmentWidth - gap).coerceAtLeast(left + 1f), height.toFloat(), paint)
            left += segmentWidth
        }
        return bitmap
    }
}
