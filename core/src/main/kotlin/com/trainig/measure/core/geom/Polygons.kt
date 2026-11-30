package com.trainig.measure.core.geom

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/** Oriented rectangle: [width] runs along [angle], [height] perpendicular to it. */
data class RotatedRect(val center: Vec2, val width: Double, val height: Double, val angle: Double) {
    val axisX: Vec2 get() = Vec2.ofAngle(angle)
    val axisY: Vec2 get() = axisX.perp()

    fun corners(): List<Vec2> {
        val ux = axisX * (width / 2)
        val uy = axisY * (height / 2)
        return listOf(center - ux - uy, center + ux - uy, center + ux + uy, center - ux + uy)
    }

    /** Same rectangle with width ≥ height. */
    fun longSideFirst(): RotatedRect =
        if (width >= height) this else RotatedRect(center, height, width, Fits.normAngle(angle + Math.PI / 2))
}

/** Closed-polygon utilities. Polygons are lists of vertices with an implicit closing edge. */
object Polygons {

    fun signedArea(p: List<Vec2>): Double {
        var s = 0.0
        for (i in p.indices) {
            val a = p[i]
            val b = p[(i + 1) % p.size]
            s += a.x * b.y - b.x * a.y
        }
        return s / 2
    }

    fun area(p: List<Vec2>) = abs(signedArea(p))

    fun perimeter(p: List<Vec2>): Double {
        var s = 0.0
        for (i in p.indices) s += p[i].distanceTo(p[(i + 1) % p.size])
        return s
    }

    fun centroid(p: List<Vec2>): Vec2 {
        val a = signedArea(p)
        if (abs(a) < 1e-12) return p.mean()
        var cx = 0.0
        var cy = 0.0
        for (i in p.indices) {
            val u = p[i]
            val v = p[(i + 1) % p.size]
            val cr = u.x * v.y - v.x * u.y
            cx += (u.x + v.x) * cr
            cy += (u.y + v.y) * cr
        }
        return Vec2(cx / (6 * a), cy / (6 * a))
    }

    /** Andrew's monotone chain; returns hull in counter-clockwise order. */
    fun convexHull(points: List<Vec2>): List<Vec2> {
        val pts = points.distinct().sortedWith(compareBy({ it.x }, { it.y }))
        if (pts.size < 3) return pts
        val lower = ArrayList<Vec2>()
        for (p in pts) {
            while (lower.size >= 2 && (lower[lower.size - 1] - lower[lower.size - 2]).cross(p - lower[lower.size - 2]) <= 0)
                lower.removeAt(lower.size - 1)
            lower.add(p)
        }
        val upper = ArrayList<Vec2>()
        for (p in pts.asReversed()) {
            while (upper.size >= 2 && (upper[upper.size - 1] - upper[upper.size - 2]).cross(p - upper[upper.size - 2]) <= 0)
                upper.removeAt(upper.size - 1)
            upper.add(p)
        }
        lower.removeAt(lower.size - 1)
        upper.removeAt(upper.size - 1)
        return lower + upper
    }

    /** Minimum-area enclosing rectangle via rotating calipers over the hull edges. */
    fun minAreaRect(points: List<Vec2>): RotatedRect {
        val hull = convexHull(points)
        if (hull.size < 3) {
            val c = points.mean()
            val far = points.maxByOrNull { it.distanceTo(c) } ?: c
            return RotatedRect(c, 2 * far.distanceTo(c), 0.0, (far - c).angle)
        }
        var best: RotatedRect? = null
        var bestArea = Double.MAX_VALUE
        for (i in hull.indices) {
            val e = (hull[(i + 1) % hull.size] - hull[i]).normalized()
            val n = e.perp()
            var minU = Double.MAX_VALUE; var maxU = -Double.MAX_VALUE
            var minV = Double.MAX_VALUE; var maxV = -Double.MAX_VALUE
            for (p in hull) {
                val u = p dot e
                val v = p dot n
                if (u < minU) minU = u
                if (u > maxU) maxU = u
                if (v < minV) minV = v
                if (v > maxV) maxV = v
            }
            val area = (maxU - minU) * (maxV - minV)
            if (area < bestArea) {
                bestArea = area
                val c = e * ((minU + maxU) / 2) + n * ((minV + maxV) / 2)
                best = RotatedRect(c, maxU - minU, maxV - minV, e.angle)
            }
        }
        return best!!
    }

    /** Axis-aligned bounding box as a RotatedRect with angle 0. */
    fun boundingBox(points: List<Vec2>): RotatedRect {
        val minX = points.minOf { it.x }
        val maxX = points.maxOf { it.x }
        val minY = points.minOf { it.y }
        val maxY = points.maxOf { it.y }
        return RotatedRect(Vec2((minX + maxX) / 2, (minY + maxY) / 2), maxX - minX, maxY - minY, 0.0)
    }

    fun pointSegmentDistance(p: Vec2, a: Vec2, b: Vec2): Double {
        val ab = b - a
        val l2 = ab dot ab
        if (l2 == 0.0) return p.distanceTo(a)
        val t = ((p - a) dot ab / l2).coerceIn(0.0, 1.0)
        return p.distanceTo(a + ab * t)
    }

