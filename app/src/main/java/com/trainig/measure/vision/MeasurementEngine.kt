package com.trainig.measure.vision

import android.graphics.Bitmap
import com.trainig.measure.core.Currency
import com.trainig.measure.core.MeasurementCore
import com.trainig.measure.core.ObjectMeasurer
import com.trainig.measure.core.References
import com.trainig.measure.core.geom.Fits
import com.trainig.measure.core.geom.Homography
import com.trainig.measure.core.geom.Leveling
import com.trainig.measure.core.geom.Polygons
import com.trainig.measure.core.geom.Vec2
import com.trainig.measure.core.model.HeightCorrection
import com.trainig.measure.core.model.ImageFrame
import com.trainig.measure.core.model.MeasureContext
import com.trainig.measure.core.model.MeasurementResult
import com.trainig.measure.core.model.QualityIssue
import com.trainig.measure.core.model.RawObject
import com.trainig.measure.core.model.ReferenceInfo
import com.trainig.measure.core.model.ReferenceKind
import org.opencv.android.Utils
import org.opencv.calib3d.Calib3d
import org.opencv.core.Core
import org.opencv.core.CvType
import org.opencv.core.Mat
import org.opencv.core.MatOfByte
import org.opencv.core.MatOfPoint
import org.opencv.core.Point
import org.opencv.core.Rect
import org.opencv.core.Scalar
import org.opencv.core.Size
import org.opencv.imgcodecs.Imgcodecs
import org.opencv.imgproc.Imgproc
import kotlin.math.PI
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/** Engine input as listed in the spec's measurement engine interface. */
data class EngineInput(
    val jpeg: ByteArray,
    val rotationDegrees: Int,
    val intrinsics: CameraIntrinsics?,
    val reference: ReferenceKind,
    /** Coin chosen by the user, or null to use the app's suggestion. */
    val coinId: String? = null,
    val currency: Currency = Currency.EUR,
    /** Tap on the coin, normalised (0..1) in the upright image. */
    val coinTap: Vec2? = null,
    val objectHeightMm: Double = 2.0,
    val ringSizing: Boolean = false,
    /** Measure only the outer outline; holes, print, reflections and cracks are ignored. */
    val outlineOnly: Boolean = true,
    val alignToCard: Boolean = false,
    /** Gravity reaction in device coordinates at capture (x right, y up, z out of screen), if known. */
    val gravity: DoubleArray? = null,
)

sealed interface EngineOutcome {
    data class Success(val result: MeasurementResult, val image: Bitmap) : EngineOutcome
    data class Failure(val issue: QualityIssue) : EngineOutcome
}

private class Fail(val issue: QualityIssue) : Exception()

/**
 * On-device pipeline: undistort → detect reference → rectify to a metric top-down view →
 * segment → sub-pixel contours → measure. Photos stay in memory; only the rectified image
 * with the card face blurred is returned for saving.
 */
class MeasurementEngine {

    private val mats = ArrayList<Mat>()
    private fun <T : Mat> T.track(): T = also { mats += it }

    fun analyze(input: EngineInput): EngineOutcome = try {
        run(input)
    } catch (f: Fail) {
        EngineOutcome.Failure(f.issue)
    } finally {
        mats.forEach { it.release() }
        mats.clear()
    }

