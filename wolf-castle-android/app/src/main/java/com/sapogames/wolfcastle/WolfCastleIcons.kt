package com.sapogames.wolfcastle

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.unit.dp

enum class WolfIcon { CASTLE, WOLVES, MOON, FOREST, SHIELD, SWORDS }

@Composable
fun WolfCastleIcon(icon: WolfIcon, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier.size(32.dp)) {
        val scale = size.minDimension / 100f
        val gold = Color(0xFFC49A62)
        val silver = Color(0xFFB8C8CE)
        val blue = Color(0xFF78909B)
        fun point(x: Float, y: Float) = Offset(x * scale, y * scale)
        fun line(x1: Float, y1: Float, x2: Float, y2: Float, color: Color = silver, width: Float = 5f) {
            drawLine(color, point(x1, y1), point(x2, y2), strokeWidth = width * scale, cap = StrokeCap.Round)
        }
        fun shape(points: List<Pair<Float, Float>>, color: Color = gold, width: Float = 5f, closePath: Boolean = false) {
            val path = Path().apply {
                moveTo(points.first().first * scale, points.first().second * scale)
                points.drop(1).forEach { lineTo(it.first * scale, it.second * scale) }
                if (closePath) this.close()
            }
            drawPath(path, color, style = Stroke(width = width * scale, cap = StrokeCap.Round))
        }
        when (icon) {
            WolfIcon.CASTLE -> {
                shape(listOf(14f to 82f, 14f to 35f, 27f to 35f, 27f to 23f, 38f to 35f, 38f to 82f), gold, closePath = true)
                shape(listOf(62f to 82f, 62f to 35f, 73f to 23f, 73f to 35f, 86f to 35f, 86f to 82f), gold, closePath = true)
                shape(listOf(38f to 82f, 38f to 52f, 50f to 39f, 62f to 52f, 62f to 82f), silver, closePath = true)
                line(50f, 63f, 50f, 82f, blue, 4f)
                line(20f, 49f, 32f, 49f, blue, 3f); line(68f, 49f, 80f, 49f, blue, 3f)
            }
            WolfIcon.WOLVES -> {
                shape(listOf(17f to 39f, 12f to 13f, 36f to 27f, 50f to 22f, 64f to 27f, 88f to 13f, 83f to 39f, 78f to 65f, 50f to 88f, 22f to 65f), silver, closePath = true)
                line(31f, 49f, 40f, 49f, gold, 6f); line(60f, 49f, 69f, 49f, gold, 6f)
                shape(listOf(42f to 64f, 50f to 69f, 58f to 64f), gold, 4f)
            }
            WolfIcon.MOON -> {
                shape(listOf(65f to 12f, 48f to 18f, 36f to 33f, 34f to 51f, 43f to 69f, 60f to 82f, 78f to 79f, 91f to 68f, 77f to 70f, 62f to 65f, 51f to 52f, 47f to 36f, 52f to 21f, 65f to 12f), gold, 6f)
                drawCircle(blue, 3.5f * scale, point(77f, 25f))
                drawCircle(blue, 2.5f * scale, point(87f, 40f))
            }
            WolfIcon.FOREST -> {
                shape(listOf(18f to 73f, 34f to 40f, 50f to 73f), blue, closePath = true)
                shape(listOf(42f to 73f, 61f to 26f, 80f to 73f), gold, closePath = true)
                shape(listOf(8f to 86f, 22f to 58f, 36f to 86f), silver, closePath = true)
                shape(listOf(65f to 86f, 80f to 53f, 95f to 86f), blue, closePath = true)
                line(50f, 73f, 50f, 91f, gold, 4f); line(61f, 73f, 61f, 91f, gold, 4f)
            }
            WolfIcon.SHIELD -> {
                shape(listOf(50f to 10f, 84f to 23f, 80f to 57f, 66f to 78f, 50f to 91f, 34f to 78f, 20f to 57f, 16f to 23f, 50f to 10f), gold, 6f)
                shape(listOf(50f to 28f, 70f to 35f, 67f to 56f, 50f to 76f, 33f to 56f, 30f to 35f, 50f to 28f), silver, 4f)
                line(50f, 36f, 50f, 66f, blue, 4f)
            }
            WolfIcon.SWORDS -> {
                line(22f, 18f, 77f, 80f, silver, 7f); line(78f, 18f, 23f, 80f, gold, 7f)
                line(12f, 27f, 31f, 10f, silver, 6f); line(69f, 10f, 88f, 27f, gold, 6f)
                line(16f, 74f, 31f, 89f, silver, 6f); line(69f, 89f, 84f, 74f, gold, 6f)
            }
        }
    }
}
