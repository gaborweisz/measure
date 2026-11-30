package com.trainig.measure.core

import com.trainig.measure.core.geom.Fits
import com.trainig.measure.core.geom.Polygons
import com.trainig.measure.core.geom.Vec2
import com.trainig.measure.core.model.Dimension
import com.trainig.measure.core.model.DimensionKind
import com.trainig.measure.core.model.ShapeFit
import com.trainig.measure.core.model.ShapeType
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Classifies a closed contour (plane mm) by fitting candidate models and keeping the
 * simplest whose RMS fit error is under the tolerance:
 * circle → rectangle/square → ellipse → slot → regular polygon → irregular.
 * Dimensions are returned without uncertainty; [ObjectMeasurer] adds it.
 */
object ShapeClassifier {

    private const val CIRCLE_AXIS_DIFF_MM = 0.3
    private const val SQUARE_DIFF_MM = 0.2
    private const val RIGHT_ANGLE_TOL_RAD = 2.0 * PI / 180

    fun classify(points: List<Vec2>, toleranceMm: Double = 0.1, forced: ShapeType? = null): ShapeFit {
        if (points.size < 8) return irregular(points)
        if (forced != null) {
            val f = when (forced) {
                ShapeType.CIRCLE -> fitCircle(points, force = true)
                ShapeType.ELLIPSE -> fitEllipse(points)
                ShapeType.RECTANGLE, ShapeType.SQUARE -> fitRectangle(points, force = true)
                ShapeType.SLOT -> fitSlot(points, force = true)
                ShapeType.POLYGON -> fitPolygon(points, force = true)
                ShapeType.IRREGULAR -> null
            }
            return f ?: irregular(points)
        }
        fitCircle(points, force = false)?.let { if (it.rms < toleranceMm) return it }
        fitRectangle(points, force = false)?.let { if (it.rms < toleranceMm) return it }
        fitEllipse(points)?.let { if (it.rms < toleranceMm) return it }
        fitSlot(points, force = false)?.let { if (it.rms < toleranceMm) return it }
        fitPolygon(points, force = false)?.let { if (it.rms < toleranceMm) return it }
        return irregular(points)
    }

    // ---- circle / ellipse -------------------------------------------------------------

    fun fitCircle(points: List<Vec2>, force: Boolean): ShapeFit? {
        val e = Fits.fitEllipse(points)
        val c = Fits.fitCircle(points) ?: return null
        val axisDiff = if (e != null) 2 * (e.a - e.b) else 0.0
        if (!force && (e == null || axisDiff > CIRCLE_AXIS_DIFF_MM)) return null
        val rms = if (e != null && !force) trimmedRms(points.map { e.distance(it) })
        else trimmedRms(points.map { it.distanceTo(c.center) - c.radius })
        val dims = buildList {
            add(Dimension(DimensionKind.DIAMETER, 2 * c.radius))
            if (axisDiff >= 0.05) add(Dimension(DimensionKind.ROUNDNESS, axisDiff))
        }
        return ShapeFit(
            ShapeType.CIRCLE, c.center, 0.0, rms, dims,
            radius = c.radius, a = e?.a ?: c.radius, b = e?.b ?: c.radius,
        )
    }

    fun fitEllipse(points: List<Vec2>): ShapeFit? {
        val e = Fits.fitEllipse(points) ?: return null
        return ShapeFit(
            ShapeType.ELLIPSE, e.center, e.angle, trimmedRms(points.map { e.distance(it) }),
            listOf(Dimension(DimensionKind.MAJOR_AXIS, 2 * e.a), Dimension(DimensionKind.MINOR_AXIS, 2 * e.b)),
            a = e.a, b = e.b,
        )
    }

    // ---- rectangle ------------------------------------------------------------------

