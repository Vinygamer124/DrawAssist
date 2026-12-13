package com.drawassist.app

import kotlin.math.abs
import kotlin.math.hypot

/** Cạnh có gáy lò xo của tập vẽ (nhìn trên màn hình). */
enum class Side(val label: String) {
    TOP("Trên"), LEFT("Trái"), RIGHT("Phải"), BOTTOM("Dưới")
}

data class Pt(val x: Float, val y: Float) {
    operator fun plus(o: Pt) = Pt(x + o.x, y + o.y)
    operator fun minus(o: Pt) = Pt(x - o.x, y - o.y)
    operator fun times(k: Float) = Pt(x * k, y * k)
}

fun lerp(a: Pt, b: Pt, t: Float) = Pt(a.x + (b.x - a.x) * t, a.y + (b.y - a.y) * t)

/** Tứ giác theo thứ tự trên-trái, trên-phải, dưới-phải, dưới-trái. Toạ độ chuẩn hoá 0..1. */
data class Quad(val tl: Pt, val tr: Pt, val br: Pt, val bl: Pt) {
    operator fun get(i: Int): Pt = when (i) { 0 -> tl; 1 -> tr; 2 -> br; else -> bl }

    fun withCorner(i: Int, p: Pt): Quad = when (i) {
        0 -> copy(tl = p); 1 -> copy(tr = p); 2 -> copy(br = p); else -> copy(bl = p)
    }

    fun lerpTo(o: Quad, t: Float) =
        Quad(lerp(tl, o.tl, t), lerp(tr, o.tr, t), lerp(br, o.br, t), lerp(bl, o.bl, t))

    fun area(): Float {
        var s = 0f
        for (i in 0..3) {
            val a = this[i]; val b = this[(i + 1) % 4]
            s += a.x * b.y - b.x * a.y
        }
        return abs(s) / 2f
    }

    fun maxCornerDelta(o: Quad): Float =
        (0..3).maxOf { hypot(this[it].x - o[it].x, this[it].y - o[it].y) }
}

/**
 * Vùng vẽ = trang giấy trừ dải sát gáy (tới đường xé).
 * t = tỉ lệ khoảng cách từ mép gáy tới đường xé so với kích thước trang theo phương vuông góc với gáy.
 */
fun drawingRegion(page: Quad, side: Side, t: Float): Quad = when (side) {
    Side.TOP -> Quad(lerp(page.tl, page.bl, t), lerp(page.tr, page.br, t), page.br, page.bl)
    Side.BOTTOM -> Quad(page.tl, page.tr, lerp(page.br, page.tr, t), lerp(page.bl, page.tl, t))
    Side.LEFT -> Quad(lerp(page.tl, page.tr, t), page.tr, page.br, lerp(page.bl, page.br, t))
    Side.RIGHT -> Quad(page.tl, lerp(page.tr, page.tl, t), lerp(page.br, page.bl, t), page.bl)
}