    /** Distance from p to the closed polygon boundary. */
    fun distanceToBoundary(p: Vec2, poly: List<Vec2>): Double {
        var best = Double.MAX_VALUE
        for (i in poly.indices) {
            val d = pointSegmentDistance(p, poly[i], poly[(i + 1) % poly.size])
            if (d < best) best = d
        }
        return best
    }

    fun contains(poly: List<Vec2>, p: Vec2): Boolean {
        var inside = false
        var j = poly.size - 1
        for (i in poly.indices) {
            val a = poly[i]
            val b = poly[j]
            if ((a.y > p.y) != (b.y > p.y) && p.x < (b.x - a.x) * (p.y - a.y) / (b.y - a.y) + a.x) inside = !inside
            j = i
        }
        return inside
    }

    /** Shortest distance between the boundaries of two closed polygons. */
    fun boundaryDistance(a: List<Vec2>, b: List<Vec2>): Double {
        // Coarse pass on a subsample, then exact pass near the best candidates.
        val step = maxOf(1, a.size / 300)
        var best = Double.MAX_VALUE
        var bestIdx = 0
        for (i in a.indices step step) {
            val d = distanceToBoundary(a[i], b)
            if (d < best) { best = d; bestIdx = i }
        }
        for (k in -step..step) {
            val i = ((bestIdx + k) % a.size + a.size) % a.size
            val d = distanceToBoundary(a[i], b)
            if (d < best) best = d
        }
        // Also check b's vertices against a (covers vertex–edge cases on the other side).
        val stepB = maxOf(1, b.size / 300)
        for (i in b.indices step stepB) {
            val d = distanceToBoundary(b[i], a)
            if (d < best) best = d
        }
        return best
    }

    /** Douglas–Peucker simplification of a closed contour. */
    fun simplifyClosed(points: List<Vec2>, epsilon: Double): List<Vec2> {
        if (points.size < 4) return points
        val first = 0
        val far = points.indices.maxByOrNull { points[it].distanceTo(points[first]) } ?: return points
        val chain1 = points.subList(first, far + 1)
        val chain2 = points.subList(far, points.size) + points[first]
        val s1 = simplifyOpen(chain1, epsilon)
        val s2 = simplifyOpen(chain2, epsilon)
        return removeCollinear(s1.dropLast(1) + s2.dropLast(1), epsilon)
    }

    /**
     * Drops vertices that lie within [epsilon] of the segment joining their neighbours.
     * Douglas–Peucker never removes a split point, so a side parallel to the first split
     * line can otherwise keep a spurious vertex in its middle.
     */
    fun removeCollinear(poly: List<Vec2>, epsilon: Double): List<Vec2> {
        val v = poly.toMutableList()
        while (v.size > 3) {
            var bestIdx = -1
            var bestD = epsilon
            for (i in v.indices) {
                val d = pointSegmentDistance(v[i], v[(i + v.size - 1) % v.size], v[(i + 1) % v.size])
                if (d < bestD) { bestD = d; bestIdx = i }
            }
            if (bestIdx < 0) break
            v.removeAt(bestIdx)
        }
        return v
    }

    private fun simplifyOpen(pts: List<Vec2>, eps: Double): List<Vec2> {
        if (pts.size < 3) return pts
        val keep = BooleanArray(pts.size)
        keep[0] = true; keep[pts.size - 1] = true
        val stack = ArrayDeque<Pair<Int, Int>>()
        stack.addLast(0 to pts.size - 1)
        while (stack.isNotEmpty()) {
            val (s, e) = stack.removeLast()
            var maxD = 0.0
            var idx = -1
            for (i in s + 1 until e) {
                val d = pointSegmentDistance(pts[i], pts[s], pts[e])
                if (d > maxD) { maxD = d; idx = i }
            }
            if (idx >= 0 && maxD > eps) {
                keep[idx] = true
                stack.addLast(s to idx)
                stack.addLast(idx to e)
            }
        }
        return pts.filterIndexed { i, _ -> keep[i] }
    }

    /** Resamples a closed contour to n points evenly spaced along its length. */
    fun resampleClosed(points: List<Vec2>, n: Int): List<Vec2> {
        val total = perimeter(points)
        if (total == 0.0 || points.size < 2) return points
        val step = total / n
        val out = ArrayList<Vec2>(n)
        var segIdx = 0
        var segStart = 0.0
        for (k in 0 until n) {
            val target = k * step
            while (true) {
                val a = points[segIdx % points.size]
                val b = points[(segIdx + 1) % points.size]
                val len = a.distanceTo(b)
                if (segStart + len >= target || segIdx >= points.size) {
                    val t = if (len > 0) ((target - segStart) / len).coerceIn(0.0, 1.0) else 0.0
                    out += a + (b - a) * t
                    break
                }
                segStart += len
                segIdx++
            }
        }
        return out
    }

    /** Regular polygon vertices for drawing. */
    fun regularPolygon(center: Vec2, circumradius: Double, sides: Int, rotation: Double): List<Vec2> =
        List(sides) { i ->
            val a = rotation + 2 * Math.PI * i / sides
            Vec2(center.x + circumradius * cos(a), center.y + circumradius * sin(a))
        }

    fun rms(values: List<Double>) = if (values.isEmpty()) 0.0 else sqrt(values.sumOf { it * it } / values.size)
}
