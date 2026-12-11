package com.trainig.measure.vision

import com.trainig.measure.core.geom.Polygons
import com.trainig.measure.core.geom.Vec2
import org.opencv.core.Core
import org.opencv.core.CvType
import org.opencv.core.Mat
import org.opencv.core.MatOfDouble
import org.opencv.core.MatOfPoint
import org.opencv.core.Point
import org.opencv.core.Rect
import org.opencv.core.Scalar
import org.opencv.core.Size
import org.opencv.imgproc.Imgproc
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** One segmented object in rectified pixel coordinates. */
data class SegmentedObject(
    val outline: List<Vec2>,
    val holes: List<List<Vec2>>,
    val touchesEdge: Boolean,
    val touchesReference: Boolean,
    /** Openings that look like reflections (glare) rather than holes; not measured. */
    val ignoredHoles: List<List<Vec2>> = emptyList(),
)

/**
 * Decides whether an opening inside an object is a real hole or a reflection on a shiny
 * surface. A real hole shows the bare surface: similar brightness and uniformity to the
 * surface around the reference, not clipped, and bounded by a crisp step edge all round.
 * Glare is usually clipped (white), non-uniform, or fades out softly at its border.
 */
class HoleCheck(
    blurred: Mat,
    img: GrayImage,
    contourPx: List<Vec2>,
    lightBackground: Boolean,
    bgMean: Double,
    bgStd: Double,
    darkMean: Double,
    lightMean: Double,
    outlineEdgeWidth: Double,
) {
    val mean: Double
    val std: Double
    val clipped: Double
    val strongEdgeFraction: Double
    val isRealHole: Boolean

    init {
        val minX = contourPx.minOf { it.x }.toInt().coerceAtLeast(0)
        val minY = contourPx.minOf { it.y }.toInt().coerceAtLeast(0)
        val maxX = contourPx.maxOf { it.x }.toInt().coerceAtMost(blurred.cols() - 1)
        val maxY = contourPx.maxOf { it.y }.toInt().coerceAtMost(blurred.rows() - 1)
        val roi = Rect(minX, minY, maxX - minX + 1, maxY - minY + 1)
        val mask = Mat.zeros(roi.height, roi.width, CvType.CV_8UC1)
        val poly = MatOfPoint(*contourPx.map { Point(it.x - minX, it.y - minY) }.toTypedArray())
        Imgproc.fillPoly(mask, listOf(poly), Scalar(255.0))
        poly.release()
        // Look inside, away from the border (shading from the hole wall, blur).
        // Inset by a few px plus the edge blur, keeping a smaller inset for small holes.
        val inner = Mat()
        var m = mask
        for (k in listOf(2 * (3 + outlineEdgeWidth.roundToInt()) + 1, 5)) {
            Imgproc.erode(mask, inner, Imgproc.getStructuringElement(Imgproc.MORPH_ELLIPSE, Size(k.toDouble(), k.toDouble())))
            if (Core.countNonZero(inner) >= 20) { m = inner; break }
        }
        val sub = blurred.submat(roi)
        val pix = ByteArray(roi.width * roi.height)
        val mb = ByteArray(roi.width * roi.height)
        sub.clone().apply { get(0, 0, pix); release() }
        m.get(0, 0, mb)
        val values = ArrayList<Int>()
        for (i in pix.indices) if (mb[i].toInt() != 0) values += pix[i].toInt() and 0xFF
        values.sort()
        fun pct(p: Double) = if (values.isEmpty()) 0.0 else values[((values.size - 1) * p).toInt()].toDouble()
        // Robust statistics: median level and the 10–90 % spread ignore a thin rim of edge pixels.
        mean = pct(0.5)
        std = (pct(0.9) - pct(0.1)) / 2.56 // ≈ σ for a normal distribution
        clipped = if (values.isEmpty()) 0.0 else values.count { it >= 250 }.toDouble() / values.size
        listOf(mask, inner, sub).forEach { it.release() }

        // Edge crispness: fraction of boundary points with a full object→surface step within ±4 px.
        val contrast = abs(lightMean - darkMean)
        val n = contourPx.size
        var tested = 0
        var strong = 0
        val k = 3
        val rEq = sqrt(Polygons.area(contourPx) / Math.PI)
        val reach = min(4.0, max(1.5, 0.6 * rEq))
        for (i in 0 until n step 3) {
            val tan = contourPx[(i + k) % n] - contourPx[(i - k + n) % n]
            if (tan.length < 1e-6) continue
            val nrm = tan.normalized().perp()
            val a = img.sample(contourPx[i] + nrm * reach)
            val b = img.sample(contourPx[i] - nrm * reach)
            tested++
            if (abs(a - b) >= 0.55 * contrast) strong++
        }
        strongEdgeFraction = if (tested == 0) 1.0 else strong.toDouble() / tested

        val surfaceClipped = if (lightBackground) bgMean >= 245 else false
        val brightnessOk = abs(mean - bgMean) <= max(30.0, 4 * bgStd)
        val uniform = std <= max(12.0, 3 * bgStd + 6)
        val notClipped = surfaceClipped || clipped <= 0.15
        val crisp = strongEdgeFraction >= 0.6 || outlineEdgeWidth > 6
        isRealHole = brightnessOk && uniform && notClipped && crisp
    }
}

