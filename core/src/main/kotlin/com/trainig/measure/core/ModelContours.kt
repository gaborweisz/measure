package com.trainig.measure.core

import com.trainig.measure.core.geom.Vec2
import com.trainig.measure.core.model.ShapeFit
import com.trainig.measure.core.model.ShapeType
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin

/** Dense boundary points of a fitted model (noise-free), or null for irregular shapes. */
object ModelContours {

    fun of(fit: ShapeFit, step: Double = 0.05): List<Vec2>? = when (fit.type) {
        ShapeType.CIRCLE -> ellipse(fit.center, fit.radius, fit.radius, 0.0, step)
        ShapeType.ELLIPSE -> ellipse(fit.center, fit.a, fit.b, fit.angle, step)
        ShapeType.RECTANGLE, ShapeType.SQUARE -> roundedRect(fit.center, fit.width, fit.height, fit.cornerRadius, fit.angle, step)
        ShapeType.SLOT -> roundedRect(fit.center, fit.width, fit.height, fit.height / 2, fit.angle, step)
        ShapeType.POLYGON -> polyline(fit.vertices, step)
        ShapeType.IRREGULAR -> null
    }

    private fun ellipse(c: Vec2, a: Double, b: Double, angle: Double, step: Double): List<Vec2> {
        val n = max(64, (2 * PI * max(a, b) / step).toInt()).coerceAtMost(4000)
        return List(n) { i ->
            val t = 2 * PI * i / n
            Vec2(a * cos(t), b * sin(t)).rotate(angle) + c
        }
    }

    private fun roundedRect(c: Vec2, w: Double, h: Double, r0: Double, angle: Double, step: Double): List<Vec2> {
        val r = r0.coerceIn(0.0, minOf(w, h) / 2)
        val hw = w / 2 - r
        val hh = h / 2 - r
        val pts = ArrayList<Vec2>()
        fun seg(a: Vec2, b: Vec2) {
            val n = max(1, (a.distanceTo(b) / step).toInt())
            for (i in 0 until n) pts += a + (b - a) * (i.toDouble() / n)
        }
        fun arc(cx: Double, cy: Double, a0: Double) {
            if (r <= 1e-9) return
            val n = max(2, (r * PI / 2 / step).toInt())
            for (i in 0 until n) {
                val t = a0 + PI / 2 * i / n
                pts += Vec2(cx + r * cos(t), cy + r * sin(t))
            }
        }
        seg(Vec2(-hw, -h / 2), Vec2(hw, -h / 2)); arc(hw, -hh, -PI / 2)
        seg(Vec2(w / 2, -hh), Vec2(w / 2, hh)); arc(hw, hh, 0.0)
        seg(Vec2(hw, h / 2), Vec2(-hw, h / 2)); arc(-hw, hh, PI / 2)
        seg(Vec2(-w / 2, hh), Vec2(-w / 2, -hh)); arc(-hw, -hh, PI)
        return pts.map { it.rotate(angle) + c }
    }

    private fun polyline(v: List<Vec2>, step: Double): List<Vec2> {
        val pts = ArrayList<Vec2>()
        for (i in v.indices) {
            val a = v[i]
            val b = v[(i + 1) % v.size]
            val n = max(1, (a.distanceTo(b) / step).toInt())
            for (k in 0 until n) pts += a + (b - a) * (k.toDouble() / n)
        }
        return pts
    }
}