    private fun run(input: EngineInput): EngineOutcome {
        // 1. Decode (sensor orientation) and undistort.
        val buf = MatOfByte(*input.jpeg).track()
        var bgr = Imgcodecs.imdecode(buf, Imgcodecs.IMREAD_COLOR or Imgcodecs.IMREAD_IGNORE_ORIENTATION).track()
        if (bgr.empty()) throw Fail(QualityIssue.REFERENCE_NOT_FOUND)
        var k = (input.intrinsics ?: CameraIntrinsics.estimated(bgr.cols(), bgr.rows())).forImage(bgr.cols(), bgr.rows())
        val distortionHandled = k.hardwareCorrected || k.needsSoftwareUndistort
        if (k.needsSoftwareUndistort) {
            val und = Mat().track()
            val cm = k.cameraMatrix().track()
            val dm = k.distortionMat()!!.track()
            Calib3d.undistort(bgr, und, cm, dm)
            bgr = und
            k = k.copy(distortion = null)
        }
        when (((input.rotationDegrees % 360) + 360) % 360) {
            90 -> Mat().track().also { Core.rotate(bgr, it, Core.ROTATE_90_CLOCKWISE); bgr = it }
            180 -> Mat().track().also { Core.rotate(bgr, it, Core.ROTATE_180); bgr = it }
            270 -> Mat().track().also { Core.rotate(bgr, it, Core.ROTATE_90_COUNTERCLOCKWISE); bgr = it }
        }
        k = k.rotated(input.rotationDegrees)
        val gray = Mat().track()
        Imgproc.cvtColor(bgr, gray, Imgproc.COLOR_BGR2GRAY)

        // 2. Quick quality check on a downscaled copy.
        val f = min(1.0, 1280.0 / max(gray.cols(), gray.rows()))
        val small = Mat().track()
        Imgproc.resize(gray, small, Size(gray.cols() * f, gray.rows() * f), 0.0, 0.0, Imgproc.INTER_AREA)
        if (Core.mean(small).`val`[0] < 45) throw Fail(QualityIssue.LIGHTING)
        val full = GrayImage.from(gray)

        // 3. Reference → homography image px → plane mm.
        val ref = when (input.reference) {
            ReferenceKind.CARD -> detectCard(full, small, f, distortionHandled, k)
            ReferenceKind.COIN -> detectCoin(full, small, f, bgr, input, k)
        }
        val imgToMm = ref.imageToMm
        val pose = PoseEstimator.estimate(imgToMm.inverse(), k)
        if (pose != null && pose.tiltDeg > 15) throw Fail(QualityIssue.TILTED)

        // 4. Rectify to a top-down metric canvas.
        val cornersMm = listOf(
            Vec2(0.0, 0.0), Vec2(bgr.cols() - 1.0, 0.0), Vec2(bgr.cols() - 1.0, bgr.rows() - 1.0), Vec2(0.0, bgr.rows() - 1.0),
        ).map { imgToMm.apply(it) }
        val refCenter = ref.outlineMm.let { o -> Vec2(o.sumOf { it.x } / o.size, o.sumOf { it.y } / o.size) }
        val reach = 220.0
        val minX = max(cornersMm.minOf { it.x }, refCenter.x - reach)
        val maxX = min(cornersMm.maxOf { it.x }, refCenter.x + reach)
        val minY = max(cornersMm.minOf { it.y }, refCenter.y - reach)
        val maxY = min(cornersMm.maxOf { it.y }, refCenter.y + reach)
        var s = ref.nativePxPerMm.coerceIn(6.0, 20.0)
        while ((maxX - minX) * s * (maxY - minY) * s > 30e6) s *= 0.9
        val cw = ceil((maxX - minX) * s).toInt()
        val ch = ceil((maxY - minY) * s).toInt()
        val toCanvas = Homography.scaleTranslate(s, -minX * s, -minY * s).compose(imgToMm)
        val m = Mat(3, 3, CvType.CV_64F).track()
        m.put(0, 0, *toCanvas.m.toDoubleArray())
        val rect = Mat().track()
        Imgproc.warpPerspective(bgr, rect, m, Size(cw.toDouble(), ch.toDouble()), Imgproc.INTER_LINEAR, Core.BORDER_CONSTANT, Scalar(0.0, 0.0, 0.0))
        val ones = Mat(gray.rows(), gray.cols(), CvType.CV_8UC1, Scalar(255.0)).track()
        val valid = Mat().track()
        Imgproc.warpPerspective(ones, valid, m, Size(cw.toDouble(), ch.toDouble()), Imgproc.INTER_NEAREST, Core.BORDER_CONSTANT, Scalar(0.0))
        ones.release()
        Imgproc.erode(valid, valid, Imgproc.getStructuringElement(Imgproc.MORPH_RECT, Size(5.0, 5.0)))
        gray.release(); small.release()
        val rectGray = Mat().track()
        Imgproc.cvtColor(rect, rectGray, Imgproc.COLOR_BGR2GRAY)

        val toPx = { p: Vec2 -> Vec2((p.x - minX) * s, (p.y - minY) * s) }
        val toMm = { p: Vec2 -> Vec2(p.x / s + minX, p.y / s + minY) }
        val refMask = Mat.zeros(ch, cw, CvType.CV_8UC1).track()
        val maskPoly = MatOfPoint(*ref.maskMm.map { toPx(it) }.map { Point(it.x, it.y) }.toTypedArray()).track()
        Imgproc.fillPoly(refMask, listOf(maskPoly), Scalar(255.0))
        // Surface ring around the reference, for background polarity.
        val surface = Mat.zeros(ch, cw, CvType.CV_8UC1).track()
        val surroundPoly = MatOfPoint(*ref.surroundMm.map { toPx(it) }.map { Point(it.x, it.y) }.toTypedArray()).track()
        Imgproc.fillPoly(surface, listOf(surroundPoly), Scalar(255.0))
        Core.subtract(surface, refMask, surface)

        // 5–6. Segment and extract sub-pixel contours with hierarchy.
        // Outline only: holes, print, reflections and cracks inside the object are ignored.
        // Ring sizing still needs the inner hole, so it keeps the full contour tree.
        val seg = Segmenter.segment(rectGray, valid, refMask, surface, s, outlineOnly = input.outlineOnly && !input.ringSizing)
        if (seg.contrast < 12) throw Fail(QualityIssue.LOW_CONTRAST)
        val usable = seg.objects.filter { !it.touchesEdge && !it.touchesReference }
        if (usable.isEmpty()) {
            throw Fail(
                when {
                    seg.objects.any { it.touchesReference } -> QualityIssue.OBJECT_TOUCHES_REFERENCE
                    seg.objects.any { it.touchesEdge } -> QualityIssue.OBJECT_AT_EDGE
                    else -> QualityIssue.NO_OBJECT
                }
            )
        }
        val issues = ArrayList<QualityIssue>()
        if (usable.size > 1) issues += QualityIssue.MULTIPLE_OBJECTS
        if (seg.contrast < 30) issues += QualityIssue.LOW_CONTRAST
        if (seg.objects.size > usable.size) {
            issues += if (seg.objects.any { it.touchesReference }) QualityIssue.OBJECT_TOUCHES_REFERENCE else QualityIssue.OBJECT_AT_EDGE
        }

        fun toMmContour(c: List<Vec2>): List<Vec2> {
            val mm = c.map(toMm)
            val n = (Polygons.perimeter(mm) / 0.05).toInt().coerceIn(64, 4000)
            return Polygons.resampleClosed(mm, n)
        }
        val raw = MeasurementCore.normaliseRaw(usable.map { o -> RawObject(toMmContour(o.outline), o.holes.map(::toMmContour), ignoredHoles = o.ignoredHoles.map(::toMmContour)) })

        // 7. Uncertainty inputs.
        val edgeSigmaMm = (0.2 + 0.1 * seg.edgeWidthPx) / s
        val refHeight = if (input.reference == ReferenceKind.CARD) References.CARD_THICKNESS_MM else 0.0
        val hc = pose?.let { HeightCorrection(input.objectHeightMm, it.distanceMm, it.nadir, referenceHeightMm = refHeight) }
        val ctx = MeasureContext(
            reference = ref.info,
            scaleRelSigma = ref.scaleRelSigma,
            edgeSigmaMm = edgeSigmaMm,
            heightCorrection = hc,
            fitToleranceMm = max(0.1, 3 * edgeSigmaMm),
            alignToCard = input.alignToCard && input.reference == ReferenceKind.CARD,
            ringSizing = input.ringSizing,
        )

        // Privacy: blur the card face before anything is kept.
        if (input.reference == ReferenceKind.CARD) blurRegion(rect, ref.maskMm.map(toPx))

        // Crop to the objects and the reference, then downscale for storage.
        val all = raw.flatMap { it.outline } + ref.outlineMm
        val margin = 8.0
        val cx0 = floor(((all.minOf { it.x } - margin - minX) * s)).toInt().coerceIn(0, cw - 1)
        val cy0 = floor(((all.minOf { it.y } - margin - minY) * s)).toInt().coerceIn(0, ch - 1)
        val cx1 = ceil(((all.maxOf { it.x } + margin - minX) * s)).toInt().coerceIn(cx0 + 1, cw)
        val cy1 = ceil(((all.maxOf { it.y } + margin - minY) * s)).toInt().coerceIn(cy0 + 1, ch)
        val crop = rect.submat(Rect(cx0, cy0, cx1 - cx0, cy1 - cy0)).track()
        val down = min(1.0, 2400.0 / max(crop.cols(), crop.rows()))
        val outMat = Mat().track()
        if (down < 1.0) Imgproc.resize(crop, outMat, Size(crop.cols() * down, crop.rows() * down), 0.0, 0.0, Imgproc.INTER_AREA)
        else crop.copyTo(outMat)
        val rgba = Mat().track()
        Imgproc.cvtColor(outMat, rgba, Imgproc.COLOR_BGR2RGBA)
        val bitmap = Bitmap.createBitmap(rgba.cols(), rgba.rows(), Bitmap.Config.ARGB_8888)
        Utils.matToBitmap(rgba, bitmap)
        val frame = ImageFrame(
            widthPx = bitmap.width,
            heightPx = bitmap.height,
            pxPerMm = s * down,
            originXMm = minX + cx0 / s,
            originYMm = minY + cy0 / s,
        )

        val initial = MeasurementResult(
            context = ctx, raw = raw, objects = emptyList(), selected = 0, image = frame,
            referenceOutline = ref.outlineMm, issues = issues, createdAt = System.currentTimeMillis(),
        )
        return EngineOutcome.Success(MeasurementCore.recompute(initial), bitmap)
    }

