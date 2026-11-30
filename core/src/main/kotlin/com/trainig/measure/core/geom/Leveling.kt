package com.trainig.measure.core.geom

import kotlin.math.sqrt

/**
 * Removes perspective caused by camera tilt when the plane's orientation is known (from the
 * gravity sensor), by rotating to a virtual camera that looks straight at the plane:
 * H = K·R·K⁻¹. After this the plane appears with a uniform scale, so a single circle (coin)
 * is enough to set it.
 */
object Leveling {

    /**
     * @param n plane normal in camera coordinates (x right, y down, z forward), pointing
     *          towards the camera, e.g. (0, 0, −1) when looking straight down.
     */
    fun homography(fx: Double, fy: Double, cx: Double, cy: Double, n: DoubleArray): Homography {
        val len = sqrt(n[0] * n[0] + n[1] * n[1] + n[2] * n[2])
        val a = doubleArrayOf(n[0] / len, n[1] / len, n[2] / len)
        val r = rotationBetween(a, doubleArrayOf(0.0, 0.0, -1.0))
        val k = arrayOf(doubleArrayOf(fx, 0.0, cx), doubleArrayOf(0.0, fy, cy), doubleArrayOf(0.0, 0.0, 1.0))
        val kInv = LinearAlgebra.inv3(k) ?: return Homography.IDENTITY
        return Homography.of(LinearAlgebra.mul3(LinearAlgebra.mul3(k, r), kInv))
    }

    /** Camera-frame plane normal from the device gravity vector (portrait, back camera, upright image). */
    fun normalFromGravity(gx: Double, gy: Double, gz: Double): DoubleArray = doubleArrayOf(gx, -gy, -gz)

    /** Rotation matrix taking unit vector [a] onto unit vector [b] (Rodrigues). */
    fun rotationBetween(a: DoubleArray, b: DoubleArray): Array<DoubleArray> {
        val v = doubleArrayOf(a[1] * b[2] - a[2] * b[1], a[2] * b[0] - a[0] * b[2], a[0] * b[1] - a[1] * b[0])
        val c = a[0] * b[0] + a[1] * b[1] + a[2] * b[2]
        val s2 = v[0] * v[0] + v[1] * v[1] + v[2] * v[2]
        val id = arrayOf(doubleArrayOf(1.0, 0.0, 0.0), doubleArrayOf(0.0, 1.0, 0.0), doubleArrayOf(0.0, 0.0, 1.0))
        if (s2 < 1e-18) return id // already aligned (opposite is impossible for a visible plane)
        val vx = arrayOf(doubleArrayOf(0.0, -v[2], v[1]), doubleArrayOf(v[2], 0.0, -v[0]), doubleArrayOf(-v[1], v[0], 0.0))
        val vx2 = LinearAlgebra.mul3(vx, vx)
        val f = (1 - c) / s2
        return Array(3) { i -> DoubleArray(3) { j -> id[i][j] + vx[i][j] + vx2[i][j] * f } }
    }
}
