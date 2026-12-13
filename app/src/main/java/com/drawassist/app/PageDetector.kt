package com.drawassist.app

import android.graphics.Bitmap
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import org.opencv.android.Utils
import org.opencv.core.Core
import org.opencv.core.Mat
import org.opencv.core.MatOfInt
import org.opencv.core.MatOfPoint
import org.opencv.core.MatOfPoint2f
import org.opencv.core.Point
import org.opencv.core.Rect
import org.opencv.core.Size
import org.opencv.imgproc.Imgproc

data class Detection(val page: Quad, val side: Side, val sideConfident: Boolean)

/**
 * Dò trang giấy (vùng sáng lớn nhất) trong khung hình, ước lượng 4 góc có phối cảnh,
 * rồi đoán cạnh gáy lò xo (cạnh có nhiều điểm tối nhất).
 */
class PageDetector {

    private val kernel: Mat by lazy {
        Imgproc.getStructuringElement(Imgproc.MORPH_RECT, Size(9.0, 9.0))
    }

    fun detect(bmp: Bitmap): Detection? {
        val mats = ArrayList<Mat>()
        fun <T : Mat> track(m: T): T { mats.add(m); return m }
        val contours = ArrayList<MatOfPoint>()
        try {
            val rgba = track(Mat())
            Utils.bitmapToMat(bmp, rgba)
            val gray = track(Mat())
            Imgproc.cvtColor(rgba, gray, Imgproc.COLOR_RGBA2GRAY)
            Imgproc.GaussianBlur(gray, gray, Size(7.0, 7.0), 0.0)

            // Giấy sáng hơn mặt bàn -> Otsu
            val raw = track(Mat())
            Imgproc.threshold(gray, raw, 0.0, 255.0, Imgproc.THRESH_BINARY or Imgproc.THRESH_OTSU)

            val clean = track(Mat())
            Imgproc.morphologyEx(raw, clean, Imgproc.MORPH_CLOSE, kernel)
            Imgproc.morphologyEx(clean, clean, Imgproc.MORPH_OPEN, kernel)

            val hier = track(Mat())
            Imgproc.findContours(clean, contours, hier, Imgproc.RETR_EXTERNAL, Imgproc.CHAIN_APPROX_SIMPLE)

            var best: MatOfPoint? = null
            var bestArea = 0.0
            for (c in contours) {
                val a = Imgproc.contourArea(c)
                if (a > bestArea) { bestArea = a; best = c }
            }
            val frameArea = bmp.width.toDouble() * bmp.height
            if (best == null || bestArea < frameArea * 0.12 || bestArea > frameArea * 0.985) return null

            // Bao lồi để bỏ các khuyết do lò xo
            val hullIdx = track(MatOfInt())
            Imgproc.convexHull(best, hullIdx)
            val pts = best.toArray()
            val hullPts = hullIdx.toArray().map { pts[it] }
            if (hullPts.size < 4) return null
            val hull2f = track(MatOfPoint2f(*hullPts.toTypedArray()))
            val peri = Imgproc.arcLength(hull2f, true)
            val approx = track(MatOfPoint2f())
            Imgproc.approxPolyDP(hull2f, approx, 0.025 * peri, true)

            val corners: List<Point> = if (approx.total() == 4L) {
                approx.toList()
            } else {
                val rr = Imgproc.minAreaRect(hull2f)
                val arr = Array(4) { Point() }
                rr.points(arr)
                arr.toList()
            }
            val ordered = order(corners) ?: return null
            val (tl, tr, br, bl) = ordered

            // Đoán cạnh gáy: nắn trang về hình vuông rồi so độ "tối" từng mép
            val s = 200
            val srcM = track(MatOfPoint2f(tl, tr, br, bl))
            val dstM = track(
                MatOfPoint2f(
                    Point(0.0, 0.0), Point(s - 1.0, 0.0),
                    Point(s - 1.0, s - 1.0), Point(0.0, s - 1.0)
                )
            )
            val m = track(Imgproc.getPerspectiveTransform(srcM, dstM))
            val warped = track(Mat())
            Imgproc.warpPerspective(raw, warped, m, Size(s.toDouble(), s.toDouble()),
                Imgproc.INTER_LINEAR, Core.BORDER_REPLICATE)
            val band = 14
            fun bandMean(r: Rect): Double {
                val sub = track(warped.submat(r))
                return Core.mean(sub).`val`[0]
            }
            val scores = listOf(
                Side.TOP to bandMean(Rect(0, 0, s, band)),
                Side.BOTTOM to bandMean(Rect(0, s - band, s, band)),
                Side.LEFT to bandMean(Rect(0, 0, band, s)),
                Side.RIGHT to bandMean(Rect(s - band, 0, band, s))
            ).sortedBy { it.second }
            val confident = (scores[1].second - scores[0].second) > 6.0

            val w = bmp.width.toFloat()
            val h = bmp.height.toFloat()
            fun n(p: Point) = Pt((p.x / w).toFloat().coerceIn(0f, 1f), (p.y / h).toFloat().coerceIn(0f, 1f))
            return Detection(Quad(n(tl), n(tr), n(br), n(bl)), scores[0].first, confident)
        } finally {
            mats.forEach { it.release() }
            contours.forEach { it.release() }
        }
    }

    private fun order(p: List<Point>): List<Point>? {
        if (p.size != 4) return null
        val tl = p.minBy { it.x + it.y }
        val br = p.maxBy { it.x + it.y }
        val tr = p.minBy { it.y - it.x }
        val bl = p.maxBy { it.y - it.x }
        if (setOf(tl, tr, br, bl).size < 4) return null
        return listOf(tl, tr, br, bl)
    }
}

/** Nhận khung hình từ CameraX, xoay thẳng đứng rồi đưa cho PageDetector. */
class FrameAnalyzer(
    private val detector: PageDetector,
    private val shouldAnalyze: () -> Boolean,
    private val onResult: (Detection?) -> Unit
) : ImageAnalysis.Analyzer {

    override fun analyze(image: ImageProxy) {
        try {
            if (!shouldAnalyze()) return
            val rot = image.imageInfo.rotationDegrees
            var bmp = image.toBitmap()
            if (rot != 0) {
                val mx = android.graphics.Matrix().apply { postRotate(rot.toFloat()) }
                bmp = Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, mx, true)
            }
            onResult(detector.detect(bmp))
        } catch (t: Throwable) {
            onResult(null)
        } finally {
            image.close()
        }
    }
}
