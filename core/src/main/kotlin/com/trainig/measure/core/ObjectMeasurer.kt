package com.trainig.measure.core

import com.trainig.measure.core.geom.Fits
import com.trainig.measure.core.geom.Polygons
import com.trainig.measure.core.geom.Vec2
import com.trainig.measure.core.model.CenterDistance
import com.trainig.measure.core.model.Dimension
import com.trainig.measure.core.model.DimensionKind
import com.trainig.measure.core.model.HeightCorrection
import com.trainig.measure.core.model.HolePosition
import com.trainig.measure.core.model.MeasureContext
import com.trainig.measure.core.model.MeasuredObject
import com.trainig.measure.core.model.QualityIssue
import com.trainig.measure.core.model.RawObject
import com.trainig.measure.core.model.RingSizes
import com.trainig.measure.core.model.Shape
import com.trainig.measure.core.model.ShapeFit
import com.trainig.measure.core.model.ShapeRole
import com.trainig.measure.core.model.ShapeType
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.hypot

/**
 * Turns raw contours (plane mm) of one object into measured shapes: outline A and holes
 * B, C…, each classified and dimensioned with uncertainty, plus hole positions,
 * narrowest walls, centre distances and, on request, ring sizes.
 */
object ObjectMeasurer {

    const val CENTRED_MM = 0.1

    fun label(index: Int): String {
        var i = index
        val sb = StringBuilder()
        do {
            sb.insert(0, 'A' + i % 26)
            i = i / 26 - 1
        } while (i >= 0)
        return sb.toString()
    }

    /** Scales points about the camera nadir by (d − h) / d. */
    fun correctHeight(points: List<Vec2>, hc: HeightCorrection): List<Vec2> {
        val f = hc.factor
        return points.map { hc.nadir + (it - hc.nadir) * f }
    }

    fun measure(raw: RawObject, ctx: MeasureContext): MeasuredObject {
        val outlinePts = ctx.heightCorrection?.let { correctHeight(raw.outline, it) } ?: raw.outline
        val issues = ArrayList<QualityIssue>()
        if (raw.ignoredHoles.isNotEmpty()) issues += QualityIssue.REFLECTIONS_IGNORED

        val outline = buildShape(label(0), ShapeRole.OUTLINE, outlinePts, raw, ctx)
        val holes = raw.holes.mapIndexed { i, h -> buildShape(label(i + 1), ShapeRole.HOLE, h, raw, ctx) }
        val shapes = listOf(outline) + holes

        // Overall size: minimum-area bounding rectangle (width = longer side), or card-aligned box.
        // Extremes of raw edge points are biased outwards by noise, so use the fitted model
        // boundary (or a smoothed contour for irregular outlines).
        val boxPts = if (outline.fit.rms < 2 * ctx.fitToleranceMm) ModelContours.of(outline.fit) ?: smooth(outlinePts)
        else smooth(outlinePts)
        val box = (if (ctx.alignToCard) Polygons.boundingBox(boxPts) else Polygons.minAreaRect(boxPts))
            .longSideFirst()
        val outlineEdge = Uncertainty.edgeSigma(ctx, outline.fit.rms, outlinePts.size)
        val overallW = Dimension(DimensionKind.WIDTH, box.width, Uncertainty.length(box.width, ctx, outlineEdge, true))
        val overallH = Dimension(DimensionKind.HEIGHT, box.height, Uncertainty.length(box.height, ctx, outlineEdge, true))

        // Reference frame for positions: outline centre and its own axes.
        val (frameCenter, frameAngle) = frameOf(outline.fit, box.center, box.angle)
        val axisX = Vec2.ofAngle(frameAngle)
        val axisY = axisX.perp()
        val rectangular = outline.type == ShapeType.RECTANGLE || outline.type == ShapeType.SQUARE
        val (halfX, halfY) = if (rectangular) {
            // Fitted width runs along outline.fit.angle; frame may be rotated by 90°.
            val aligned = abs(Fits.normAngle(outline.fit.angle - frameAngle)) < PI / 4
            if (aligned) outline.fit.width / 2 to outline.fit.height / 2 else outline.fit.height / 2 to outline.fit.width / 2
        } else 0.0 to 0.0

        val visibleHoles = holes.filter { !it.hidden }
        val positions = visibleHoles.map { hole ->
            val holeEdge = Uncertainty.edgeSigma(ctx, hole.fit.rms, hole.contour.size)
            val rel = hole.fit.center - frameCenter
            val dx = rel dot axisX
            val dy = rel dot axisY
            val posEdge = hypot(holeEdge, outlineEdge)
            val edges = if (rectangular) listOf(halfX + dx, halfX - dx, halfY + dy, halfY - dy).map {
                Dimension(DimensionKind.LENGTH, it, Uncertainty.position(it, ctx, posEdge))
            } else emptyList()
            // Use the fitted (noise-free) boundaries when the fits are good: the minimum
            // over noisy edge points is biased low by the edge noise.
            val wall = Polygons.boundaryDistance(boundaryOf(hole, ctx), boundaryOf(outline, ctx))
            HolePosition(
                label = hole.label,
                dx = Dimension(DimensionKind.LENGTH, dx, Uncertainty.position(abs(dx), ctx, posEdge)),
                dy = Dimension(DimensionKind.LENGTH, dy, Uncertainty.position(abs(dy), ctx, posEdge)),
                edgeDistances = edges,
                narrowestWall = Dimension(DimensionKind.LENGTH, wall, Uncertainty.length(wall, ctx, posEdge, false)),
                centred = hypot(dx, dy) <= CENTRED_MM,
            )
        }
        val centerDistances = buildList {
            for (i in visibleHoles.indices) for (j in i + 1 until visibleHoles.size) {
                val a = visibleHoles[i]
                val b = visibleHoles[j]
                val d = a.fit.center.distanceTo(b.fit.center)
                val e = hypot(
                    Uncertainty.edgeSigma(ctx, a.fit.rms, a.contour.size),
                    Uncertainty.edgeSigma(ctx, b.fit.rms, b.contour.size),
                )
                add(CenterDistance(a.label, b.label, Dimension(DimensionKind.LENGTH, d, Uncertainty.position(d, ctx, e))))
            }
        }

        val ring = if (ctx.ringSizing) ringSizes(outline, visibleHoles, ctx, issues) else null

        val lowConfidence = shapes.filter { !it.hidden }.any { s ->
            s.dims.any { it.kind.isPrimary && it.uncertainty > Uncertainty.target(it.value, ctx.reference.kind) }
        }
        if (lowConfidence) issues += QualityIssue.LOW_CONFIDENCE

        return MeasuredObject(
            shapes = shapes,
            overallWidth = overallW,
            overallHeight = overallH,
            overallCenter = box.center,
            overallAngle = box.angle,
            frameCenter = frameCenter,
            frameAngle = frameAngle,
            positions = positions,
            centerDistances = centerDistances,
            ring = ring,
            lowConfidence = lowConfidence,
            issues = issues,
        )
    }

