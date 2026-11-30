package com.trainig.measure.core

import com.trainig.measure.core.geom.Vec2
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.random.Random

/** Synthetic contours resembling sub-pixel edge output (dense points + Gaussian noise). */
object Synthetic {
    private fun noise(rnd: Random, sigma: Double): Double {
        // Box–Muller
        val u1 = rnd.nextDouble().coerceAtLeast(1e-12)
        val u2 = rnd.nextDouble()
        return sigma * kotlin.math.sqrt(-2 * kotlin.math.ln(u1)) * cos(2 * PI * u2)
    }

    private fun jitter(pts: List<Vec2>, sigma: Double, seed: Int): List<Vec2> {
        val rnd = Random(seed)
        return pts.map { Vec2(it.x + noise(rnd, sigma), it.y + noise(rnd, sigma)) }
    }

    fun circle(c: Vec2, d: Double, n: Int = 600, sigma: Double = 0.02, seed: Int = 1) =
        jitter(List(n) { i -> val t = 2 * PI * i / n; Vec2(c.x + d / 2 * cos(t), c.y + d / 2 * sin(t)) }, sigma, seed)

    fun ellipse(c: Vec2, major: Double, minor: Double, angle: Double, n: Int = 600, sigma: Double = 0.02, seed: Int = 2) =
        jitter(List(n) { i ->
            val t = 2 * PI * i / n
            Vec2(major / 2 * cos(t), minor / 2 * sin(t)).rotate(angle) + c
        }, sigma, seed)

    /** Rounded rectangle, traced along its boundary. */
    fun roundedRect(c: Vec2, w: Double, h: Double, r: Double, angle: Double, step: Double = 0.05, sigma: Double = 0.02, seed: Int = 3): List<Vec2> {
        val pts = ArrayList<Vec2>()
        val hw = w / 2 - r
        val hh = h / 2 - r
        fun seg(a: Vec2, b: Vec2) {
            val n = max(1, (a.distanceTo(b) / step).toInt())
            for (i in 0 until n) pts += a + (b - a) * (i.toDouble() / n)
        }
        fun arc(cx: Double, cy: Double, a0: Double) {
            if (r <= 0) return
            val n = max(2, (r * PI / 2 / step).toInt())
            for (i in 0 until n) { val t = a0 + PI / 2 * i / n; pts += Vec2(cx + r * cos(t), cy + r * sin(t)) }
        }
        seg(Vec2(-hw, -h / 2), Vec2(hw, -h / 2)); arc(hw, -hh, -PI / 2)
        seg(Vec2(w / 2, -hh), Vec2(w / 2, hh)); arc(hw, hh, 0.0)
        seg(Vec2(hw, h / 2), Vec2(-hw, h / 2)); arc(-hw, hh, PI / 2)
        seg(Vec2(-w / 2, hh), Vec2(-w / 2, -hh)); arc(-hw, -hh, PI)
        return jitter(pts.map { it.rotate(angle) + c }, sigma, seed)
    }

    fun slot(c: Vec2, length: Double, width: Double, angle: Double, sigma: Double = 0.02) =
        roundedRect(c, length, width, width / 2 - 1e-9, angle, sigma = sigma, seed = 4)

    fun regularPolygon(c: Vec2, acrossFlats: Double, sides: Int, rotation: Double, step: Double = 0.05, sigma: Double = 0.02): List<Vec2> {
        val apothem = acrossFlats / 2
        val circum = apothem / cos(PI / sides)
        val v = List(sides) { i -> val t = rotation + 2 * PI * i / sides; Vec2(c.x + circum * cos(t), c.y + circum * sin(t)) }
        val pts = ArrayList<Vec2>()
        for (i in 0 until sides) {
            val a = v[i]; val b = v[(i + 1) % sides]
            val n = max(1, (a.distanceTo(b) / step).toInt())
            for (k in 0 until n) pts += a + (b - a) * (k.toDouble() / n)
        }
        return jitter(pts, sigma, 5)
    }

    fun near(expected: Double, actual: Double, tol: Double) = abs(expected - actual) <= tol
    fun clamp(v: Double, lo: Double, hi: Double) = min(hi, max(lo, v))
}
