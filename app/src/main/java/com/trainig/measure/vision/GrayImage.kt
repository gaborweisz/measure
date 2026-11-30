package com.trainig.measure.vision

import com.trainig.measure.core.geom.Vec2
import org.opencv.core.CvType
import org.opencv.core.Mat
import kotlin.math.floor

/** 8-bit grayscale image held in a Kotlin array, for fast per-pixel sub-pixel sampling. */
class GrayImage(val width: Int, val height: Int, val data: ByteArray) {

    fun at(x: Int, y: Int): Int = data[y * width + x].toInt() and 0xFF

    /** Bilinear sample; coordinates are clamped to the image. */
    fun sample(x: Double, y: Double): Double {
        val cx = x.coerceIn(0.0, width - 1.001)
        val cy = y.coerceIn(0.0, height - 1.001)
        val x0 = floor(cx).toInt()
        val y0 = floor(cy).toInt()
        val fx = cx - x0
        val fy = cy - y0
        val i = y0 * width + x0
        val a = data[i].toInt() and 0xFF
        val b = data[i + 1].toInt() and 0xFF
        val c = data[i + width].toInt() and 0xFF
        val d = data[i + width + 1].toInt() and 0xFF
        return (a * (1 - fx) + b * fx) * (1 - fy) + (c * (1 - fx) + d * fx) * fy
    }

    fun sample(p: Vec2) = sample(p.x, p.y)

    fun inside(p: Vec2, margin: Double = 0.0) =
        p.x >= margin && p.y >= margin && p.x <= width - 1 - margin && p.y <= height - 1 - margin

    companion object {
        fun from(mat: Mat): GrayImage {
            require(mat.type() == CvType.CV_8UC1) { "Expected CV_8UC1" }
            val m = if (mat.isContinuous) mat else mat.clone()
            val bytes = ByteArray(m.rows() * m.cols())
            m.get(0, 0, bytes)
            if (m !== mat) m.release()
            return GrayImage(mat.cols(), mat.rows(), bytes)
        }
    }
}
