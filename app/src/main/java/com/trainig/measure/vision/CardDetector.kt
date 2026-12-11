package com.trainig.measure.vision

import com.trainig.measure.core.References
import com.trainig.measure.core.geom.Fits
import com.trainig.measure.core.geom.Line
import com.trainig.measure.core.geom.Vec2
import com.trainig.measure.core.geom.mean
import org.opencv.core.Core
import org.opencv.core.Mat
import org.opencv.core.MatOfInt
import org.opencv.core.MatOfPoint
import org.opencv.core.MatOfPoint2f
import org.opencv.core.Point
import org.opencv.core.Size
import org.opencv.imgproc.Imgproc
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/** Four card corners in image pixels, ordered clockwise from top-left (image y axis down). */
data class Quad(val corners: List<Vec2>) {
    fun scaled(s: Double) = Quad(corners.map { it * s })
    fun side(i: Int) = corners[i] to corners[(i + 1) % 4]
    fun sideLength(i: Int) = corners[i].distanceTo(corners[(i + 1) % 4])
    val center: Vec2 get() = corners.mean()
}

/** Sub-pixel card fit: four edge lines and their intersections. */
data class RefinedCard(
    val quad: Quad,
    val lines: List<Line>,
    /** RMS residual of edge points to their fitted lines, px. */
    val rmsPx: Double,
    /** Average number of edge points per side. */
    val pointsPerSide: Int,
)

/**
 * Finds an ID-1 card (85.60 × 53.98 mm). Coarse detection uses contours on a downscaled
 * image; refinement fits each straight edge as a line through hundreds of sub-pixel edge
 * points (skipping the rounded corners) and takes the corners as line intersections.
 */
object CardDetector {

    private const val MIN_AREA_FRACTION = 0.01
    private const val MAX_AREA_FRACTION = 0.9

    /** Coarse quad in the pixel coordinates of [gray]. */
    fun findQuad(gray: Mat): Quad? {
        val imgArea = gray.rows().toDouble() * gray.cols()
        val blurred = Mat()
        Imgproc.GaussianBlur(gray, blurred, Size(5.0, 5.0), 0.0)
        val candidates = ArrayList<Pair<Quad, Double>>()

        // Pass 1: Canny edges, closed with a small dilation.
        val edges = Mat()
        Imgproc.Canny(blurred, edges, 30.0, 90.0)
        Imgproc.dilate(edges, edges, Imgproc.getStructuringElement(Imgproc.MORPH_RECT, Size(3.0, 3.0)))
        collectQuads(edges, imgArea, candidates)
        edges.release()

        // Pass 2: Otsu threshold (both polarities), helps for low-contrast print on the card.
        val bin = Mat()
        Imgproc.threshold(blurred, bin, 0.0, 255.0, Imgproc.THRESH_BINARY or Imgproc.THRESH_OTSU)
        collectQuads(bin, imgArea, candidates)
        Core.bitwise_not(bin, bin)
        collectQuads(bin, imgArea, candidates)
        bin.release()
        blurred.release()

        return candidates.minByOrNull { it.second }?.first
    }

    private fun collectQuads(binary: Mat, imgArea: Double, out: MutableList<Pair<Quad, Double>>) {
        val contours = ArrayList<MatOfPoint>()
        val hierarchy = Mat()
        Imgproc.findContours(binary.clone(), contours, hierarchy, Imgproc.RETR_LIST, Imgproc.CHAIN_APPROX_SIMPLE)
        hierarchy.release()
        for (c in contours) {
            val area = Imgproc.contourArea(c)
            if (area < MIN_AREA_FRACTION * imgArea || area > MAX_AREA_FRACTION * imgArea) {
                c.release(); continue
            }
            val hullIdx = MatOfInt()
            Imgproc.convexHull(c, hullIdx)
            val pts = c.toArray()
            val hullPts = hullIdx.toArray().map { pts[it] }
            hullIdx.release()
            c.release()
            val hull2f = MatOfPoint2f(*hullPts.toTypedArray())
            val peri = Imgproc.arcLength(hull2f, true)
            val approx = MatOfPoint2f()
            Imgproc.approxPolyDP(hull2f, approx, 0.02 * peri, true)
            val poly = approx.toArray()
            hull2f.release(); approx.release()
            if (poly.size != 4) continue
            val quad = orderClockwise(poly.map { Vec2(it.x, it.y) })
            val score = quadScore(quad) ?: continue
            // Prefer card-like aspect ratio; mild preference for larger quads.
            out += quad to (score - 0.05 * sqrt(area / imgArea))
        }
    }

