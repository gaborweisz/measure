package com.trainig.measure.ui

import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import com.trainig.measure.core.UnitFormatter
import com.trainig.measure.core.geom.Polygons
import com.trainig.measure.core.geom.Vec2
import com.trainig.measure.core.model.DimensionKind
import com.trainig.measure.core.model.MeasuredObject
import com.trainig.measure.core.model.MeasurementResult
import com.trainig.measure.core.model.Shape
import com.trainig.measure.core.model.ShapeRole
import com.trainig.measure.core.model.ShapeType
import kotlin.math.max

/**
 * Draws shapes, labels (A, B, C…) and dimension lines over the rectified photo with
 * android.graphics, so the same drawing is used on screen and in the shared image.
 */
class AnnotationRenderer(private val density: Float) {

    /** Maps plane mm to canvas pixels: image px × [scale] + offset. */
    data class Mapping(val result: MeasurementResult, val scale: Float, val offsetX: Float, val offsetY: Float) {
        fun map(p: Vec2): Pair<Float, Float> {
            val px = result.image.toPx(p)
            return (px.x * scale + offsetX).toFloat() to (px.y * scale + offsetY).toFloat()
        }

        fun unmap(x: Float, y: Float): Vec2 = result.image.toMm(Vec2(((x - offsetX) / scale).toDouble(), ((y - offsetY) / scale).toDouble()))
        val pxPerMm: Float get() = (result.image.pxPerMm * scale).toFloat()
    }