data class Segmentation(
    val objects: List<SegmentedObject>,
    /** Otsu threshold and the two class means. */
    val threshold: Double,
    val darkMean: Double,
    val lightMean: Double,
    val lightBackground: Boolean,
    /** Median 10–90 % edge width of object edges, px. */
    val edgeWidthPx: Double,
) {
    val contrast: Double get() = lightMean - darkMean
}

/**
 * Classic segmentation of flat objects on a plain contrasting surface, in the rectified
 * (top-down, metric) image: Otsu threshold on valid pixels outside the reference, polarity
 * from the surface around the border, morphology, then the contour hierarchy (outline,
 * holes, parts inside holes as separate objects) refined to sub-pixel accuracy.
 *
 * A LiteRT segmentation model for shiny/low-contrast objects can replace [foregroundMask];
 * no model ships with v1, so the classic path always runs.
 */
object Segmenter {

    fun segment(
        gray: Mat,
        valid: Mat,
        referenceMask: Mat,
        /** Ring of surface around the reference (same surface the object lies on). */
        surfaceMask: Mat,
        pxPerMm: Double,
        minObjectAreaMm2: Double = 8.0,
        minHoleAreaMm2: Double = 0.4,
        /**
         * Measure only the outer outline: everything inside it (holes, print, reflections,
         * cracks) is filled, and small notches in the edge from glare are closed.
         */
        outlineOnly: Boolean = false,
    ): Segmentation {
        val blurred = Mat()
        val sigma = max(0.7, 0.06 * pxPerMm)
        Imgproc.GaussianBlur(gray, blurred, Size(0.0, 0.0), sigma)

        // Pixels that may belong to object or background.
        val usable = Mat()
        Core.bitwise_not(referenceMask, usable)
        Core.bitwise_and(usable, valid, usable)

        val img = GrayImage.from(blurred)
        val use = GrayImage.from(usable)
        val (t, darkMean, lightMean) = otsu(img, use)

        // Background polarity from the surface right around the reference: the card (or coin)
        // lies on the same surface as the object. The image border is not used because it
        // often shows the table around the paper.
        val band = Mat()
        Core.bitwise_and(surfaceMask, usable, band)
        if (Core.countNonZero(band) < 100) {
            // Fallback: a band along the valid region's border.
            val inner = Mat()
            val bandPx = (5 * pxPerMm).roundToInt().coerceAtLeast(3)
            Imgproc.erode(valid, inner, Imgproc.getStructuringElement(Imgproc.MORPH_RECT, Size(bandPx.toDouble(), bandPx.toDouble())))
            Core.subtract(valid, inner, band)
            Core.bitwise_and(band, usable, band)
            inner.release()
        }
        val bandImg = GrayImage.from(band)
        var light = 0L
        var total = 0L
        for (i in bandImg.data.indices) if (bandImg.data[i].toInt() != 0) {
            total++
            if ((img.data[i].toInt() and 0xFF) > t) light++
        }
        val lightBackground = total == 0L || light * 2 >= total
        // Statistics of the bare surface (background-class pixels of the band).
        var sb = 0.0
        var sb2 = 0.0
        var nb = 0L
        for (i in bandImg.data.indices) if (bandImg.data[i].toInt() != 0) {
            val v = (img.data[i].toInt() and 0xFF).toDouble()
            if ((v > t) == lightBackground) { sb += v; sb2 += v * v; nb++ }
        }
        val bgMean = if (nb > 0) sb / nb else if (lightBackground) lightMean else darkMean
        val bgStd = if (nb > 1) sqrt(max(0.0, sb2 / nb - bgMean * bgMean)) else 4.0
        band.release()

        // Zones for "touches edge / reference" checks.
        val edgeZone = Mat()
        Core.bitwise_not(valid, edgeZone)
        Imgproc.dilate(edgeZone, edgeZone, Imgproc.getStructuringElement(Imgproc.MORPH_RECT, Size(5.0, 5.0)))
        val refZone = Mat()
        Imgproc.dilate(referenceMask, refZone, Imgproc.getStructuringElement(Imgproc.MORPH_RECT, Size(5.0, 5.0)))

        // Foreground mask.
        val fg = Mat()
        Imgproc.threshold(blurred, fg, t, 255.0, if (lightBackground) Imgproc.THRESH_BINARY_INV else Imgproc.THRESH_BINARY)
        Core.bitwise_and(fg, usable, fg)
        // Glare: on a light surface, pixels clearly brighter than the surface cannot be surface
        // (and darker ones on a dark surface). Merge such patches into the object they touch.
        mergeGlare(blurred, fg, usable, edgeZone, lightBackground, bgMean, bgStd, pxPerMm)
        val kOpen = odd(0.25 * pxPerMm)
        val kClose = odd(0.4 * pxPerMm)
        Imgproc.morphologyEx(fg, fg, Imgproc.MORPH_OPEN, Imgproc.getStructuringElement(Imgproc.MORPH_ELLIPSE, Size(kOpen, kOpen)))
        Imgproc.morphologyEx(fg, fg, Imgproc.MORPH_CLOSE, Imgproc.getStructuringElement(Imgproc.MORPH_ELLIPSE, Size(kClose, kClose)))
        if (outlineOnly) fillInterior(fg, pxPerMm)

        val edgeImg = GrayImage.from(edgeZone)
        val refImg = GrayImage.from(refZone)
        edgeZone.release(); refZone.release()

        val contours = ArrayList<MatOfPoint>()
        val hierarchy = Mat()
        Imgproc.findContours(fg, contours, hierarchy, Imgproc.RETR_TREE, Imgproc.CHAIN_APPROX_NONE)
        val h = IntArray(contours.size * 4)
        if (contours.isNotEmpty()) {
            val hi = Mat()
            hierarchy.convertTo(hi, CvType.CV_32SC4)
            hi.get(0, 0, h)
            hi.release()
        }
        hierarchy.release()
        fg.release(); usable.release()

        fun parent(i: Int) = h[i * 4 + 3]
        fun depth(i: Int): Int {
            var d = 0
            var p = parent(i)
            while (p >= 0) { d++; p = parent(p) }
            return d
        }
        val pts = contours.map { c -> c.toArray().map { Vec2(it.x, it.y) }.also { c.release() } }
        val pxArea = pxPerMm * pxPerMm
        val level = t
        val edgeWidths = ArrayList<Double>()
        val objects = ArrayList<SegmentedObject>()
        for (i in pts.indices) {
            if (depth(i) % 2 != 0) continue
            if (Polygons.area(pts[i]) < minObjectAreaMm2 * pxArea) continue
            val touchesEdge = pts[i].any { edgeImg.at(it.x.toInt(), it.y.toInt()) != 0 }
            val touchesRef = pts[i].any { refImg.at(it.x.toInt(), it.y.toInt()) != 0 }
            val outlineWidths = ArrayList<Double>()
            val outline = refine(img, pts[i], level, outlineWidths)
            edgeWidths += outlineWidths
            val outlineEdge = outlineWidths.sorted().let { if (it.isEmpty()) 2.0 else it[it.size / 2] }
            val holes = ArrayList<List<Vec2>>()
            val ignored = ArrayList<List<Vec2>>()
            for (j in pts.indices) {
                if (parent(j) != i || Polygons.area(pts[j]) < minHoleAreaMm2 * pxArea) continue
                val refined = refine(img, pts[j], level, ArrayList())
                val check = HoleCheck(blurred, img, pts[j], lightBackground, bgMean, bgStd, darkMean, lightMean, outlineEdge)
                if (check.isRealHole) holes += refined else ignored += refined
            }
            objects += SegmentedObject(outline, holes, touchesEdge, touchesRef, ignored)
        }
        blurred.release()
        edgeWidths.sort()
        val ew = if (edgeWidths.isEmpty()) 2.0 else edgeWidths[edgeWidths.size / 2]
        return Segmentation(objects, t, darkMean, lightMean, lightBackground, ew)
    }

