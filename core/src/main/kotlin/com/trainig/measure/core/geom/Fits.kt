package com.trainig.measure.core.geom

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.math.sqrt

/** Infinite line through [point] with unit [dir]. */
data class Line(val point: Vec2, val dir: Vec2) {
    val normal: Vec2 get() = dir.perp()
    fun signedDistance(p: Vec2) = (p - point) dot normal
    fun distance(p: Vec2) = abs(signedDistance(p))
    fun project(p: Vec2): Vec2 = point + dir * ((p - point) dot dir)

    fun intersect(o: Line): Vec2? {
        val den = dir cross o.dir
        if (abs(den) < 1e-12) return null
        val t = ((o.point - point) cross o.dir) / den
        return point + dir * t
    }
}

data class LineFit(val line: Line, val rms: Double, val count: Int)

data class Circle(val center: Vec2, val radius: Double)

data class Ellipse(val center: Vec2, val a: Double, val b: Double, val angle: Double) {
    /** Approximate orthogonal distance from p to the ellipse curve. */
    fun distance(p: Vec2): Double {
        val q = (p - center).rotate(-angle)
        val qx = abs(q.x)
        val qy = abs(q.y)
        if (abs(a - b) < 1e-9) return abs(hypot(qx, qy) - a)
        var t = atan2(a * qy, b * qx)
        val ab = a * a - b * b
        repeat(12) {
            val st = sin(t)
            val ct = cos(t)
            val f = ab * st * ct - qx * a * st + qy * b * ct
            val df = ab * (ct * ct - st * st) - qx * a * ct - qy * b * st
            if (abs(df) < 1e-15) return@repeat
            t -= f / df
        }
        return hypot(a * cos(t) - qx, b * sin(t) - qy)
    }
}

object Fits {

    /** Total least squares line fit. */
    fun fitLine(points: List<Vec2>): LineFit? {
        if (points.size < 2) return null
        val c = points.mean()
        var sxx = 0.0; var sxy = 0.0; var syy = 0.0
        for (p in points) {
            val dx = p.x - c.x
            val dy = p.y - c.y
            sxx += dx * dx; sxy += dx * dy; syy += dy * dy
        }
        val (_, _, v) = LinearAlgebra.symEigen2(sxx, sxy, syy)
        val line = Line(c, v)
        val rms = sqrt(points.sumOf { val d = line.signedDistance(it); d * d } / points.size)
        return LineFit(line, rms, points.size)
    }

    /** Line fit with iterative outlier rejection (residual > k·σ or > maxResidual). */
    fun fitLineRobust(points: List<Vec2>, k: Double = 2.5, iterations: Int = 3, minResidual: Double = 0.0): LineFit? {
        var pts = points
        var fit = fitLine(pts) ?: return null
        repeat(iterations) {
            val limit = maxOf(k * fit.rms, minResidual)
            val kept = pts.filter { fit.line.distance(it) <= limit }
            if (kept.size < 2 || kept.size == pts.size) return fit
            pts = kept
            fit = fitLine(pts) ?: return fit
        }
        return fit
    }

    /** Geometric least-squares circle fit (Kasa initialisation + Gauss–Newton). */
    fun fitCircle(points: List<Vec2>): Circle? {
        if (points.size < 3) return null
        val c0 = points.mean()
        // Kasa: x² + y² + D x + E y + F = 0 (in centred coordinates)
        val rows = points.map { doubleArrayOf(it.x - c0.x, it.y - c0.y, 1.0) }
        val rhs = points.map { val x = it.x - c0.x; val y = it.y - c0.y; -(x * x + y * y) }.toDoubleArray()
        val s = LinearAlgebra.leastSquares(rows, rhs) ?: return null
        var cx = -s[0] / 2 + c0.x
        var cy = -s[1] / 2 + c0.y
        var r = sqrt(maxOf(0.0, s[0] * s[0] / 4 + s[1] * s[1] / 4 - s[2]))
        repeat(15) {
            val jtj = Array(3) { DoubleArray(3) }
            val jtr = DoubleArray(3)
            for (p in points) {
                val dx = p.x - cx
                val dy = p.y - cy
                val d = hypot(dx, dy).coerceAtLeast(1e-12)
                val res = d - r
                val j = doubleArrayOf(-dx / d, -dy / d, -1.0)
                for (a in 0..2) {
                    jtr[a] += j[a] * res
                    for (b in 0..2) jtj[a][b] += j[a] * j[b]
                }
            }
            val delta = LinearAlgebra.solve(jtj, jtr) ?: return@repeat
            cx -= delta[0]; cy -= delta[1]; r -= delta[2]
            if (abs(delta[0]) + abs(delta[1]) + abs(delta[2]) < 1e-10) return Circle(Vec2(cx, cy), r)
        }
        return Circle(Vec2(cx, cy), r)
    }

