package com.trainig.measure.vision

import com.trainig.measure.core.geom.Ellipse
import com.trainig.measure.core.geom.Fits
import com.trainig.measure.core.geom.Vec2
import org.opencv.core.Mat
import org.opencv.core.Rect
import org.opencv.core.Size
import org.opencv.imgproc.Imgproc
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

data class CoinFit(val ellipse: Ellipse, val rmsPx: Double, val points: Int, val rim: List<Vec2>)

/** Finds a coin's rim: Hough circle for a coarse guess, then a sub-pixel ellipse fit. */
object CoinDetector {

    /** Candidate circles (centre, radius) in [gray]'s pixel coordinates. */
    fun findCircles(gray: Mat): List<Pair<Vec2, Double>> {
        val minDim = min(gray.rows(), gray.cols()).toDouble()
        val blurred = Mat()
        Imgproc.medianBlur(gray, blurred, 5)
        val circles = Mat()
        Imgproc.HoughCircles(
            blurred, circles, Imgproc.HOUGH_GRADIENT, 1.2, minDim / 8,
            120.0, 40.0, (minDim / 40).toInt(), (minDim / 4).toInt(),
        )
        val out = ArrayList<Pair<Vec2, Double>>()
        for (i in 0 until circles.cols()) {
            val c = circles.get(0, i) ?: continue
            out += Vec2(c[0], c[1]) to c[2]
        }
        blurred.release(); circles.release()
        return out
    }

    /** Picks the circle containing [tap] (or nearest to it); without a tap, the strongest one. */
    fun pick(circles: List<Pair<Vec2, Double>>, tap: Vec2?): Pair<Vec2, Double>? {
        if (circles.isEmpty()) return null
        if (tap == null) return circles.first()
        return circles.minByOrNull { (c, r) -> (c.distanceTo(tap) - r).coerceAtLeast(0.0) + 0.01 * c.distanceTo(tap) }
    }

    /** Radial sub-pixel edge search from the rough centre, then robust ellipse fit. */
    fun refine(img: GrayImage, center: Vec2, radius: Double): CoinFit? {
        val rays = 360
        val pts = ArrayList<Vec2>()
        val step = 0.5
        for (k in 0 until rays) {
            val dir = Vec2(cos(2 * PI * k / rays), sin(2 * PI * k / rays))
            val r0 = radius * 0.75
            val r1 = radius * 1.25
            val cnt = ((r1 - r0) / step).toInt()
            if (!img.inside(center + dir * r1, 2.0)) continue
            val prof = DoubleArray(cnt) { img.sample(center + dir * (r0 + it * step)) }
            var best = -1
            var bestG = 0.0
            for (i in 1 until cnt - 1) {
                val g = abs(prof[i + 1] - prof[i - 1])
                if (g > bestG) { bestG = g; best = i }
            }
            if (best < 2 || best > cnt - 3 || bestG < 8) continue
            val gm = abs(prof[best] - prof[best - 2])
            val gp = abs(prof[best + 2] - prof[best])
            val den = gm - 2 * bestG + gp
            val off = if (abs(den) > 1e-9) (0.5 * (gm - gp) / den).coerceIn(-0.5, 0.5) else 0.0
            pts += center + dir * (r0 + (best + off) * step)
        }
        if (pts.size < 60) return null
        var e = Fits.fitEllipse(pts) ?: return null
        var kept: List<Vec2> = pts
        repeat(3) {
            val rms = Fits.ellipseRms(e, kept)
            val next = kept.filter { e.distance(it) <= maxOf(2.5 * rms, 0.7) }
            if (next.size < 40 || next.size == kept.size) return@repeat
            kept = next
            e = Fits.fitEllipse(kept) ?: return null
        }
        return CoinFit(e, Fits.ellipseRms(e, kept), kept.size, kept)
    }

    /**
     * True if the centre and the outer ring differ clearly in colour (e.g. €1, €2, 100 Ft).
     * [bgr] is the full colour image.
     */
    fun looksBimetallic(bgr: Mat, center: Vec2, radius: Double): Boolean {
        val x0 = (center.x - radius).toInt().coerceAtLeast(0)
        val y0 = (center.y - radius).toInt().coerceAtLeast(0)
        val x1 = (center.x + radius).toInt().coerceAtMost(bgr.cols() - 1)
        val y1 = (center.y + radius).toInt().coerceAtMost(bgr.rows() - 1)
        if (x1 - x0 < 8 || y1 - y0 < 8) return false
        val roi = bgr.submat(Rect(x0, y0, x1 - x0, y1 - y0))
        val small = Mat()
        val n = 64
        Imgproc.resize(roi, small, Size(n.toDouble(), n.toDouble()), 0.0, 0.0, Imgproc.INTER_AREA)
        val lab = Mat()
        Imgproc.cvtColor(small, lab, Imgproc.COLOR_BGR2Lab)
        val bytes = ByteArray(n * n * 3)
        lab.get(0, 0, bytes)
        roi.release(); small.release(); lab.release()
        val cx = (center.x - x0) / (x1 - x0) * n
        val cy = (center.y - y0) / (y1 - y0) * n
        val rr = radius / (x1 - x0) * n
        val inner = DoubleArray(3)
        val outer = DoubleArray(3)
        var ni = 0
        var no = 0
        for (y in 0 until n) for (x in 0 until n) {
            val d = sqrt((x - cx) * (x - cx) + (y - cy) * (y - cy)) / rr
            val i = (y * n + x) * 3
            if (d < 0.45) {
                for (c in 0..2) inner[c] += (bytes[i + c].toInt() and 0xFF).toDouble(); ni++
            } else if (d in 0.72..0.9) {
                for (c in 0..2) outer[c] += (bytes[i + c].toInt() and 0xFF).toDouble(); no++
            }
        }
        if (ni == 0 || no == 0) return false
        // OpenCV 8-bit Lab: L scaled to 0..255, a/b offset by 128. Compare chroma mainly.
        val da = inner[1] / ni - outer[1] / no
        val db = inner[2] / ni - outer[2] / no
        val dl = (inner[0] / ni - outer[0] / no) * 100 / 255
        return sqrt(da * da + db * db + 0.3 * dl * dl) > 9
    }
}