    private class ReferenceDetection(
        val imageToMm: Homography,
        val info: ReferenceInfo,
        val scaleRelSigma: Double,
        val nativePxPerMm: Double,
        /** Outline for drawing, plane mm. */
        val outlineMm: List<Vec2>,
        /** Region excluded from segmentation (and blurred for cards), plane mm. */
        val maskMm: List<Vec2>,
        /** Larger region around the reference; minus [maskMm] it is bare surface. */
        val surroundMm: List<Vec2>,
    )

    private fun detectCard(full: GrayImage, small: Mat, f: Double, distortionHandled: Boolean, k: CameraIntrinsics): ReferenceDetection {
        val coarse = CardDetector.findQuad(small) ?: throw Fail(QualityIssue.REFERENCE_NOT_FOUND)
        if (CardDetector.touchesBorder(coarse, small.cols(), small.rows(), 3.0)) throw Fail(QualityIssue.REFERENCE_NOT_FOUND)
        val card = CardDetector.refine(full, coarse.scaled(1 / f)) ?: throw Fail(QualityIssue.REFERENCE_NOT_FOUND)
        val q = card.quad
        val pairA = (q.sideLength(0) + q.sideLength(2)) / 2
        val pairB = (q.sideLength(1) + q.sideLength(3)) / 2
        val w = References.CARD_WIDTH_MM
        val h = References.CARD_HEIGHT_MM
        val mm = if (pairA >= pairB) listOf(Vec2(0.0, 0.0), Vec2(w, 0.0), Vec2(w, h), Vec2(0.0, h))
        else listOf(Vec2(0.0, 0.0), Vec2(h, 0.0), Vec2(h, w), Vec2(0.0, w))
        val native = max(pairA, pairB) / w
        CardDetector.edgeWidth(full, q, radius = 12.0)?.let { ew ->
            if (ew / native > 0.35) throw Fail(QualityIssue.BLURRY)
        }
        val hgr = Homography.fromPoints(q.corners, mm) ?: throw Fail(QualityIssue.REFERENCE_NOT_FOUND)
        // Corner error from the line fits (offset σ ≈ rms/√n per line, two lines per corner).
        val cornerSigmaMm = 2 * card.rmsPx / sqrt(card.pointsPerSide.toDouble().coerceAtLeast(1.0)) / native
        val fitRel = sqrt(2.0) * cornerSigmaMm / w
        val distortionRel = if (distortionHandled || k.calibrated) 0.0 else 0.001
        val rel = sqrt(fitRel * fitRel + References.CARD_REL_SIGMA * References.CARD_REL_SIGMA + distortionRel * distortionRel)
        val m = 2.5
        val wMm = mm[2].x
        val hMm = mm[2].y
        return ReferenceDetection(
            imageToMm = hgr,
            info = ReferenceInfo(ReferenceKind.CARD, sizeMm = w),
            scaleRelSigma = rel,
            nativePxPerMm = native,
            outlineMm = mm,
            maskMm = listOf(Vec2(-m, -m), Vec2(wMm + m, -m), Vec2(wMm + m, hMm + m), Vec2(-m, hMm + m)),
            surroundMm = (m + 8).let { o -> listOf(Vec2(-o, -o), Vec2(wMm + o, -o), Vec2(wMm + o, hMm + o), Vec2(-o, hMm + o)) },
        )
    }