    /**
     * Adds glare patches to [fg]: connected regions clearly brighter than the surface (darker
     * on a dark surface) that touch an object and lie within that object's bounding box. Such
     * pixels can't be bare surface; without this, edge glare bites notches into the outline
     * and splits objects. Regions reaching the image border, or extending beyond the object
     * (e.g. a brighter-lit part of the paper), are left alone.
     */
    private fun mergeGlare(
        blurred: Mat, fg: Mat, usable: Mat, edgeZone: Mat,
        lightBackground: Boolean, bgMean: Double, bgStd: Double, pxPerMm: Double,
    ) {
        val margin = max(10.0, 4 * bgStd)
        val glare = Mat()
        if (lightBackground) {
            if (bgMean + margin >= 254) { glare.release(); return } // surface already near white
            Imgproc.threshold(blurred, glare, bgMean + margin, 255.0, Imgproc.THRESH_BINARY)
        } else {
            if (bgMean - margin <= 1) { glare.release(); return }
            Imgproc.threshold(blurred, glare, bgMean - margin, 255.0, Imgproc.THRESH_BINARY_INV)
        }
        Core.bitwise_and(glare, usable, glare)
        val gLabels = Mat(); val gStats = Mat(); val gCent = Mat()
        val nG = Imgproc.connectedComponentsWithStats(glare, gLabels, gStats, gCent, 8, CvType.CV_32S)
        if (nG <= 1) { listOf(glare, gLabels, gStats, gCent).forEach { it.release() }; return }
        // Between glare and the dark object there is a thin band of mid-grey (blur, anti-aliasing)
        // that belongs to neither, so adjacency is tested against a slightly grown object mask.
        val gap = (0.3 * pxPerMm).roundToInt().coerceIn(2, 6)
        val grow = Imgproc.getStructuringElement(Imgproc.MORPH_ELLIPSE, Size(2.0 * gap + 1, 2.0 * gap + 1))
        val fgGrown = Mat()
        Imgproc.dilate(fg, fgGrown, grow)
        val fLabels = Mat(); val fStats = Mat(); val fCent = Mat()
        Imgproc.connectedComponentsWithStats(fgGrown, fLabels, fStats, fCent, 8, CvType.CV_32S)
        fgGrown.release()
        val tol = (1.0 * pxPerMm).roundToInt()
        fun stat(m: Mat, row: Int, col: Int) = m.get(row, col)[0].toInt()
        for (g in 1 until nG) {
            val x = stat(gStats, g, Imgproc.CC_STAT_LEFT)
            val y = stat(gStats, g, Imgproc.CC_STAT_TOP)
            val w = stat(gStats, g, Imgproc.CC_STAT_WIDTH)
            val h = stat(gStats, g, Imgproc.CC_STAT_HEIGHT)
            val x0 = (x - gap - 1).coerceAtLeast(0)
            val y0 = (y - gap - 1).coerceAtLeast(0)
            val x1 = (x + w + gap + 1).coerceAtMost(fg.cols())
            val y1 = (y + h + gap + 1).coerceAtMost(fg.rows())
            val roi = Rect(x0, y0, x1 - x0, y1 - y0)
            val rw = roi.width
            val gl = IntArray(roi.width * roi.height).also { gLabels.submat(roi).clone().apply { get(0, 0, it); release() } }
            val fl = IntArray(roi.width * roi.height).also { fLabels.submat(roi).clone().apply { get(0, 0, it); release() } }
            val ez = ByteArray(roi.width * roi.height).also { edgeZone.submat(roi).clone().apply { get(0, 0, it); release() } }
            val touched = HashSet<Int>()
            var atBorder = false
            scan@ for (yy in 0 until roi.height) for (xx in 0 until rw) {
                val idx = yy * rw + xx
                if (gl[idx] != g) continue
                if (ez[idx].toInt() != 0) { atBorder = true; break@scan }
                if (xx > 0 && fl[idx - 1] > 0) touched += fl[idx - 1]
                if (xx < rw - 1 && fl[idx + 1] > 0) touched += fl[idx + 1]
                if (yy > 0 && fl[idx - rw] > 0) touched += fl[idx - rw]
                if (yy < roi.height - 1 && fl[idx + rw] > 0) touched += fl[idx + rw]
            }
            if (atBorder || touched.isEmpty()) continue
            // Union bounding box of the touched object parts.
            var bx0 = Int.MAX_VALUE; var by0 = Int.MAX_VALUE; var bx1 = Int.MIN_VALUE; var by1 = Int.MIN_VALUE
            for (f in touched) {
                val fx = stat(fStats, f, Imgproc.CC_STAT_LEFT)
                val fy = stat(fStats, f, Imgproc.CC_STAT_TOP)
                bx0 = min(bx0, fx); by0 = min(by0, fy)
                bx1 = max(bx1, fx + stat(fStats, f, Imgproc.CC_STAT_WIDTH))
                by1 = max(by1, fy + stat(fStats, f, Imgproc.CC_STAT_HEIGHT))
            }
            if (x < bx0 - tol || y < by0 - tol || x + w > bx1 + tol || y + h > by1 + tol) continue
            // Paint this glare component into the foreground, grown by the gap width so it joins
            // the object — but the growth only takes pixels that don't look like bare surface,
            // so the outline doesn't spill outward where glare meets the paper.
            val comp = ByteArray(roi.width * roi.height)
            for (idx in gl.indices) if (gl[idx] == g) comp[idx] = 255.toByte()
            val compMat = Mat(roi.height, roi.width, CvType.CV_8UC1)
            compMat.put(0, 0, comp)
            val grown = Mat()
            Imgproc.dilate(compMat, grown, grow)
            val surfaceLike = Mat()
            val bl = blurred.submat(roi)
            Core.inRange(bl, Scalar(bgMean - margin), Scalar(bgMean + margin), surfaceLike)
            Core.bitwise_not(surfaceLike, surfaceLike)
            Core.bitwise_and(grown, surfaceLike, grown)
            Core.bitwise_or(grown, compMat, grown)
            val us = usable.submat(roi)
            Core.bitwise_and(grown, us, grown)
            val sub = fg.submat(roi)
            Core.bitwise_or(sub, grown, sub)
            listOf(compMat, grown, surfaceLike, bl, us, sub).forEach { it.release() }
        }
        listOf(glare, gLabels, gStats, gCent, fLabels, fStats, fCent, grow).forEach { it.release() }
    }

