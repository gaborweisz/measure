package com.trainig.measure.vision

import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import com.trainig.measure.core.References
import com.trainig.measure.core.geom.Vec2
import com.trainig.measure.core.model.ReferenceKind
import org.opencv.core.CvType
import org.opencv.core.Mat
import org.opencv.core.MatOfDouble
import org.opencv.core.Core
import org.opencv.imgproc.Imgproc

/** Result of the per-frame checks, in normalised upright (display) coordinates. */
data class LiveChecks(
    val referenceFound: Boolean = false,
    /** Card corners (normalised 0..1, upright). */
    val cardQuad: List<Vec2>? = null,
    /** Coin centre and radius (normalised to image width), upright. */
    val coin: Pair<Vec2, Double>? = null,
    val sharp: Boolean = false,
    val tooDark: Boolean = false,
    val glare: Boolean = false,
    /** Estimated camera distance to the card, mm. */
    val distanceMm: Double? = null,
    val timestamp: Long = 0L,
) {
    val lightOk: Boolean get() = !tooDark && !glare
}

data class LiveConfig(
    val reference: ReferenceKind,
    /** Coin tap, normalised in upright coordinates. */
    val coinTap: Vec2? = null,
    val intrinsics: CameraIntrinsics? = null,
)

/** Live framing checks on preview-sized frames (target 10+ fps). */
class LiveAnalyzer(
    private val config: () -> LiveConfig,
    private val onChecks: (LiveChecks) -> Unit,
) : ImageAnalysis.Analyzer {

    private var lastRun = 0L
    private var buffer = ByteArray(0)

    override fun analyze(image: ImageProxy) {
        try {
            val now = System.currentTimeMillis()
            if (now - lastRun < 80) return
            lastRun = now
            onChecks(process(image, now))
        } catch (_: Throwable) {
            // A bad frame must never crash the camera.
        } finally {
            image.close()
        }
    }

    private fun process(image: ImageProxy, now: Long): LiveChecks {
        val w = image.width
        val h = image.height
        val plane = image.planes[0]
        val rowStride = plane.rowStride
        val pixelStride = plane.pixelStride
        if (buffer.size != w * h) buffer = ByteArray(w * h)
        val src = plane.buffer
        src.rewind()
        if (pixelStride == 1 && rowStride == w) {
            src.get(buffer, 0, w * h)
        } else {
            val row = ByteArray(rowStride)
            for (y in 0 until h) {
                src.position(y * rowStride)
                val len = minOf(rowStride, src.remaining())
                src.get(row, 0, len)
                for (x in 0 until w) buffer[y * w + x] = row[x * pixelStride]
            }
        }
        val gray = Mat(h, w, CvType.CV_8UC1)
        gray.put(0, 0, buffer)
        val img = GrayImage(w, h, buffer)
        val rotation = image.imageInfo.rotationDegrees
        val cfg = config()

        // Light: mean brightness and fraction of clipped pixels.
        var sum = 0L
        var clipped = 0
        var n = 0
        for (i in buffer.indices step 7) {
            val v = buffer[i].toInt() and 0xFF
            sum += v; n++
            if (v >= 250) clipped++
        }
        val mean = sum.toDouble() / n
        val tooDark = mean < 50
        val glare = clipped.toDouble() / n > 0.04

        val (uw, uh) = if (rotation % 180 == 0) w to h else h to w
        fun upright(p: Vec2): Vec2 {
            val r = rotatePoint(p, w, h, rotation)
            return Vec2(r.x / uw, r.y / uh)
        }

        var checks = LiveChecks(tooDark = tooDark, glare = glare, timestamp = now)
        when (cfg.reference) {
            ReferenceKind.CARD -> {
                val quad = CardDetector.findQuad(gray)
                if (quad != null) {
                    val visible = !CardDetector.touchesBorder(quad, w, h, 4.0)
                    val ew = CardDetector.edgeWidth(img, quad)
                    val longSide = maxOf(quad.sideLength(0) + quad.sideLength(2), quad.sideLength(1) + quad.sideLength(3)) / 2
                    val fx = cfg.intrinsics?.forImage(w, h)?.fx ?: CameraIntrinsics.estimated(w, h).fx
                    checks = checks.copy(
                        referenceFound = visible,
                        cardQuad = CardDetector.orderClockwise(quad.corners.map(::upright)).corners,
                        sharp = ew != null && ew < 3.2,
                        distanceMm = PoseEstimator.distanceFromSize(References.CARD_WIDTH_MM, longSide, fx),
                    )
                } else {
                    checks = checks.copy(sharp = laplacianSharp(gray))
                }
            }
            ReferenceKind.COIN -> {
                val tap = cfg.coinTap?.let { t -> unrotatePoint(Vec2(t.x * uw, t.y * uh), w, h, rotation) }
                val circle = CoinDetector.pick(CoinDetector.findCircles(gray), tap)
                checks = checks.copy(
                    referenceFound = circle != null && (tap == null || circle.first.distanceTo(tap) < circle.second * 1.5),
                    coin = circle?.let { (c, r) -> upright(c) to r / uw },
                    sharp = laplacianSharp(gray),
                )
            }
        }
        gray.release()
        return checks
    }

    private fun laplacianSharp(gray: Mat): Boolean {
        val lap = Mat()
        Imgproc.Laplacian(gray, lap, CvType.CV_64F)
        val mean = MatOfDouble()
        val std = MatOfDouble()
        Core.meanStdDev(lap, mean, std)
        val v = std.get(0, 0)[0].let { it * it }
        lap.release(); mean.release(); std.release()
        return v > 40
    }

    companion object {
        /** Maps a point of a W×H sensor-oriented image into the image rotated clockwise by [deg]. */
        fun rotatePoint(p: Vec2, w: Int, h: Int, deg: Int): Vec2 = when (((deg % 360) + 360) % 360) {
            90 -> Vec2(h - 1 - p.y, p.x)
            180 -> Vec2(w - 1 - p.x, h - 1 - p.y)
            270 -> Vec2(p.y, w - 1 - p.x)
            else -> p
        }

        /** Inverse of [rotatePoint]. */
        fun unrotatePoint(p: Vec2, w: Int, h: Int, deg: Int): Vec2 = when (((deg % 360) + 360) % 360) {
            90 -> Vec2(p.y, h - 1 - p.x)
            180 -> Vec2(w - 1 - p.x, h - 1 - p.y)
            270 -> Vec2(w - 1 - p.y, p.x)
            else -> p
        }
    }
}