    private fun detectCoin(full: GrayImage, small: Mat, f: Double, bgr: Mat, input: EngineInput, k: CameraIntrinsics): ReferenceDetection {
        val tapSmall = input.coinTap?.let { Vec2(it.x * small.cols(), it.y * small.rows()) }
        val circles = CoinDetector.findCircles(small)
        val (c, r) = CoinDetector.pick(circles, tapSmall) ?: throw Fail(QualityIssue.REFERENCE_NOT_FOUND)
        val fit = CoinDetector.refine(full, c / f, r / f) ?: throw Fail(QualityIssue.REFERENCE_NOT_FOUND)
        // A coin only fixes scale, not perspective. With the gravity direction we can first
        // rotate to a virtual camera looking straight down, making the plane's scale uniform.
        val level = input.gravity?.let { g ->
            Leveling.homography(k.fx, k.fy, k.cx, k.cy, Leveling.normalFromGravity(g[0], g[1], g[2]))
        } ?: Homography.IDENTITY
        val e = if (input.gravity != null) Fits.fitEllipse(fit.rim.map { level.apply(it) }) ?: throw Fail(QualityIssue.REFERENCE_NOT_FOUND)
        else fit.ellipse
        val meanR = sqrt(e.a * e.b)
        val imgR = sqrt(fit.ellipse.a * fit.ellipse.b)
        val bimetal = CoinDetector.looksBimetallic(bgr, fit.ellipse.center, imgR)
        // Size estimate assuming the recommended ~250 mm shooting distance.
        val estD = 2 * imgR * 250.0 / k.fx
        val suggested = References.suggestCoin(input.currency, estD, bimetal)
        val coin = References.coin(input.coinId)?.takeIf { it.currency == input.currency } ?: suggested
        val radiusMm = coin.diameterMm / 2
        // Affine map that turns the rim ellipse into a circle of the coin's radius, centred at 0.
        val ca = cos(e.angle)
        val sa = sin(e.angle)
        val sx = radiusMm / e.a
        val sy = radiusMm / e.b
        // M = R(θ)·diag(sx, sy)·R(−θ)
        val m00 = ca * ca * sx + sa * sa * sy
        val m01 = ca * sa * (sx - sy)
        val m11 = sa * sa * sx + ca * ca * sy
        val hgr = Homography.affine(
            m00, m01, -(m00 * e.center.x + m01 * e.center.y),
            m01, m11, -(m01 * e.center.x + m11 * e.center.y),
        )
        val fitRel = fit.rmsPx / sqrt(fit.points.toDouble()) / meanR
        // Residual perspective: small after gravity leveling (sensor error, table not level),
        // larger when only the affine coin model is available.
        val perspectiveRel = if (input.gravity != null) 0.002 else 0.006
        val rel = sqrt(fitRel * fitRel + References.COIN_REL_SIGMA * References.COIN_REL_SIGMA + perspectiveRel * perspectiveRel)
        val outline = List(72) { i -> Vec2(radiusMm * cos(2 * PI * i / 72), radiusMm * sin(2 * PI * i / 72)) }
        val mask = List(72) { i -> Vec2((radiusMm + 2) * cos(2 * PI * i / 72), (radiusMm + 2) * sin(2 * PI * i / 72)) }
        return ReferenceDetection(
            imageToMm = hgr.compose(level),
            info = ReferenceInfo(ReferenceKind.COIN, coin.id, coin.diameterMm, suggested.id),
            scaleRelSigma = rel,
            nativePxPerMm = meanR / radiusMm,
            outlineMm = outline,
            maskMm = mask,
            surroundMm = List(72) { i -> Vec2((radiusMm + 10) * cos(2 * PI * i / 72), (radiusMm + 10) * sin(2 * PI * i / 72)) },
        )
    }

