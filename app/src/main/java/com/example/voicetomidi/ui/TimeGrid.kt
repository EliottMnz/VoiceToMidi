package com.example.voicetomidi.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.voicetomidi.notes.BeatGridLevel
import com.example.voicetomidi.notes.beatGridTicks

internal val TIME_RULER_HEIGHT = 20.dp

/** Même hiérarchie visuelle dans les mélodies, la loupe et les drums. */
@Composable
internal fun rememberTimeGrid(): TimeGrid {
    val measurer = rememberTextMeasurer(cacheSize = 128)
    val colors = MaterialTheme.colorScheme
    val style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp, fontWeight = FontWeight.Bold)
    return remember(measurer, colors, style) { TimeGrid(measurer, style, colors.outline,
        colors.onSurfaceVariant, colors.primary, colors.surface) }
}

internal class TimeGrid(private val measurer: TextMeasurer, private val style: TextStyle,
                        private val thin: Color, private val text: Color, private val accent: Color,
                        private val background: Color) {
    fun draw(scope: DrawScope, startMs: Double, endMs: Double, bpm: Int, originMs: Long = 0,
             left: Float = 0f, right: Float = scope.size.width, labels: Boolean = true) = with(scope) {
        if (right <= left || endMs <= startMs) return@with
        val beatWidth = (60000.0 / bpm / (endMs - startMs) * (right - left)).toFloat()
        val ruler = if (labels) TIME_RULER_HEIGHT.toPx() else 0f
        fun stride(minimum: Float): Int {
            var value = 1
            while (beatWidth * 4 * value < minimum && value < 16384) value *= 2
            return value
        }
        val measureStride = stride(7.dp.toPx())
        val labelStride = stride(34.dp.toPx())
        if (labels) drawRect(background, Offset(left, 0f), Size(right - left, ruler))
        var lastLabelRight = Float.NEGATIVE_INFINITY
        beatGridTicks(startMs, endMs, bpm, originMs).forEach { tick ->
            val visible = when (tick.level) {
                BeatGridLevel.MEASURE -> tick.subdivision / 16 % measureStride == 0L
                BeatGridLevel.BEAT -> beatWidth >= 7.dp.toPx()
                BeatGridLevel.SUBDIVISION -> beatWidth / 4 >= 7.dp.toPx() ||
                    (tick.subdivision % 2 == 0L && beatWidth / 2 >= 7.dp.toPx())
            }
            if (!visible) return@forEach
            val x = left + ((tick.timeMs - startMs) / (endMs - startMs) * (right - left)).toFloat()
            val color = when (tick.level) {
                BeatGridLevel.MEASURE -> accent.copy(alpha = .65f)
                BeatGridLevel.BEAT -> text.copy(alpha = .65f)
                BeatGridLevel.SUBDIVISION -> thin.copy(alpha = .4f)
            }
            val thickness = when (tick.level) {
                BeatGridLevel.MEASURE -> 2.2.dp.toPx()
                BeatGridLevel.BEAT -> 1.4.dp.toPx()
                BeatGridLevel.SUBDIVISION -> .6.dp.toPx()
            }
            drawLine(color, Offset(x, ruler), Offset(x, size.height), thickness)
            val showLabel = labels && tick.label != null && (beatWidth >= 32.dp.toPx() ||
                (tick.level == BeatGridLevel.MEASURE && tick.subdivision / 16 % labelStride == 0L))
            if (showLabel) {
                val layout = measurer.measure(tick.label!!, style.copy(color = text))
                val labelX = x + 3.dp.toPx()
                if (labelX >= left && labelX >= lastLabelRight && labelX + layout.size.width <= right) {
                    drawText(layout, topLeft = Offset(labelX, (ruler - layout.size.height) / 2))
                    lastLabelRight = labelX + layout.size.width + 5.dp.toPx()
                }
            }
        }
        if (labels) drawLine(thin, Offset(left, ruler), Offset(right, ruler), .6.dp.toPx())
    }
}
