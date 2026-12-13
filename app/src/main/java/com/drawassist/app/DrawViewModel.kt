package com.drawassist.app

import android.app.Application
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.opencv.android.Utils
import org.opencv.core.Core
import org.opencv.core.CvType
import org.opencv.core.Mat
import org.opencv.core.Scalar
import org.opencv.core.Size
import org.opencv.imgproc.Imgproc

enum class ViewMode(val label: String) { ORIGINAL("Ảnh gốc"), EDGES("Nét viền") }
enum class FitMode(val label: String) { FIT("Vừa"), FILL("Lấp đầy"), STRETCH("Kéo giãn") }
enum class Tracking { SEARCHING, TRACKING, LOST }

class DrawViewModel(app: Application) : AndroidViewModel(app) {

    // ---- ảnh tham chiếu ----
    var reference by mutableStateOf<Bitmap?>(null); private set
    var edges by mutableStateOf<Bitmap?>(null); private set
    var busy by mutableStateOf(false); private set
    var message by mutableStateOf<String?>(null)

    // ---- tuỳ chỉnh hiển thị ----
    var viewMode by mutableStateOf(ViewMode.ORIGINAL)
    var fitMode by mutableStateOf(FitMode.FIT)
    var opacity by mutableFloatStateOf(0.55f)
    var tear by mutableFloatStateOf(0.06f)          // khoảng cách gáy -> đường xé (tỉ lệ trang)
    var sideChoice by mutableStateOf<Side?>(null)   // null = tự động
    var gridOn by mutableStateOf(false)
    var gridN by mutableIntStateOf(4)
    var rotation by mutableIntStateOf(0)
    var autoRotate by mutableStateOf(true)
    var torch by mutableStateOf(false)

    // ---- theo dõi trang ----
    var tracking by mutableStateOf(Tracking.SEARCHING); private set
    var detectedSide by mutableStateOf(Side.TOP); private set
    var page by mutableStateOf<Quad?>(null); private set
    var locked by mutableStateOf(false); private set
    var manualRegion by mutableStateOf<Quad?>(null); private set
    var editing by mutableStateOf(false); private set

    private val main = Handler(Looper.getMainLooper())
    private var missCount = 0
    private var rejects = 0
    private var pendingSide: Side? = null
    private var pendingCount = 0
    private var haveSide = false

    /** Vùng vẽ hiện tại (dưới đường xé), chuẩn hoá 0..1 theo khung camera. */
    fun region(): Quad? =
        manualRegion ?: page?.let { drawingRegion(it, sideChoice ?: detectedSide, tear) }

    fun shouldAnalyze(): Boolean = !locked

    /** Gọi từ luồng phân tích. */
    fun onDetection(d: Detection?) {
        main.post { handle(d) }
    }

    private fun handle(d: Detection?) {
        if (locked) return
        if (d == null) {
            missCount++
            if (missCount > 20) tracking = if (page == null) Tracking.SEARCHING else Tracking.LOST
            return
        }
        val prev = page
        if (prev != null) {
            val ratio = d.page.area() / prev.area().coerceAtLeast(1e-6f)
            // Bỏ khung bất thường (tay/bóng che) trừ khi kéo dài -> người dùng dời vở thật
            if ((ratio < 0.75f || ratio > 1.3f) && rejects < 12) { rejects++; return }
        }
        rejects = 0
        missCount = 0
        tracking = Tracking.TRACKING
        page = when {
            prev == null -> d.page
            d.page.maxCornerDelta(prev) < 0.004f -> prev           // chống rung
            else -> prev.lerpTo(d.page, 0.45f)                     // làm mượt
        }
        updateSide(d)
    }

    private fun updateSide(d: Detection) {
        if (!haveSide) { detectedSide = d.side; haveSide = true; return }
        if (!d.sideConfident) return
        if (d.side == detectedSide) { pendingCount = 0; pendingSide = null; return }
        if (d.side == pendingSide) pendingCount++ else { pendingSide = d.side; pendingCount = 1 }
        if (pendingCount >= 10) { detectedSide = d.side; pendingCount = 0; pendingSide = null }
    }

    // ---- khoá / chỉnh tay ----
    fun changeLock(v: Boolean) {
        if (v && region() == null) { message = "Chưa dò thấy trang vở để khoá"; return }
        locked = v
        if (!v) { manualRegion = null; editing = false; rejects = 0 }
    }

    fun startEditing() {
        val r = region() ?: run { message = "Chưa dò thấy trang vở"; return }
        manualRegion = r
        locked = true
        editing = true
    }

    fun finishEditing() { editing = false }

    fun nudgeCorner(i: Int, dx: Float, dy: Float) {
        val q = manualRegion ?: return
        val p = q[i]
        manualRegion = q.withCorner(i, Pt((p.x + dx).coerceIn(0f, 1f), (p.y + dy).coerceIn(0f, 1f)))
    }

    fun rotateImage() { rotation = (rotation + 90) % 360 }

    // ---- nạp ảnh ----
    fun loadImage(uri: Uri) {
        viewModelScope.launch(Dispatchers.Default) {
            withContext(Dispatchers.Main) { busy = true }
            try {
                val ctx = getApplication<Application>()
                val src = ImageDecoder.createSource(ctx.contentResolver, uri)
                var bmp = ImageDecoder.decodeBitmap(src) { decoder, info, _ ->
                    decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                    val w = info.size.width
                    val h = info.size.height
                    val mx = maxOf(w, h)
                    if (mx > MAX_SIDE) {
                        val k = MAX_SIDE.toFloat() / mx
                        decoder.setTargetSize((w * k).toInt().coerceAtLeast(1), (h * k).toInt().coerceAtLeast(1))
                    }
                }
                if (bmp.config != Bitmap.Config.ARGB_8888) bmp = bmp.copy(Bitmap.Config.ARGB_8888, false)
                val e = makeEdges(bmp)
                withContext(Dispatchers.Main) {
                    reference = bmp; edges = e; rotation = 0
                    message = null
                }
            } catch (t: Throwable) {
                withContext(Dispatchers.Main) { message = "Không mở được ảnh: ${t.message}" }
            } finally {
                withContext(Dispatchers.Main) { busy = false }
            }
        }
    }

    /** Ảnh nét viền (Canny) nền trong suốt để đồ theo. */
    private fun makeEdges(src: Bitmap): Bitmap {
        val rgba = Mat(); val gray = Mat(); val ed = Mat()
        val out = Mat(src.height, src.width, CvType.CV_8UC4, Scalar(0.0, 0.0, 0.0, 0.0))
        val k = Imgproc.getStructuringElement(Imgproc.MORPH_RECT, Size(2.0, 2.0))
        try {
            Utils.bitmapToMat(src, rgba)
            Imgproc.cvtColor(rgba, gray, Imgproc.COLOR_RGBA2GRAY)
            Imgproc.GaussianBlur(gray, gray, Size(5.0, 5.0), 0.0)
            Imgproc.Canny(gray, ed, 50.0, 140.0)
            Imgproc.dilate(ed, ed, k)
            out.setTo(Scalar(20.0, 90.0, 200.0, 255.0), ed)
            val bmp = Bitmap.createBitmap(src.width, src.height, Bitmap.Config.ARGB_8888)
            Utils.matToBitmap(out, bmp)
            return bmp
        } finally {
            rgba.release(); gray.release(); ed.release(); out.release(); k.release()
        }
    }

    companion object { private const val MAX_SIDE = 1536 }
}