    /** Pixelates and blurs the polygon's bounding box so card numbers are unreadable. */
    private fun blurRegion(img: Mat, polyPx: List<Vec2>) {
        val x0 = floor(polyPx.minOf { it.x }).toInt().coerceIn(0, img.cols() - 1)
        val y0 = floor(polyPx.minOf { it.y }).toInt().coerceIn(0, img.rows() - 1)
        val x1 = ceil(polyPx.maxOf { it.x }).toInt().coerceIn(x0 + 1, img.cols())
        val y1 = ceil(polyPx.maxOf { it.y }).toInt().coerceIn(y0 + 1, img.rows())
        val roi = img.submat(Rect(x0, y0, x1 - x0, y1 - y0))
        val tiny = Mat()
        Imgproc.resize(roi, tiny, Size(max(1.0, roi.cols() / 40.0), max(1.0, roi.rows() / 40.0)), 0.0, 0.0, Imgproc.INTER_AREA)
        Imgproc.GaussianBlur(tiny, tiny, Size(3.0, 3.0), 0.0)
        Imgproc.resize(tiny, roi, roi.size(), 0.0, 0.0, Imgproc.INTER_LINEAR)
        tiny.release(); roi.release()
    }

    companion object {
        /** Label helper so the app doesn't depend on core internals. */
        fun label(i: Int) = ObjectMeasurer.label(i)
    }
}
