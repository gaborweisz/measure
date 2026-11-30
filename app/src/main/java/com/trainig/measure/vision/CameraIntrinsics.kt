package com.trainig.measure.vision

import com.trainig.measure.core.geom.Homography
import com.trainig.measure.core.geom.LinearAlgebra
import com.trainig.measure.core.geom.Vec2
import org.opencv.core.CvType
import org.opencv.core.Mat
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.sqrt
import kotlin.math.tan

/**
 * Pinhole intrinsics in the coordinates of a sensor array of [arrayWidth] × [arrayHeight]
 * (sensor orientation), plus optional lens distortion (OpenCV order k1, k2, p1, p2, k3).
 */
data class CameraIntrinsics(
    val fx: Double,
    val fy: Double,
    val cx: Double,
    val cy: Double,
    val arrayWidth: Int,
    val arrayHeight: Int,
    val distortion: DoubleArray? = null,
    /** The camera pipeline already corrects distortion in captured images. */
    val hardwareCorrected: Boolean = false,
    /** True if from factory calibration, false if estimated from focal length / FOV. */
    val calibrated: Boolean = false,
) {
    /** Intrinsics for an image of [w] × [h] (same orientation), assuming a centred crop/scale. */
    fun forImage(w: Int, h: Int): CameraIntrinsics {
        val s = maxOf(w.toDouble() / arrayWidth, h.toDouble() / arrayHeight)
        val offX = (arrayWidth * s - w) / 2
        val offY = (arrayHeight * s - h) / 2
        return copy(fx = fx * s, fy = fy * s, cx = cx * s - offX, cy = cy * s - offY, arrayWidth = w, arrayHeight = h)
    }

    /** Intrinsics after rotating the image clockwise by [degrees] (0/90/180/270). */
    fun rotated(degrees: Int): CameraIntrinsics {
        val w = arrayWidth
        val h = arrayHeight
        return when (((degrees % 360) + 360) % 360) {
            90 -> copy(fx = fy, fy = fx, cx = h - 1 - cy, cy = cx, arrayWidth = h, arrayHeight = w, distortion = null)
            180 -> copy(cx = w - 1 - cx, cy = h - 1 - cy, distortion = null)
            270 -> copy(fx = fy, fy = fx, cx = cy, cy = w - 1 - cx, arrayWidth = h, arrayHeight = w, distortion = null)
            else -> this
        }
    }

    fun cameraMatrix(): Mat {
        val m = Mat(3, 3, CvType.CV_64F)
        m.put(0, 0, fx, 0.0, cx, 0.0, fy, cy, 0.0, 0.0, 1.0)
        return m
    }

    fun distortionMat(): Mat? = distortion?.let { d ->
        val m = Mat(1, d.size, CvType.CV_64F)
        m.put(0, 0, *d)
        m
    }

    val needsSoftwareUndistort: Boolean
        get() = !hardwareCorrected && distortion != null && distortion.any { abs(it) > 1e-6 }

    override fun equals(other: Any?) = this === other
    override fun hashCode() = System.identityHashCode(this)

    companion object {
        /** Fallback for devices without calibration data: typical 26 mm-equivalent main camera. */
        fun estimated(width: Int, height: Int, horizontalFovDeg: Double = 69.0): CameraIntrinsics {
            val long = maxOf(width, height)
            val f = (long / 2.0) / tan(Math.toRadians(horizontalFovDeg / 2))
            return CameraIntrinsics(f, f, width / 2.0, height / 2.0, width, height)
        }
    }
}

/** Camera pose relative to the reference plane, from the plane→image homography. */
data class PlanePose(
    /** Perpendicular distance from camera centre to the plane, mm. */
    val distanceMm: Double,
    /** Point on the plane directly below the camera, plane mm. */
    val nadir: Vec2,
    /** Angle between optical axis and plane normal, degrees. */
    val tiltDeg: Double,
)

object PoseEstimator {
    /**
     * Decomposes H (plane mm → image px) = K [r1 r2 t] and returns the camera centre's
     * height above the plane and its foot point.
     */
    fun estimate(planeToImage: Homography, k: CameraIntrinsics): PlanePose? {
        val kInv = LinearAlgebra.inv3(
            arrayOf(doubleArrayOf(k.fx, 0.0, k.cx), doubleArrayOf(0.0, k.fy, k.cy), doubleArrayOf(0.0, 0.0, 1.0))
        ) ?: return null
        val b = LinearAlgebra.mul3(kInv, planeToImage.matrix())
        val b1 = doubleArrayOf(b[0][0], b[1][0], b[2][0])
        val b2 = doubleArrayOf(b[0][1], b[1][1], b[2][1])
        val b3 = doubleArrayOf(b[0][2], b[1][2], b[2][2])
        fun norm(v: DoubleArray) = sqrt(v[0] * v[0] + v[1] * v[1] + v[2] * v[2])
        var lambda = 2.0 / (norm(b1) + norm(b2))
        if (b3[2] * lambda < 0) lambda = -lambda // camera in front of the plane: t_z > 0
        val r1 = DoubleArray(3) { b1[it] * lambda }
        val r2 = DoubleArray(3) { b2[it] * lambda }
        val t = DoubleArray(3) { b3[it] * lambda }
        val r3 = doubleArrayOf(
            r1[1] * r2[2] - r1[2] * r2[1],
            r1[2] * r2[0] - r1[0] * r2[2],
            r1[0] * r2[1] - r1[1] * r2[0],
        )
        // Camera centre in plane coordinates: C = −Rᵀ t.
        val cx = -(r1[0] * t[0] + r1[1] * t[1] + r1[2] * t[2])
        val cy = -(r2[0] * t[0] + r2[1] * t[1] + r2[2] * t[2])
        val cz = -(r3[0] * t[0] + r3[1] * t[1] + r3[2] * t[2])
        val n3 = norm(r3)
        val tilt = Math.toDegrees(kotlin.math.acos((abs(r3[2]) / n3).coerceIn(-1.0, 1.0)))
        val d = abs(cz) / n3
        if (!d.isFinite() || d <= 0) return null
        return PlanePose(d, Vec2(cx, cy), tilt)
    }

    /** Rough camera distance from a known length seen at [lengthPx] pixels. */
    fun distanceFromSize(lengthMm: Double, lengthPx: Double, focalPx: Double) = focalPx * lengthMm / lengthPx

    fun hypotOf(v: Vec2) = hypot(v.x, v.y)
}
