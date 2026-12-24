package com.vivitv.app.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.vivitv.app.ui.theme.ViviColors

@Composable
fun ViviLogoIcon(size: Dp = 24.dp, color: Color = ViviColors.Orange) {
    Canvas(modifier = Modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val path = Path().apply {
            moveTo(w * 0.08f, h * 0.14f)
            lineTo(w * 0.30f, h * 0.14f)
            lineTo(w * 0.50f, h * 0.68f)
            lineTo(w * 0.70f, h * 0.14f)
            lineTo(w * 0.92f, h * 0.14f)
            lineTo(w * 0.58f, h * 0.90f)
            lineTo(w * 0.42f, h * 0.90f)
            close()
        }
        drawPath(path, color = color)
    }
}

@Composable
fun FolderVectorIcon(size: Dp = 26.dp, color: Color = ViviColors.Orange) {
    Canvas(modifier = Modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        // Top tab
        drawRoundRect(
            color = color,
            topLeft = Offset(w * 0.06f, h * 0.16f),
            size = Size(w * 0.40f, h * 0.24f),
            cornerRadius = CornerRadius(w * 0.08f, w * 0.08f)
        )
        // Folder body
        drawRoundRect(
            color = color,
            topLeft = Offset(w * 0.06f, h * 0.28f),
            size = Size(w * 0.88f, h * 0.58f),
            cornerRadius = CornerRadius(w * 0.10f, w * 0.10f)
        )
    }
}

@Composable
fun SearchVectorIcon(size: Dp = 18.dp, color: Color = Color.White) {
    Canvas(modifier = Modifier.size(size)) {
        val r = this.size.minDimension * 0.32f
        val cx = this.size.width * 0.42f
        val cy = this.size.height * 0.42f
        drawCircle(
            color = color,
            radius = r,
            center = Offset(cx, cy),
            style = Stroke(width = 2.dp.toPx())
        )
        drawLine(
            color = color,
            start = Offset(cx + r * 0.72f, cy + r * 0.72f),
            end = Offset(this.size.width * 0.88f, this.size.height * 0.88f),
            strokeWidth = 2.2.dp.toPx(),
            cap = StrokeCap.Round
        )
    }
}

@Composable
fun HomeVectorIcon(size: Dp = 18.dp, color: Color = Color.White) {
    Canvas(modifier = Modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val roof = Path().apply {
            moveTo(w * 0.50f, h * 0.10f)
            lineTo(w * 0.90f, h * 0.48f)
            lineTo(w * 0.78f, h * 0.48f)
            lineTo(w * 0.78f, h * 0.86f)
            lineTo(w * 0.58f, h * 0.86f)
            lineTo(w * 0.58f, h * 0.60f)
            lineTo(w * 0.42f, h * 0.60f)
            lineTo(w * 0.42f, h * 0.86f)
            lineTo(w * 0.22f, h * 0.86f)
            lineTo(w * 0.22f, h * 0.48f)
            lineTo(w * 0.10f, h * 0.48f)
            close()
        }
        drawPath(roof, color = color)
    }
}

@Composable
fun PlaylistVectorIcon(size: Dp = 18.dp, color: Color = Color.White) {
    Canvas(modifier = Modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val stroke = 2.dp.toPx()
        drawLine(color, Offset(w * 0.10f, h * 0.25f), Offset(w * 0.72f, h * 0.25f), stroke, StrokeCap.Round)
        drawLine(color, Offset(w * 0.10f, h * 0.50f), Offset(w * 0.72f, h * 0.50f), stroke, StrokeCap.Round)
        drawLine(color, Offset(w * 0.10f, h * 0.75f), Offset(w * 0.50f, h * 0.75f), stroke, StrokeCap.Round)
        val tri = Path().apply {
            moveTo(w * 0.66f, h * 0.60f)
            lineTo(w * 0.92f, h * 0.75f)
            lineTo(w * 0.66f, h * 0.90f)
            close()
        }
        drawPath(tri, color = color)
    }
}

@Composable
fun DriveVectorIcon(size: Dp = 18.dp, color: Color = Color.White) {
    Canvas(modifier = Modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        drawRoundRect(
            color = color,
            topLeft = Offset(w * 0.10f, h * 0.22f),
            size = Size(w * 0.80f, h * 0.56f),
            cornerRadius = CornerRadius(w * 0.12f, w * 0.12f),
            style = Stroke(width = 1.8.dp.toPx())
        )
        drawLine(color, Offset(w * 0.10f, h * 0.58f), Offset(w * 0.90f, h * 0.58f), 1.5.dp.toPx())
        drawCircle(color, radius = 1.8.dp.toPx(), center = Offset(w * 0.74f, h * 0.68f))
    }
}

@Composable
fun PrevTrackVectorIcon(size: Dp = 20.dp, color: Color = Color.White) {
    Canvas(modifier = Modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        drawRoundRect(
            color = color,
            topLeft = Offset(w * 0.16f, h * 0.18f),
            size = Size(w * 0.14f, h * 0.64f),
            cornerRadius = CornerRadius(2f, 2f)
        )
        val tri = Path().apply {
            moveTo(w * 0.84f, h * 0.18f)
            lineTo(w * 0.34f, h * 0.50f)
            lineTo(w * 0.84f, h * 0.82f)
            close()
        }
        drawPath(tri, color = color)
    }
}

@Composable
fun NextTrackVectorIcon(size: Dp = 20.dp, color: Color = Color.White) {
    Canvas(modifier = Modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val tri = Path().apply {
            moveTo(w * 0.16f, h * 0.18f)
            lineTo(w * 0.66f, h * 0.50f)
            lineTo(w * 0.16f, h * 0.82f)
            close()
        }
        drawPath(tri, color = color)
        drawRoundRect(
            color = color,
            topLeft = Offset(w * 0.70f, h * 0.18f),
            size = Size(w * 0.14f, h * 0.64f),
            cornerRadius = CornerRadius(2f, 2f)
        )
    }
}

@Composable
fun DotsVerticalIcon(size: Dp = 20.dp, color: Color = Color.White) {
    Canvas(modifier = Modifier.size(size)) {
        val cx = this.size.width * 0.5f
        val r = 2.2.dp.toPx()
        drawCircle(color, r, Offset(cx, this.size.height * 0.22f))
        drawCircle(color, r, Offset(cx, this.size.height * 0.50f))
        drawCircle(color, r, Offset(cx, this.size.height * 0.78f))
    }
}
