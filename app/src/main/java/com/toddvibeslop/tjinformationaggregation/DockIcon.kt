package com.toddvibeslop.tjinformationaggregation

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.unit.dp

// All four outlines use the same 24-unit grid and rounded ends.
@Composable
internal fun DockIcon(section: Section, ink: Color) {
    Canvas(Modifier.size(24.dp)) {
        val pen = Stroke(1.55f, cap = StrokeCap.Round, join = StrokeJoin.Round)
        scale(size.width / 24f, pivot = Offset.Zero) {
            fun line(x: Float, y: Float, x2: Float, y2: Float) =
                drawLine(ink, Offset(x, y), Offset(x2, y2), pen.width, StrokeCap.Round)
            when (section) {
                Section.Schedule -> {
                    drawRoundRect(ink, Offset(3f, 4.5f), Size(18f, 16.5f), CornerRadius(3.5f), style = pen)
                    line(3f, 9.5f, 21f, 9.5f)
                    for (x in listOf(7.5f, 16.5f)) line(x, 2.5f, x, 6.5f)
                    for (x in listOf(8f, 12f, 16f)) drawCircle(ink, 1f, Offset(x, 15f))
                }
                Section.Notices -> {
                    drawPath(Path().apply {
                        moveTo(12f, 3f)
                        cubicTo(4f, 3f, 7f, 12f, 3.8f, 15.5f)
                        quadraticTo(2.6f, 18f, 6f, 18f)
                        lineTo(18f, 18f)
                        quadraticTo(21.4f, 18f, 20.2f, 15.5f)
                        cubicTo(17f, 12f, 20f, 3f, 12f, 3f)
                    }, ink, style = pen)
                    drawArc(ink, 40f, 100f, false, Offset(9f, 15.5f), Size(6f, 6f), style = pen)
                }
                Section.More -> for (i in 0..3) {
                    drawRoundRect(ink, Offset(3f + i % 2 * 10.5f, 3f + i / 2 * 10.5f),
                        Size(7.5f, 7.5f), CornerRadius(2.3f), style = pen)
                }
                Section.Profile -> {
                    drawCircle(ink, 4.4f, Offset(12f, 7f), style = pen)
                    drawPath(Path().apply {
                        moveTo(4f, 20f)
                        cubicTo(4f, 12f, 20f, 12f, 20f, 20f)
                        quadraticTo(20f, 21f, 18f, 21f)
                        lineTo(6f, 21f)
                        quadraticTo(4f, 21f, 4f, 20f)
                    }, ink, style = pen)
                }
            }
        }
    }
}
