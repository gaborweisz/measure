package com.trainig.measure.core.geom

import kotlinx.serialization.Serializable
import kotlin.math.abs
import kotlin.math.sqrt

/** Projective transform, 3×3 row-major, mapping p → H·[p,1]. */
@Serializable
data class Homography(val m: List<Double>) {
    init {
        require(m.size == 9)
    }

    fun matrix(): Array<DoubleArray> = Array(3) { i -> DoubleArray(3) { j -> m[i * 3 + j] } }

    fun apply(p: Vec2): Vec2 {
        val w = m[6] * p.x + m[7] * p.y + m[8]
        return Vec2((m[0] * p.x + m[1] * p.y + m[2]) / w, (m[3] * p.x + m[4] * p.y + m[5]) / w)
    }

    fun inverse(): Homography {
        val inv = LinearAlgebra.inv3(matrix()) ?: error("Singular homography")
        return of(inv)
    }

    /** this ∘ other: first apply [other], then this. */
    fun compose(other: Homography): Homography = of(LinearAlgebra.mul3(matrix(), other.matrix()))

    /** Local linear scale (units of output per unit of input) at point p, averaged over both axes. */
    fun localScale(p: Vec2, eps: Double = 1.0): Double {
        val o = apply(p)
        val dx = apply(Vec2(p.x + eps, p.y)).distanceTo(o)
        val dy = apply(Vec2(p.x, p.y + eps)).distanceTo(o)
        return (dx + dy) / (2 * eps)
    }

    companion object {
        val IDENTITY = Homography(listOf(1.0, 0.0, 0.0, 0.0, 1.0, 0.0, 0.0, 0.0, 1.0))

        fun of(a: Array<DoubleArray>): Homography {
            val s = a[2][2]
            val n = if (abs(s) > 1e-15) s else 1.0
            return Homography(List(9) { a[it / 3][it % 3] / n })
        }

        fun affine(a: Double, b: Double, c: Double, d: Double, e: Double, f: Double) =
            Homography(listOf(a, b, c, d, e, f, 0.0, 0.0, 1.0))

        fun scaleTranslate(scale: Double, tx: Double, ty: Double) =
            affine(scale, 0.0, tx, 0.0, scale, ty)

        /**
         * Direct linear transform from ≥4 correspondences (src → dst), with Hartley normalisation.
         */
        fun fromPoints(src: List<Vec2>, dst: List<Vec2>): Homography? {
            require(src.size == dst.size && src.size >= 4)
            val ns = normaliser(src)
            val nd = normaliser(dst)
            val s = src.map { ns.apply(it) }
            val d = dst.map { nd.apply(it) }
            val rows = ArrayList<DoubleArray>()
            val rhs = ArrayList<Double>()
            for (i in s.indices) {
                val (x, y) = s[i]
                val (u, v) = d[i]
                rows += doubleArrayOf(x, y, 1.0, 0.0, 0.0, 0.0, -u * x, -u * y); rhs += u
                rows += doubleArrayOf(0.0, 0.0, 0.0, x, y, 1.0, -v * x, -v * y); rhs += v
            }
            val h = (if (rows.size == 8) LinearAlgebra.solve(rows.toTypedArray(), rhs.toDoubleArray())
            else LinearAlgebra.leastSquares(rows, rhs.toDoubleArray())) ?: return null
            val hn = Homography(h.toList() + 1.0)
            return nd.inverse().compose(hn).compose(ns)
        }

        private fun normaliser(pts: List<Vec2>): Homography {
            val c = pts.mean()
            val meanDist = pts.sumOf { it.distanceTo(c) } / pts.size
            val s = if (meanDist > 0) sqrt(2.0) / meanDist else 1.0
            return scaleTranslate(s, -s * c.x, -s * c.y)
        }
    }
}