    /**
     * Fit error used for classification: RMS of the best 90 % of residuals. A few outlying
     * edge points (a glare notch, a burr, a speck of dust on the edge) must not turn a
     * rectangle into "irregular"; a genuinely different shape still has large residuals
     * along most of its boundary.
     */
    fun trimmedRms(residuals: List<Double>, keep: Double = 0.9): Double {
        if (residuals.isEmpty()) return 0.0
        val s = residuals.map { abs(it) }.sorted()
        val n = (s.size * keep).toInt().coerceAtLeast(1)
        var acc = 0.0
        for (i in 0 until n) acc += s[i] * s[i]
        return sqrt(acc / n)
    }

    /** Linear regression v = a + b·u, iteratively ignoring outliers (notches, burrs). */
    private fun regress(us: List<Double>, vs: List<Double>): Pair<Double, Double>? {
        var u = us
        var v = vs
        var fit = regressOnce(u, v) ?: return null
        repeat(3) {
            val res = u.indices.map { v[it] - (fit.first + fit.second * u[it]) }
            val sigma = sqrt(res.sumOf { it * it } / res.size)
            val limit = max(2.5 * sigma, 0.05)
            val keep = res.indices.filter { abs(res[it]) <= limit }
            if (keep.size == u.size || keep.size < 4) return fit
            u = keep.map { u[it] }
            v = keep.map { v[it] }
            fit = regressOnce(u, v) ?: return fit
        }
        return fit
    }

    private fun regressOnce(us: List<Double>, vs: List<Double>): Pair<Double, Double>? {
        val n = us.size
        if (n < 4) return null
        val mu = us.average()
        val mv = vs.average()
        var suu = 0.0
        var suv = 0.0
        for (i in 0 until n) {
            suu += (us[i] - mu) * (us[i] - mu)
            suv += (us[i] - mu) * (vs[i] - mv)
        }
        val b = if (suu > 1e-12) suv / suu else 0.0
        return (mv - b * mu) to b
    }

    fun roundedRectDistance(q: Vec2, w: Double, h: Double, r: Double): Double {
        val qx = abs(q.x) - (w / 2 - r)
        val qy = abs(q.y) - (h / 2 - r)
        val outside = hypot(max(qx, 0.0), max(qy, 0.0))
        val inside = min(max(qx, qy), 0.0)
        return abs(outside + inside - r)
    }

    fun fitRectangle(points: List<Vec2>, force: Boolean): ShapeFit? {
        val mar = Polygons.minAreaRect(points)
        var c = mar.center
        var theta = mar.angle
        var w = mar.width
        var h = mar.height
        var skew = 0.0
        repeat(3) {
            val local = points.map { (it - c).rotate(-theta) }
            val hx = w / 2
            val hy = h / 2
            val right = ArrayList<Vec2>(); val left = ArrayList<Vec2>()
            val top = ArrayList<Vec2>(); val bottom = ArrayList<Vec2>()
            for (q in local) {
                val dR = abs(q.x - hx); val dL = abs(q.x + hx)
                val dT = abs(q.y - hy); val dB = abs(q.y + hy)
                val m = minOf(dR, dL, dT, dB)
                when (m) {
                    dR -> if (abs(q.y) < 0.6 * hy) right += q
                    dL -> if (abs(q.y) < 0.6 * hy) left += q
                    dT -> if (abs(q.x) < 0.6 * hx) top += q
                    else -> if (abs(q.x) < 0.6 * hx) bottom += q
                }
            }
            val (aR, bR) = regress(right.map { it.y }, right.map { it.x }) ?: return null
            val (aL, bL) = regress(left.map { it.y }, left.map { it.x }) ?: return null
            val (aT, bT) = regress(top.map { it.x }, top.map { it.y }) ?: return null
            val (aB, bB) = regress(bottom.map { it.x }, bottom.map { it.y }) ?: return null
            val angles = listOf(atan(bT), atan(bB), -atan(bR), -atan(bL))
            skew = angles.max() - angles.min()
            val delta = angles.average()
            c += Vec2((aR + aL) / 2, (aT + aB) / 2).rotate(theta)
            w = aR - aL
            h = aT - aB
            theta += delta
        }
        if (!force && skew > RIGHT_ANGLE_TOL_RAD) return null
        if (w <= 0 || h <= 0) return null
        val local = points.map { (it - c).rotate(-theta) }
        val rmsFor = { r: Double -> trimmedRms(local.map { roundedRectDistance(it, w, h, r) }) }
        val r = goldenMin(0.0, min(w, h) / 2, rmsFor)
        if (!force && r > 0.4 * min(w, h)) return null
        if (h > w) {
            val t = w; w = h; h = t
            theta += PI / 2
        }
        val square = abs(w - h) <= SQUARE_DIFF_MM
        val dims = buildList {
            add(Dimension(DimensionKind.WIDTH, w))
            add(Dimension(DimensionKind.HEIGHT, h))
            if (r >= 0.3) add(Dimension(DimensionKind.CORNER_RADIUS, r))
        }
        return ShapeFit(
            if (square) ShapeType.SQUARE else ShapeType.RECTANGLE, c, Fits.normAngle(theta), rmsFor(r), dims,
            width = w, height = h, cornerRadius = r,
        )
    }

