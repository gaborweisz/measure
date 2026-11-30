package com.trainig.measure.core.geom

import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.cbrt
import kotlin.math.cos
import kotlin.math.sqrt

/** Small dense linear-algebra helpers (row-major arrays). */
object LinearAlgebra {

    /** Solves A·x = b with Gaussian elimination and partial pivoting. Returns null if singular. */
    fun solve(a: Array<DoubleArray>, b: DoubleArray): DoubleArray? {
        val n = b.size
        val m = Array(n) { i -> a[i].copyOf() }
        val v = b.copyOf()
        for (col in 0 until n) {
            var piv = col
            for (r in col + 1 until n) if (abs(m[r][col]) > abs(m[piv][col])) piv = r
            if (abs(m[piv][col]) < 1e-14) return null
            if (piv != col) {
                val t = m[piv]; m[piv] = m[col]; m[col] = t
                val tv = v[piv]; v[piv] = v[col]; v[col] = tv
            }
            for (r in col + 1 until n) {
                val f = m[r][col] / m[col][col]
                if (f == 0.0) continue
                for (c in col until n) m[r][c] -= f * m[col][c]
                v[r] -= f * v[col]
            }
        }
        val x = DoubleArray(n)
        for (r in n - 1 downTo 0) {
            var s = v[r]
            for (c in r + 1 until n) s -= m[r][c] * x[c]
            x[r] = s / m[r][r]
        }
        return x
    }

    /** Least squares solution of an over-determined system via normal equations. */
    fun leastSquares(rows: List<DoubleArray>, rhs: DoubleArray): DoubleArray? {
        val n = rows[0].size
        val ata = Array(n) { DoubleArray(n) }
        val atb = DoubleArray(n)
        for ((k, row) in rows.withIndex()) {
            for (i in 0 until n) {
                atb[i] += row[i] * rhs[k]
                for (j in 0 until n) ata[i][j] += row[i] * row[j]
            }
        }
        return solve(ata, atb)
    }

    fun mul3(a: Array<DoubleArray>, b: Array<DoubleArray>): Array<DoubleArray> =
        Array(3) { i -> DoubleArray(3) { j -> a[i][0] * b[0][j] + a[i][1] * b[1][j] + a[i][2] * b[2][j] } }

    fun mul3v(a: Array<DoubleArray>, v: DoubleArray): DoubleArray =
        DoubleArray(3) { i -> a[i][0] * v[0] + a[i][1] * v[1] + a[i][2] * v[2] }

    fun det3(m: Array<DoubleArray>): Double =
        m[0][0] * (m[1][1] * m[2][2] - m[1][2] * m[2][1]) -
            m[0][1] * (m[1][0] * m[2][2] - m[1][2] * m[2][0]) +
            m[0][2] * (m[1][0] * m[2][1] - m[1][1] * m[2][0])

    fun inv3(m: Array<DoubleArray>): Array<DoubleArray>? {
        val d = det3(m)
        if (abs(d) < 1e-18) return null
        val r = Array(3) { DoubleArray(3) }
        r[0][0] = (m[1][1] * m[2][2] - m[1][2] * m[2][1]) / d
        r[0][1] = (m[0][2] * m[2][1] - m[0][1] * m[2][2]) / d
        r[0][2] = (m[0][1] * m[1][2] - m[0][2] * m[1][1]) / d
        r[1][0] = (m[1][2] * m[2][0] - m[1][0] * m[2][2]) / d
        r[1][1] = (m[0][0] * m[2][2] - m[0][2] * m[2][0]) / d
        r[1][2] = (m[0][2] * m[1][0] - m[0][0] * m[1][2]) / d
        r[2][0] = (m[1][0] * m[2][1] - m[1][1] * m[2][0]) / d
        r[2][1] = (m[0][1] * m[2][0] - m[0][0] * m[2][1]) / d
        r[2][2] = (m[0][0] * m[1][1] - m[0][1] * m[1][0]) / d
        return r
    }

    /** Real roots of x³ + a x² + b x + c = 0. */
    fun cubicRoots(a: Double, b: Double, c: Double): List<Double> {
        val q = (a * a - 3 * b) / 9
        val r = (2 * a * a * a - 9 * a * b + 27 * c) / 54
        val q3 = q * q * q
        return if (r * r < q3) {
            val t = acos((r / sqrt(q3)).coerceIn(-1.0, 1.0))
            val sq = -2 * sqrt(q)
            listOf(
                sq * cos(t / 3) - a / 3,
                sq * cos((t + 2 * Math.PI) / 3) - a / 3,
                sq * cos((t - 2 * Math.PI) / 3) - a / 3,
            )
        } else {
            val aa = -Math.signum(r) * cbrt(abs(r) + sqrt(r * r - q3))
            val bb = if (aa != 0.0) q / aa else 0.0
            listOf(aa + bb - a / 3)
        }
    }

    /** Real eigenvalues and eigenvectors of a general 3×3 matrix. */
    fun eigen3(m: Array<DoubleArray>): List<Pair<Double, DoubleArray>> {
        val tr = m[0][0] + m[1][1] + m[2][2]
        val minors = (m[0][0] * m[1][1] - m[0][1] * m[1][0]) +
            (m[0][0] * m[2][2] - m[0][2] * m[2][0]) +
            (m[1][1] * m[2][2] - m[1][2] * m[2][1])
        val det = det3(m)
        // Characteristic polynomial: λ³ − tr λ² + minors λ − det = 0
        val roots = cubicRoots(-tr, minors, -det)
        return roots.mapNotNull { l ->
            val a = Array(3) { i -> DoubleArray(3) { j -> m[i][j] - if (i == j) l else 0.0 } }
            // Eigenvector = cross product of two independent rows of (M − λI).
            val cands = listOf(cross(a[0], a[1]), cross(a[0], a[2]), cross(a[1], a[2]))
            val best = cands.maxByOrNull { norm(it) } ?: return@mapNotNull null
            val n = norm(best)
            if (n < 1e-300) null else l to DoubleArray(3) { best[it] / n }
        }
    }

    private fun cross(a: DoubleArray, b: DoubleArray) = doubleArrayOf(
        a[1] * b[2] - a[2] * b[1],
        a[2] * b[0] - a[0] * b[2],
        a[0] * b[1] - a[1] * b[0],
    )

    private fun norm(v: DoubleArray) = sqrt(v[0] * v[0] + v[1] * v[1] + v[2] * v[2])

    /** Eigen-decomposition of a symmetric 2×2 matrix [[a, b],[b, c]]: (λ1 ≥ λ2, unit vector for λ1). */
    fun symEigen2(a: Double, b: Double, c: Double): Triple<Double, Double, Vec2> {
        val tr = a + c
        val diff = a - c
        val disc = sqrt(diff * diff / 4 + b * b)
        val l1 = tr / 2 + disc
        val l2 = tr / 2 - disc
        val v = if (abs(b) > 1e-15) Vec2(l1 - c, b).normalized()
        else if (a >= c) Vec2(1.0, 0.0) else Vec2(0.0, 1.0)
        return Triple(l1, l2, v)
    }
}