    /** Lower is better; null if the quad is not card-like. */
    private fun quadScore(q: Quad): Double? {
        val s = (0..3).map { q.sideLength(it) }
        val pairA = (s[0] + s[2]) / 2
        val pairB = (s[1] + s[3]) / 2
        if (min(pairA, pairB) < 10) return null
        val aspect = max(pairA, pairB) / min(pairA, pairB)
        if (aspect !in 1.3..1.9) return null
        if (abs(s[0] - s[2]) / pairA > 0.25 || abs(s[1] - s[3]) / pairB > 0.25) return null
        for (i in 0..3) {
            val a = q.corners[(i + 3) % 4] - q.corners[i]
            val b = q.corners[(i + 1) % 4] - q.corners[i]
            val ang = Math.toDegrees(acos(((a dot b) / (a.length * b.length)).coerceIn(-1.0, 1.0)))
            if (abs(ang - 90) > 25) return null
        }
        return abs(aspect - References.CARD_ASPECT)
    }

    fun orderClockwise(pts: List<Vec2>): Quad {
        val c = pts.mean()
        val sorted = pts.sortedBy { (it - c).angle } // angle increases clockwise on screen (y down)
        val start = sorted.indices.minBy { sorted[it].x + sorted[it].y }
        return Quad(List(4) { sorted[(start + it) % 4] })
    }

    fun touchesBorder(q: Quad, width: Int, height: Int, margin: Double): Boolean =
        q.corners.any { it.x < margin || it.y < margin || it.x > width - 1 - margin || it.y > height - 1 - margin }

    /**
     * Card edge position along the outward normal [n] at [p0], or null. Returns (point, signed slope).
     *
     * Takes the outermost strong gradient peak rather than the strongest one: printing,
     * the chip, embossing or a coloured border just inside the card edge often have more
     * contrast than the card-to-surface edge, and picking them shrinks the card (and so
     * makes every measured object too small).
     */
    private fun edgeAlong(img: GrayImage, p0: Vec2, n: Vec2, radius: Double, step: Double = 0.5): Pair<Vec2, Double>? {
        val count = (2 * radius / step).toInt() + 1
        val prof = DoubleArray(count) { img.sample(p0 + n * (-radius + it * step)) }
        val grad = DoubleArray(count)
        var maxG = 0.0
        for (i in 1 until count - 1) {
            grad[i] = (prof[i + 1] - prof[i - 1]) / (2 * step)
            maxG = max(maxG, abs(grad[i]))
        }
        if (maxG < 1e-9) return null
        // Outermost local maximum of |gradient| that is at least 40 % of the strongest.
        var best = -1
        for (i in count - 3 downTo 2) {
            val a = abs(grad[i])
            if (a >= 0.4 * maxG && a >= abs(grad[i - 1]) && a >= abs(grad[i + 1])) { best = i; break }
        }
        if (best <= 1 || best >= count - 2) return null
        val gm = grad[best - 1]
        val gp = grad[best + 1]
        val g0 = grad[best]
        val den = gm - 2 * g0 + gp
        val off = if (abs(den) > 1e-9) (0.5 * (gm - gp) / den).coerceIn(-0.5, 0.5) else 0.0
        val s = -radius + (best + off) * step
        return (p0 + n * s) to g0
    }