    private val outlineColor = 0xFF1E88E5.toInt()
    private val holeColor = 0xFFE65100.toInt()
    private val selectedColor = 0xFF00C853.toInt()
    private val greyColor = 0xFF9E9E9E.toInt()
    private val refColor = 0xCCFFFFFF.toInt()

    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeJoin = Paint.Join.ROUND }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFFFFFF.toInt(); isFakeBoldText = true }
    private val dash = DashPathEffect(floatArrayOf(6f * density, 4f * density), 0f)

    fun draw(canvas: Canvas, m: Mapping, fmt: UnitFormatter, selectedLabel: String?, textScale: Float = 1f) {
        val r = m.result
        text.textSize = 12f * density * textScale
        // Reference outline (dashed).
        stroke.pathEffect = dash
        stroke.color = refColor
        stroke.strokeWidth = 1.5f * density * textScale
        canvas.drawPath(path(r.referenceOutline, m), stroke)
        stroke.pathEffect = null

        val shown = r.visibleObjects
        // Objects that are not selected: faint dashed outline only, so they can be tapped.
        r.objects.forEachIndexed { i, obj ->
            if (i in shown) return@forEachIndexed
            stroke.pathEffect = dash
            stroke.color = 0x99FFFFFF.toInt()
            stroke.strokeWidth = 1.5f * density * textScale
            canvas.drawPath(path(obj.outline.contour, m), stroke)
            stroke.pathEffect = null
        }
        // Areas set aside as reflections: faint dotted outline, so it's clear what was ignored.
        stroke.pathEffect = DashPathEffect(floatArrayOf(2f * density, 3f * density), 0f)
        stroke.color = 0xAAB0BEC5.toInt()
        stroke.strokeWidth = 1.2f * density * textScale
        for (i in shown) r.raw.getOrNull(i)?.ignoredHoles?.forEach { canvas.drawPath(path(it, m), stroke) }
        stroke.pathEffect = null
        // Selected objects: full measurements. Labels get the object number when several are shown.
        for (i in shown) {
            val obj = r.objects[i]
            val prefix = if (shown.size > 1) "${i + 1}" else ""
            for (s in obj.shapes) {
                if (s.hidden) continue
                val isSel = i == r.selected && s.label == selectedLabel
                drawShape(canvas, m, obj, s, prefix, isSel, fmt, textScale)
            }
        }
    }

    private fun colorFor(obj: MeasuredObject, s: Shape, selected: Boolean) = when {
        selected -> selectedColor
        obj.lowConfidence -> greyColor
        s.role == ShapeRole.OUTLINE -> outlineColor
        else -> holeColor
    }

    private fun drawShape(
        canvas: Canvas, m: Mapping, obj: MeasuredObject, s: Shape,
        prefix: String, selected: Boolean, fmt: UnitFormatter, ts: Float,
    ) {
        val color = colorFor(obj, s, selected)
        stroke.color = color
        stroke.strokeWidth = (if (selected) 3.5f else 2f) * density * ts
        canvas.drawPath(path(s.contour, m), stroke)

        stroke.strokeWidth = 1.2f * density * ts
        val f = s.fit
        val fmtLen = { d: DimensionKind -> s.dims.firstOrNull { it.kind == d }?.let { fmt.value(it.value, it.uncertainty) } }
        val outline = s.role == ShapeRole.OUTLINE
        when (f.type) {
            ShapeType.CIRCLE -> {
                val a = f.center + Vec2(-f.radius, 0.0)
                val b = f.center + Vec2(f.radius, 0.0)
                dimLine(canvas, m, a, b, "Ø" + (fmtLen(DimensionKind.DIAMETER) ?: ""), color, ts)
            }
            ShapeType.ELLIPSE -> {
                val ax = Vec2.ofAngle(f.angle)
                dimLine(canvas, m, f.center - ax * f.a, f.center + ax * f.a, fmtLen(DimensionKind.MAJOR_AXIS) ?: "", color, ts)
                dimLine(canvas, m, f.center - ax.perp() * f.b, f.center + ax.perp() * f.b, fmtLen(DimensionKind.MINOR_AXIS) ?: "", color, ts)
            }
            ShapeType.RECTANGLE, ShapeType.SQUARE, ShapeType.SLOT -> {
                val ax = Vec2.ofAngle(f.angle)
                val ay = ax.perp()
                val off = if (outline) max(4.0, 0.08 * f.height) else 0.0
                val wKind = if (f.type == ShapeType.SLOT) DimensionKind.LENGTH else DimensionKind.WIDTH
                val hKind = if (f.type == ShapeType.SLOT) DimensionKind.WIDTH else DimensionKind.HEIGHT
                val yLine = if (outline) f.height / 2 + off else 0.0
                dimLine(canvas, m, f.center - ax * (f.width / 2) + ay * yLine, f.center + ax * (f.width / 2) + ay * yLine, fmtLen(wKind) ?: "", color, ts)
                val xLine = if (outline) f.width / 2 + off else 0.0
                dimLine(canvas, m, f.center + ax * xLine - ay * (f.height / 2), f.center + ax * xLine + ay * (f.height / 2), fmtLen(hKind) ?: "", color, ts)
            }
            ShapeType.POLYGON -> {
                val flats = s.dims.firstOrNull { it.kind == DimensionKind.ACROSS_FLATS }
                if (flats != null && f.vertices.size >= 2) {
                    val mid = (f.vertices[0] + f.vertices[1]) / 2.0
                    val dir = (mid - f.center).normalized()
                    dimLine(canvas, m, f.center - dir * (flats.value / 2), f.center + dir * (flats.value / 2), fmt.value(flats.value, flats.uncertainty), color, ts)
                } else {
                    val ac = s.dims.firstOrNull { it.kind == DimensionKind.ACROSS_CORNERS }
                    if (ac != null && f.vertices.isNotEmpty()) {
                        val dir = (f.vertices[0] - f.center).normalized()
                        dimLine(canvas, m, f.center - dir * (ac.value / 2), f.center + dir * (ac.value / 2), fmt.value(ac.value, ac.uncertainty), color, ts)
                    }
                }
            }
            ShapeType.IRREGULAR -> {
                val box = Polygons.minAreaRect(s.contour).longSideFirst()
                stroke.pathEffect = dash
                canvas.drawPath(path(box.corners(), m), stroke)
                stroke.pathEffect = null
                val ax = box.axisX
                val ay = box.axisY
                val off = if (outline) max(4.0, 0.08 * box.height) else 0.0
                dimLine(canvas, m, box.center - ax * (box.width / 2) + ay * (box.height / 2 + off), box.center + ax * (box.width / 2) + ay * (box.height / 2 + off), fmtLen(DimensionKind.WIDTH) ?: "", color, ts)
                dimLine(canvas, m, box.center + ax * (box.width / 2 + off) - ay * (box.height / 2), box.center + ax * (box.width / 2 + off) + ay * (box.height / 2), fmtLen(DimensionKind.HEIGHT) ?: "", color, ts)
            }
        }
        // Label badge.
        val labelAt = if (outline) {
            val minX = s.contour.minOf { it.x }
            val minY = s.contour.minOf { it.y }
            Vec2(minX, minY)
        } else f.center + Vec2(0.0, -(f.height.takeIf { it > 0 } ?: (f.radius * 2)).coerceAtLeast(2.0) / 2 - 2.5)
        badge(canvas, m, labelAt, prefix + s.label, color, ts)

        // Hole position: dashed line from outline centre when selected.
        if (selected && s.role == ShapeRole.HOLE) {
            stroke.pathEffect = dash
            stroke.color = color
            val (x0, y0) = m.map(obj.frameCenter)
            val (x1, y1) = m.map(f.center)
            canvas.drawLine(x0, y0, x1, y1, stroke)
            stroke.pathEffect = null
        }
    }

    private fun path(points: List<Vec2>, m: Mapping): Path {
        val p = Path()
        points.forEachIndexed { i, v ->
            val (x, y) = m.map(v)
            if (i == 0) p.moveTo(x, y) else p.lineTo(x, y)
        }
        p.close()
        return p
    }

    private fun dimLine(canvas: Canvas, m: Mapping, a: Vec2, b: Vec2, label: String, color: Int, ts: Float) {
        val (x0, y0) = m.map(a)
        val (x1, y1) = m.map(b)
        stroke.color = color
        canvas.drawLine(x0, y0, x1, y1, stroke)
        val dx = x1 - x0
        val dy = y1 - y0
        val len = kotlin.math.hypot(dx, dy)
        if (len < 1f) return
        val ux = dx / len
        val uy = dy / len
        val ah = 6f * density * ts
        fill.color = color
        for ((px, py, sgn) in listOf(Triple(x0, y0, 1f), Triple(x1, y1, -1f))) {
            val tri = Path()
            tri.moveTo(px, py)
            tri.lineTo(px + sgn * ux * ah - uy * ah * 0.45f, py + sgn * uy * ah + ux * ah * 0.45f)
            tri.lineTo(px + sgn * ux * ah + uy * ah * 0.45f, py + sgn * uy * ah - ux * ah * 0.45f)
            tri.close()
            canvas.drawPath(tri, fill)
        }
        pill(canvas, (x0 + x1) / 2, (y0 + y1) / 2, label, color, ts)
    }

    private fun pill(canvas: Canvas, cx: Float, cy: Float, label: String, color: Int, ts: Float) {
        if (label.isEmpty()) return
        val w = text.measureText(label)
        val h = text.textSize
        val pad = 4f * density * ts
        val rect = RectF(cx - w / 2 - pad, cy - h / 2 - pad / 2, cx + w / 2 + pad, cy + h / 2 + pad / 2)
        fill.color = (color and 0x00FFFFFF) or (0xE0 shl 24)
        canvas.drawRoundRect(rect, h, h, fill)
        canvas.drawText(label, cx - w / 2, cy + h / 2 - text.descent() / 2, text)
    }

    private fun badge(canvas: Canvas, m: Mapping, at: Vec2, label: String, color: Int, ts: Float) {
        val (x, y) = m.map(at)
        val r = 11f * density * ts
        fill.color = color
        val w = text.measureText(label)
        val half = maxOf(r, w / 2 + 5f * density * ts)
        canvas.drawRoundRect(RectF(x - half, y - r, x + half, y + r), r, r, fill)
        canvas.drawText(label, x - w / 2, y + text.textSize / 2 - text.descent() / 2, text)
    }
}