    /**
     * Closes edge notches up to ~1 mm wide (glare or a chipped edge biting into the outline),
     * then fills every outer contour solid so nothing inside it can become a hole or a
     * separate object.
     */
    private fun fillInterior(fg: Mat, pxPerMm: Double) {
        val k = odd(1.0 * pxPerMm)
        Imgproc.morphologyEx(fg, fg, Imgproc.MORPH_CLOSE, Imgproc.getStructuringElement(Imgproc.MORPH_ELLIPSE, Size(k, k)))
        val outer = ArrayList<MatOfPoint>()
        val hierarchy = Mat()
        val tmp = fg.clone()
        Imgproc.findContours(tmp, outer, hierarchy, Imgproc.RETR_EXTERNAL, Imgproc.CHAIN_APPROX_SIMPLE)
        Imgproc.drawContours(fg, outer, -1, Scalar(255.0), -1)
        tmp.release(); hierarchy.release()
        outer.forEach { it.release() }
    }

    private fun odd(v: Double): Double {
        val i = v.roundToInt().coerceAtLeast(1)
        return (if (i % 2 == 0) i + 1 else i).toDouble()
    }

    /** Otsu threshold over masked pixels; returns (threshold, mean below, mean above). */
    fun otsu(img: GrayImage, mask: GrayImage): Triple<Double, Double, Double> {
        val hist = LongArray(256)
        var n = 0L
        for (i in img.data.indices) if (mask.data[i].toInt() != 0) {
            hist[img.data[i].toInt() and 0xFF]++; n++
        }
        if (n == 0L) return Triple(128.0, 0.0, 255.0)
        var sum = 0.0
        for (i in 0..255) sum += i * hist[i].toDouble()
        var sumB = 0.0
        var wB = 0L
        var best = 0.0
        var bestT = 128
        for (tt in 0..255) {
            wB += hist[tt]
            if (wB == 0L) continue
            val wF = n - wB
            if (wF == 0L) break
            sumB += tt * hist[tt].toDouble()
            val mB = sumB / wB
            val mF = (sum - sumB) / wF
            val between = wB.toDouble() * wF.toDouble() * (mB - mF) * (mB - mF)
            if (between > best) { best = between; bestT = tt }
        }
        var s0 = 0.0; var c0 = 0L; var s1 = 0.0; var c1 = 0L
        for (i in 0..255) if (i <= bestT) { s0 += i * hist[i].toDouble(); c0 += hist[i] } else { s1 += i * hist[i].toDouble(); c1 += hist[i] }
        return Triple(bestT + 0.5, if (c0 > 0) s0 / c0 else 0.0, if (c1 > 0) s1 / c1 else 255.0)
    }