    private fun fitSide(img: GrayImage, a: Vec2, b: Vec2, center: Vec2, radius: Double): Pair<Line, Pair<Double, Int>>? {
        val len = a.distanceTo(b)
        val dir = (b - a).normalized()
        // Normal pointing away from the card centre.
        val n = dir.perp().let { if ((it dot ((a + b) / 2.0 - center)) < 0) it * -1.0 else it }
        val count = (len / 2).toInt().coerceIn(40, 500)
        val samples = ArrayList<Pair<Vec2, Double>>()
        for (k in 0 until count) {
            val t = 0.12 + 0.76 * k / (count - 1)
            val p0 = a + (b - a) * t
            if (!img.inside(p0, radius + 2)) continue
            edgeAlong(img, p0, n, radius)?.let { samples += it }
        }
        if (samples.size < 15) return null
        val positive = samples.count { it.second > 0 }
        val majority = positive * 2 >= samples.size
        val pts = samples.filter { (it.second > 0) == majority }.map { it.first }
        val fit = Fits.fitLineRobust(pts, k = 2.5, iterations = 4, minResidual = 0.7) ?: return null
        return fit.line to (fit.rms to fit.count)
    }

    /** Sub-pixel refinement on the full-resolution image, starting from a coarse quad. */
    fun refine(img: GrayImage, coarse: Quad): RefinedCard? {
        val minSide = (0..3).minOf { coarse.sideLength(it) }
        var quad = coarse
        var lines: List<Line> = emptyList()
        var rms = 0.0
        var n = 0
        // Pass 1 with a wide search window, pass 2 narrow around the fitted lines.
        for (radius in listOf(max(8.0, 0.03 * minSide), 4.0)) {
            val fits = (0..3).map { i ->
                val (a, b) = quad.side(i)
                fitSide(img, a, b, quad.center, radius) ?: return null
            }
            lines = fits.map { it.first }
            rms = fits.map { it.second.first }.average()
            n = fits.map { it.second.second }.average().toInt()
            val corners = (0..3).map { i -> lines[(i + 3) % 4].intersect(lines[i]) ?: return null }
            quad = Quad(corners)
        }
        // Sanity: refined corners must stay near the coarse ones.
        val tol = 0.08 * minSide
        if ((0..3).any { quad.corners[it].distanceTo(coarse.corners[it]) > tol }) return null
        return RefinedCard(quad, lines, rms, n)
    }

    /**
     * Median 10–90 % edge rise width across the card edges, in px. Small = sharp.
     * Returns null if there is too little contrast to judge.
     */
    fun edgeWidth(img: GrayImage, q: Quad, samplesPerSide: Int = 16, radius: Double = 8.0): Double? {
        val widths = ArrayList<Double>()
        for (i in 0..3) {
            val (a, b) = q.side(i)
            val n = (b - a).normalized().perp()
            for (k in 0 until samplesPerSide) {
                val t = 0.2 + 0.6 * k / (samplesPerSide - 1)
                val p0 = a + (b - a) * t
                if (!img.inside(p0, radius + 1)) continue
                val step = 0.5
                val cnt = (2 * radius / step).toInt() + 1
                val prof = DoubleArray(cnt) { img.sample(p0 + n * (-radius + it * step)) }
                val lo = prof.take(4).average()
                val hi = prof.takeLast(4).average()
                val contrast = hi - lo
                if (abs(contrast) < 20) continue
                fun cross(level: Double): Double? {
                    for (j in 1 until cnt) {
                        val u = (prof[j - 1] - level) / contrast
                        val v = (prof[j] - level) / contrast
                        if (u <= 0 && v > 0) return (j - 1 + (-u) / (v - u)) * step
                    }
                    return null
                }
                val x10 = cross(lo + 0.1 * contrast) ?: continue
                val x90 = cross(lo + 0.9 * contrast) ?: continue
                widths += abs(x90 - x10)
            }
        }
        if (widths.size < 8) return null
        widths.sort()
        return widths[widths.size / 2]
    }

    fun toPoints(q: Quad): MatOfPoint = MatOfPoint(*q.corners.map { Point(it.x, it.y) }.toTypedArray())
}