    private fun goldenMin(lo: Double, hi: Double, f: (Double) -> Double): Double {
        var a = lo
        var b = hi
        val g = (sqrt(5.0) - 1) / 2
        var x1 = b - g * (b - a)
        var x2 = a + g * (b - a)
        var f1 = f(x1)
        var f2 = f(x2)
        repeat(40) {
            if (f1 < f2) {
                b = x2; x2 = x1; f2 = f1; x1 = b - g * (b - a); f1 = f(x1)
            } else {
                a = x1; x1 = x2; f1 = f2; x2 = a + g * (b - a); f2 = f(x2)
            }
        }
        val x = (a + b) / 2
        return if (f(lo) <= f(x)) lo else x
    }

    // ---- slot -----------------------------------------------------------------------

    fun capsuleDistance(q: Vec2, length: Double, width: Double): Double {
        val half = max(0.0, (length - width) / 2)
        val px = q.x.coerceIn(-half, half)
        return abs(hypot(q.x - px, q.y) - width / 2)
    }

    fun fitSlot(points: List<Vec2>, force: Boolean): ShapeFit? {
        val mar = Polygons.minAreaRect(points).longSideFirst()
        var c = mar.center
        var theta = mar.angle
        var len = mar.width
        var wid = mar.height
        if (!force && len < 1.1 * wid) return null
        repeat(3) {
            val local = points.map { (it - c).rotate(-theta) }
            val half = (len - wid) / 2
            if (half <= 0) return null
            val top = local.filter { abs(it.x) < 0.8 * half && it.y > 0 }
            val bottom = local.filter { abs(it.x) < 0.8 * half && it.y < 0 }
            val (aT, bT) = regress(top.map { it.x }, top.map { it.y }) ?: return null
            val (aB, bB) = regress(bottom.map { it.x }, bottom.map { it.y }) ?: return null
            val rightPts = local.filter { it.x > half }
            val leftPts = local.filter { it.x < -half }
            if (rightPts.size < 5 || leftPts.size < 5) return null
            val cr = Fits.fitCircle(rightPts) ?: return null
            val cl = Fits.fitCircle(leftPts) ?: return null
            val xr = cr.center.x + cr.radius
            val xl = cl.center.x - cl.radius
            wid = aT - aB
            len = xr - xl
            c += Vec2((xr + xl) / 2, (aT + aB) / 2).rotate(theta)
            theta += (atan(bT) + atan(bB)) / 2
        }
        if (wid <= 0 || len < wid) return null
        val local = points.map { (it - c).rotate(-theta) }
        val rms = trimmedRms(local.map { capsuleDistance(it, len, wid) })
        return ShapeFit(
            ShapeType.SLOT, c, Fits.normAngle(theta), rms,
            listOf(Dimension(DimensionKind.LENGTH, len), Dimension(DimensionKind.WIDTH, wid)),
            width = len, height = wid,
        )
    }