    /**
     * Moves each pixel contour point along its normal to where the blurred intensity
     * crosses the midpoint between the local object and background levels.
     */
    fun refine(img: GrayImage, contour: List<Vec2>, globalLevel: Double, edgeWidths: MutableList<Double>): List<Vec2> {
        val n = contour.size
        if (n < 8) return contour
        val k = 3
        val radius = 3.0
        val step = 0.25
        val cnt = (2 * radius / step).toInt() + 1
        val prof = DoubleArray(cnt)
        val out = ArrayList<Vec2>(n)
        for (i in 0 until n) {
            val p = contour[i]
            val tan = contour[(i + k) % n] - contour[(i - k + n) % n]
            if (tan.length < 1e-6) { out += p; continue }
            val nrm = tan.normalized().perp()
            for (j in 0 until cnt) prof[j] = img.sample(p + nrm * (-radius + j * step))
            val lo = minOf(prof.first(), prof.last())
            val hi = maxOf(prof.first(), prof.last())
            val level = if (hi - lo > 15) (prof.first() + prof.last()) / 2 else globalLevel
            var bestS = Double.NaN
            for (j in 1 until cnt) {
                val a = prof[j - 1] - level
                val b = prof[j] - level
                if ((a <= 0 && b > 0) || (a >= 0 && b < 0)) {
                    val s = -radius + (j - 1 + a / (a - b)) * step
                    if (bestS.isNaN() || abs(s) < abs(bestS)) bestS = s
                }
            }
            if (bestS.isNaN() || abs(bestS) > 2.0) { out += p; continue }
            out += p + nrm * bestS
            if (i % 8 == 0 && hi - lo > 25) {
                // Edge width from the steepest slope: contrast / max gradient.
                var g = 0.0
                for (j in 1 until cnt) g = max(g, abs(prof[j] - prof[j - 1]) / step)
                if (g > 0) edgeWidths += (hi - lo) / g
            }
        }
        // Light smoothing removes residual pixel-grid noise without moving straight edges.
        val sm = ArrayList<Vec2>(n)
        for (i in 0 until n) {
            sm += (out[(i - 1 + n) % n] + out[i] * 2.0 + out[(i + 1) % n]) / 4.0
        }
        return sm
    }
}
