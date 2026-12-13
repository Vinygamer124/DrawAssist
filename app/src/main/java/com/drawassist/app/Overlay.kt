package com.drawassist.app

import android.graphics.Bitmap
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.max

/**
 * Vẽ ảnh tham chiếu lên đúng vùng dưới đường xé bằng phép biến đổi phối cảnh (4 góc -> 4 góc),
 * nên ảnh khớp từng điểm ảnh với tờ giấy trong khung camera, kể cả khi điện thoại nghiêng.
 */
@Composable
fun OverlayCanvas(
    modifier: Modifier,
    region: Quad?,
    bitmap: Bitmap?,
    opacity: Float,
    fit: FitMode,
    manualRotation: Int,
    autoRotate: Boolean,
    gridN: Int,
    gridOn: Boolean,
    outline: Color,
    editing: Boolean,
    onCorner: (Int, Float, Float) -> Unit
) {
    val paint = remember { Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG) }
    val gridPaint = remember {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 1.5f
            color = 0xCCFF5252.toInt()
        }
    }
    val regionState by rememberUpdatedState(region)
    val cornerState by rememberUpdatedState(onCorner)

    val dragMod = if (editing) {
        Modifier.pointerInput(Unit) {
            var picked = -1
            detectDragGestures(
                onDragStart = { o ->
                    picked = -1
                    val r = regionState
                    if (r != null) {
                        var best = 64.dp.toPx()
                        for (i in 0..3) {
                            val d = hypot(r[i].x * size.width - o.x, r[i].y * size.height - o.y)
                            if (d < best) { best = d; picked = i }
                        }
                    }
                },
                onDragEnd = { picked = -1 },
                onDragCancel = { picked = -1 },
                onDrag = { change, amt ->
                    change.consume()
                    if (picked >= 0) cornerState(picked, amt.x / size.width, amt.y / size.height)
                }
            )
        }
    } else Modifier

    Canvas(modifier = modifier.then(dragMod)) {
        val w = size.width
        val h = size.height
        val r = region ?: return@Canvas
        val d = floatArrayOf(
            r.tl.x * w, r.tl.y * h, r.tr.x * w, r.tr.y * h,
            r.br.x * w, r.br.y * h, r.bl.x * w, r.bl.y * h
        )
        val wPx = (hypot(d[2] - d[0], d[3] - d[1]) + hypot(d[4] - d[6], d[5] - d[7])) / 2f
        val hPx = (hypot(d[6] - d[0], d[7] - d[1]) + hypot(d[4] - d[2], d[5] - d[3])) / 2f

        if (wPx > 8f && hPx > 8f) {
            drawIntoCanvas { c ->
                val nc = c.nativeCanvas
                val m = Matrix()
                val src = floatArrayOf(0f, 0f, wPx, 0f, wPx, hPx, 0f, hPx)
                if (m.setPolyToPoly(src, 0, d, 0, 4)) {
                    nc.save()
                    nc.concat(m)

                    if (bitmap != null) {
                        var rot = manualRotation
                        if (autoRotate && ((bitmap.width > bitmap.height) != (wPx > hPx))) rot += 90
                        rot %= 360
                        val swap = rot % 180 != 0
                        val rw = if (swap) hPx else wPx
                        val rh = if (swap) wPx else hPx
                        val bw = bitmap.width.toFloat()
                        val bh = bitmap.height.toFloat()

                        var srcRect: Rect? = null
                        val dst: RectF
                        when (fit) {
                            FitMode.STRETCH -> dst = RectF(-rw / 2, -rh / 2, rw / 2, rh / 2)
                            FitMode.FIT -> {
                                val s = min(rw / bw, rh / bh)
                                val cw = bw * s
                                val ch = bh * s
                                dst = RectF(-cw / 2, -ch / 2, cw / 2, ch / 2)
                            }
                            FitMode.FILL -> {
                                dst = RectF(-rw / 2, -rh / 2, rw / 2, rh / 2)
                                val regionAspect = rw / rh
                                val imgAspect = bw / bh
                                srcRect = if (imgAspect > regionAspect) {
                                    val sw = bh * regionAspect
                                    val x0 = (bw - sw) / 2f
                                    Rect(x0.toInt(), 0, (x0 + sw).toInt(), bitmap.height)
                                } else {
                                    val sh = bw / regionAspect
                                    val y0 = (bh - sh) / 2f
                                    Rect(0, y0.toInt(), bitmap.width, (y0 + sh).toInt())
                                }
                            }
                        }
                        paint.alpha = (opacity.coerceIn(0f, 1f) * 255).toInt()
                        nc.save()
                        nc.translate(wPx / 2f, hPx / 2f)
                        nc.rotate(rot.toFloat())
                        nc.drawBitmap(bitmap, srcRect, dst, paint)
                        nc.restore()
                    }

                    if (gridOn && gridN >= 2) {
                        for (i in 0..gridN) {
                            val x = wPx * i / gridN
                            val y = hPx * i / gridN
                            nc.drawLine(x, 0f, x, hPx, gridPaint)
                            nc.drawLine(0f, y, wPx, y, gridPaint)
                        }
                    }
                    nc.restore()
                }
            }
        }

        // viền vùng vẽ
        val pts = listOf(Offset(d[0], d[1]), Offset(d[2], d[3]), Offset(d[4], d[5]), Offset(d[6], d[7]))
        for (i in 0..3) {
            drawLine(outline, pts[i], pts[(i + 1) % 4], strokeWidth = 3f)
        }
        if (editing) {
            for (p in pts) {
                drawCircle(Color.White, radius = 14.dp.toPx(), center = p)
                drawCircle(outline, radius = 14.dp.toPx(), center = p, style = Stroke(width = 4f))
            }
        }
    }
}
