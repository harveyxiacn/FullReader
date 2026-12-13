package com.fullreader.app.ui.components

import androidx.compose.ui.Modifier
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import kotlin.math.roundToInt

// The top half stays dark enough for the title. Each print has four layers
// of hills or water, with the horizon and moon varied by a stable title hash.
private class Ink(val paper: Color, val horizon: Color, val ground: Color, val light: Color)

private val prints = listOf(
    Ink(Color(0xff173640), Color(0xff81ad9d), Color(0xff112f36), Color(0xffffdfa3)),
    Ink(Color(0xff462b40), Color(0xffdb866c), Color(0xff31223a), Color(0xffffd99c)),
    Ink(Color(0xff232c55), Color(0xff8298cd), Color(0xff172342), Color(0xffffe5bc)),
    Ink(Color(0xff2d4538), Color(0xffb7bd7f), Color(0xff20392c), Color(0xfffff2c9)),
    Ink(Color(0xff532e28), Color(0xffd9985b), Color(0xff432820), Color(0xffffdfa7)),
    Ink(Color(0xff203655), Color(0xff84b2bf), Color(0xff142a46), Color(0xfff4ebd1)),
)

/** Rasterize only the artwork once per visible cover. This keeps complex paths
 * and stacked gradients out of animated layers, including the moving player
 * sheet on software-rendered devices. The lettering remains native text. */
@Composable
internal fun Modifier.coverLandscape(title: String, compact: Boolean): Modifier {
    val print = remember(title, compact) {
        val image = if (compact) ImageBitmap(180, 250) else ImageBitmap(288, 400)
        val bounds = Size(image.width.toFloat(), image.height.toFloat())
        CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, Canvas(image), bounds) {
            paintLandscape(title)
        }
        image
    }
    return drawBehind {
        drawImage(print, dstSize = IntSize(size.width.roundToInt(), size.height.roundToInt()))
    }
}

private fun DrawScope.paintLandscape(title: String) {
    val key = title.hashCode().let { (it xor (it ushr 16)) and Int.MAX_VALUE }
    val ink = prints[key % prints.size]
    val w = size.width
    val h = size.height
    val moon = Offset(w * (if (key and 2 == 0) .31f else .68f), h * (.54f + (key % 8) * .006f))
    val sky = Brush.verticalGradient(0f to ink.paper, .34f to ink.paper,
        .73f to ink.horizon, 1f to ink.ground)
    val spine = Brush.horizontalGradient(0f to Color.White.copy(alpha = .17f),
        .034f to Color.Black.copy(alpha = .14f), .054f to Color.White.copy(alpha = .11f),
        .077f to Color.Transparent, .98f to Color.Transparent, 1f to Color.Black.copy(alpha = .1f))
    val heights = floatArrayOf(.66f, .71f, .78f, .84f)
    val ridges = heights.mapIndexed { i, y ->
        val delta = if ((key shr (i+1)) and 1 == 1) .13f else -.13f
        Path().apply {
            moveTo(0f, h * (y + delta * .6f))
            cubicTo(.24f*w, h*(y-delta*.8f), .36f*w, h*(y+delta), .56f*w, h*y)
            cubicTo(.72f*w, h*(y-delta*.84f), .83f*w, h*(y-delta*.38f), w, h*(y-delta*.75f))
            lineTo(w, h)
            lineTo(0f, h)
            close()
        }
    }
    val birds = Path().apply {
        repeat(3) { i ->
            val x = w * (if (moon.x < w * .5f) .66f else .22f) + i * w * .073f
            val y = h * floatArrayOf(.553f, .51f, .528f)[i]
            val spread = w * floatArrayOf(.037f, .027f, .021f)[i]
            moveTo(x-spread, y-spread*.4f)
            quadraticTo(x-spread*.38f, y-spread*.46f, x, y)
            quadraticTo(x+spread*.37f, y-spread*.62f, x+spread, y-spread*.51f)
        }
    }
    drawRect(sky)
    drawCircle(ink.light.copy(alpha = .15f), .109f * w, moon)
    drawCircle(ink.light, .088f * w, moon)
    ridges.forEachIndexed { i, path ->
        drawPath(path, ink.ground.copy(alpha = when (i) { 0 -> .32f; 1 -> .45f; 2 -> .65f; else -> .96f }))
    }
    drawPath(birds, ink.light.copy(alpha = .9f),
        style = Stroke(width = (w * .008f).coerceAtLeast(1f), cap = StrokeCap.Round))
    drawRect(spine)
}