    private fun buildShape(label: String, role: ShapeRole, pts: List<Vec2>, raw: RawObject, ctx: MeasureContext): Shape {
        val forced = raw.overrides[label]
        val fit = ShapeClassifier.classify(pts, ctx.fitToleranceMm, forced)
        val outline = role == ShapeRole.OUTLINE
        val edge = Uncertainty.edgeSigma(ctx, fit.rms, pts.size)
        val perimeter = Polygons.perimeter(pts)
        val dims = fit.dims.map { d ->
            val u = when (d.kind) {
                DimensionKind.SIDES -> 0.0
                DimensionKind.AREA -> Uncertainty.area(d.value, perimeter, ctx, edge, outline)
                DimensionKind.PERIMETER -> Uncertainty.length(d.value, ctx, edge, outline)
                DimensionKind.CORNER_RADIUS, DimensionKind.ROUNDNESS -> 2 * edge
                else -> Uncertainty.length(d.value, ctx, edge, outline)
            }
            d.copy(uncertainty = u)
        }
        return Shape(
            label = label,
            role = role,
            contour = pts,
            fit = fit.copy(dims = dims),
            hidden = label in raw.hidden,
            typeOverridden = forced != null,
        )
    }

    /** Circular moving average over ±[half] points. */
    fun smooth(pts: List<Vec2>, half: Int = 3): List<Vec2> {
        if (pts.size < 2 * half + 1) return pts
        val n = pts.size
        return List(n) { i ->
            var sx = 0.0
            var sy = 0.0
            for (k in -half..half) {
                val p = pts[(i + k + n) % n]
                sx += p.x; sy += p.y
            }
            Vec2(sx / (2 * half + 1), sy / (2 * half + 1))
        }
    }

    private fun boundaryOf(s: Shape, ctx: MeasureContext): List<Vec2> =
        (if (s.fit.rms < 2 * ctx.fitToleranceMm) ModelContours.of(s.fit) else null) ?: s.contour

    /** Outline centre and axis, with the axis normalised into (−45°, 45°]. */
    private fun frameOf(fit: ShapeFit, boxCenter: Vec2, boxAngle: Double): Pair<Vec2, Double> {
        val (center, angle) = when (fit.type) {
            ShapeType.CIRCLE -> fit.center to 0.0
            ShapeType.IRREGULAR -> boxCenter to boxAngle
            else -> fit.center to fit.angle
        }
        var a = angle
        while (a > PI / 4) a -= PI / 2
        while (a <= -PI / 4) a += PI / 2
        return center to a
    }

    private fun diameterOf(s: Shape): Dimension? = when (s.type) {
        ShapeType.CIRCLE -> s.dims.first { it.kind == DimensionKind.DIAMETER }
        ShapeType.ELLIPSE -> {
            val major = s.dims.first { it.kind == DimensionKind.MAJOR_AXIS }
            val minor = s.dims.first { it.kind == DimensionKind.MINOR_AXIS }
            Dimension(DimensionKind.DIAMETER, (major.value + minor.value) / 2, maxOf(major.uncertainty, minor.uncertainty))
        }
        else -> null
    }

    private fun ringSizes(outline: Shape, holes: List<Shape>, ctx: MeasureContext, issues: MutableList<QualityIssue>): RingSizes? {
        val hole = holes.maxByOrNull { Polygons.area(it.contour) } ?: run {
            issues += QualityIssue.RING_NOT_ROUND
            return null
        }
        val inner = diameterOf(hole) ?: run {
            issues += QualityIssue.RING_NOT_ROUND
            return null
        }
        val outer = diameterOf(outline)
        if (outline.type != ShapeType.CIRCLE || hole.type != ShapeType.CIRCLE || holes.size != 1) {
            issues += QualityIssue.RING_NOT_ROUND
        }
        val band = outer?.let {
            Dimension(DimensionKind.WIDTH, (it.value - inner.value) / 2, hypot(it.uncertainty, inner.uncertainty) / 2)
        }
        val d = inner.value
        return RingSizes(
            innerDiameter = inner,
            outerDiameter = outer,
            bandWidth = band,
            circumferenceMm = RingSizer.circumference(d),
            eu = RingSizer.eu(d),
            us = RingSizer.us(d),
            uk = RingSizer.uk(d),
        )
    }
}