    fun circleRms(c: Circle, points: List<Vec2>): Double =
        sqrt(points.sumOf { val d = it.distanceTo(c.center) - c.radius; d * d } / points.size)

    /** Direct least-squares ellipse fit (Fitzgibbon, numerically stable Halíř–Flusser form). */
    fun fitEllipse(points: List<Vec2>): Ellipse? {
        if (points.size < 6) return null
        val mean = points.mean()
        val scale = sqrt(points.sumOf { val d = it - mean; d dot d } / points.size).takeIf { it > 0 } ?: return null
        val s1 = Array(3) { DoubleArray(3) }
        val s2 = Array(3) { DoubleArray(3) }
        val s3 = Array(3) { DoubleArray(3) }
        for (p in points) {
            val x = (p.x - mean.x) / scale
            val y = (p.y - mean.y) / scale
            val d1 = doubleArrayOf(x * x, x * y, y * y)
            val d2 = doubleArrayOf(x, y, 1.0)
            for (i in 0..2) for (j in 0..2) {
                s1[i][j] += d1[i] * d1[j]
                s2[i][j] += d1[i] * d2[j]
                s3[i][j] += d2[i] * d2[j]
            }
        }
        val s3inv = LinearAlgebra.inv3(s3) ?: return null
        val s2t = Array(3) { i -> DoubleArray(3) { j -> s2[j][i] } }
        val t = LinearAlgebra.mul3(s3inv, s2t).map { row -> row.map { -it }.toDoubleArray() }.toTypedArray()
        val st = LinearAlgebra.mul3(s2, t)
        val m = Array(3) { i -> DoubleArray(3) { j -> s1[i][j] + st[i][j] } }
        val mc = arrayOf(
            DoubleArray(3) { m[2][it] / 2 },
            DoubleArray(3) { -m[1][it] },
            DoubleArray(3) { m[0][it] / 2 },
        )
        val eig = LinearAlgebra.eigen3(mc)
        val a1 = eig.map { it.second }.firstOrNull { 4 * it[0] * it[2] - it[1] * it[1] > 0 } ?: return null
        val a2 = LinearAlgebra.mul3v(t, a1)
        val e = conicToEllipse(a1[0], a1[1], a1[2], a2[0], a2[1], a2[2]) ?: return null
        return Ellipse(e.center * scale + mean, e.a * scale, e.b * scale, e.angle)
    }

    fun ellipseRms(e: Ellipse, points: List<Vec2>): Double =
        sqrt(points.sumOf { val d = e.distance(it); d * d } / points.size)

    private fun conicToEllipse(a: Double, b: Double, c: Double, d: Double, e: Double, f: Double): Ellipse? {
        val den = b * b - 4 * a * c
        if (den >= 0) return null
        val x0 = (2 * c * d - b * e) / den
        val y0 = (2 * a * e - b * d) / den
        val f0 = a * x0 * x0 + b * x0 * y0 + c * y0 * y0 + d * x0 + e * y0 + f
        val (l1, l2, v1) = LinearAlgebra.symEigen2(a, b / 2, c)
        val ax1 = -f0 / l1
        val ax2 = -f0 / l2
        if (ax1 <= 0 || ax2 <= 0) return null
        val r1 = sqrt(ax1) // along v1
        val r2 = sqrt(ax2) // along v1.perp()
        return if (r1 >= r2) Ellipse(Vec2(x0, y0), r1, r2, normAngle(v1.angle))
        else Ellipse(Vec2(x0, y0), r2, r1, normAngle(v1.perp().angle))
    }

    /** Normalises an axis angle into (−π/2, π/2]. */
    fun normAngle(a: Double): Double {
        var r = a
        while (r > Math.PI / 2) r -= Math.PI
        while (r <= -Math.PI / 2) r += Math.PI
        return r
    }
}