    // ---- regular polygon --------------------------------------------------------------

    fun fitPolygon(points: List<Vec2>, force: Boolean): ShapeFit? {
        val perimeter = Polygons.perimeter(points)
        val simplified = Polygons.simplifyClosed(points, max(0.15, 0.012 * perimeter))
        val n = simplified.size
        if (n < 3 || n > 12) return null
        if (!force && n == 4) return null // four right-angled equal sides is a square: rectangle handles it
        // Refit each side as a line through the contour points between its vertices.
        val lines = (0 until n).map { i ->
            val a = simplified[i]
            val b = simplified[(i + 1) % n]
            val sideLen = a.distanceTo(b)
            val dir = (b - a).normalized()
            val pts = points.filter {
                val t = (it - a) dot dir
                t > 0.15 * sideLen && t < 0.85 * sideLen &&
                    Polygons.pointSegmentDistance(it, a, b) < max(0.5, 0.05 * sideLen)
            }
            (if (pts.size >= 3) Fits.fitLineRobust(pts)?.line else null)
                ?: com.trainig.measure.core.geom.Line(a, dir)
        }
        val vertices = (0 until n).map { i ->
            lines[(i + n - 1) % n].intersect(lines[i]) ?: simplified[i]
        }
        val sides = (0 until n).map { vertices[it].distanceTo(vertices[(it + 1) % n]) }
        val meanSide = sides.average()
        val equalSides = sides.all { abs(it - meanSide) / meanSide < 0.06 }
        val expectedAngle = PI * (n - 2) / n
        val angles = (0 until n).map { i ->
            val prev = vertices[(i + n - 1) % n] - vertices[i]
            val next = vertices[(i + 1) % n] - vertices[i]
            kotlin.math.acos(((prev dot next) / (prev.length * next.length)).coerceIn(-1.0, 1.0))
        }
        val equalAngles = angles.all { abs(it - expectedAngle) < 4.0 * PI / 180 }
        if (!force && !(equalSides && equalAngles)) return null
        val center = Polygons.centroid(vertices)
        val circumradius = vertices.map { it.distanceTo(center) }.average()
        val acrossCorners = if (n % 2 == 0)
            (0 until n / 2).map { vertices[it].distanceTo(vertices[it + n / 2]) }.average()
        else 2 * circumradius
        val dims = buildList {
            add(Dimension(DimensionKind.SIDES, n.toDouble()))
            add(Dimension(DimensionKind.SIDE_LENGTH, meanSide))
            if (n % 2 == 0) {
                val flats = (0 until n / 2).map { i ->
                    val mid = (vertices[i] + vertices[(i + 1) % n]) / 2.0
                    lines[i + n / 2].distance(mid)
                }.average()
                add(Dimension(DimensionKind.ACROSS_FLATS, flats))
            }
            add(Dimension(DimensionKind.ACROSS_CORNERS, acrossCorners))
        }
        val rms = trimmedRms(points.map { Polygons.distanceToBoundary(it, vertices) })
        return ShapeFit(
            ShapeType.POLYGON, center, Fits.normAngle((vertices[0] - center).angle), rms, dims,
            sides = n, vertices = vertices, radius = circumradius,
        )
    }

    // ---- irregular ------------------------------------------------------------------

    fun irregular(points: List<Vec2>): ShapeFit {
        val mar = Polygons.minAreaRect(points).longSideFirst()
        return ShapeFit(
            ShapeType.IRREGULAR, mar.center, Fits.normAngle(mar.angle), 0.0,
            listOf(
                Dimension(DimensionKind.WIDTH, mar.width),
                Dimension(DimensionKind.HEIGHT, mar.height),
                Dimension(DimensionKind.AREA, Polygons.area(points)),
                Dimension(DimensionKind.PERIMETER, Polygons.perimeter(points)),
            ),
            width = mar.width, height = mar.height,
        )
    }
}
