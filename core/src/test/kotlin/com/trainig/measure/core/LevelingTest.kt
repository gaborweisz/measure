package com.trainig.measure.core

import com.trainig.measure.core.geom.Leveling
import com.trainig.measure.core.geom.LinearAlgebra
import com.trainig.measure.core.geom.Vec2
import org.junit.Assert.assertEquals
import org.junit.Test
import kotlin.math.cos
import kotlin.math.sin

class LevelingTest {

    /** Projects plane points (z = 0, mm) with a camera 250 mm above, tilted [deg] about x then y. */
    private fun setup(degX: Double, degY: Double): Triple<List<Vec2>, List<Vec2>, DoubleArray> {
        val f = 3000.0
        val cx = 1500.0
        val cy = 2000.0
        val ax = Math.toRadians(degX)
        val ay = Math.toRadians(degY)
        val r0 = arrayOf(doubleArrayOf(1.0, 0.0, 0.0), doubleArrayOf(0.0, -1.0, 0.0), doubleArrayOf(0.0, 0.0, -1.0))
        val rx = arrayOf(doubleArrayOf(1.0, 0.0, 0.0), doubleArrayOf(0.0, cos(ax), -sin(ax)), doubleArrayOf(0.0, sin(ax), cos(ax)))
        val ry = arrayOf(doubleArrayOf(cos(ay), 0.0, sin(ay)), doubleArrayOf(0.0, 1.0, 0.0), doubleArrayOf(-sin(ay), 0.0, cos(ay)))
        val r = LinearAlgebra.mul3(ry, LinearAlgebra.mul3(rx, r0))
        val plane = (-4..4).flatMap { i -> (-4..4).map { j -> Vec2(i * 20.0, j * 20.0) } }
        val img = plane.map { p ->
            val xc = LinearAlgebra.mul3v(r, doubleArrayOf(p.x, p.y, -250.0))
            Vec2(f * xc[0] / xc[2] + cx, f * xc[1] / xc[2] + cy)
        }
        val n = LinearAlgebra.mul3v(r, doubleArrayOf(0.0, 0.0, 1.0))
        return Triple(plane, img, n)
    }

    @Test
    fun levelingMakesScaleUniform() {
        val (plane, img, n) = setup(8.0, -5.0)
        val h = Leveling.homography(3000.0, 3000.0, 1500.0, 2000.0, n)
        val lev = img.map { h.apply(it) }
        // Ratio of image distance to plane distance must be the same everywhere.
        val ratios = listOf(0 to 80, 8 to 72, 0 to 8, 72 to 80, 40 to 44).map { (a, b) ->
            lev[a].distanceTo(lev[b]) / plane[a].distanceTo(plane[b])
        }
        ratios.forEach { assertEquals(ratios[0], it, ratios[0] * 1e-9) }
        // Without leveling the scale varies by several percent.
        val raw = listOf(0 to 8, 72 to 80).map { (a, b) -> img[a].distanceTo(img[b]) / plane[a].distanceTo(plane[b]) }
        assert(kotlin.math.abs(raw[0] / raw[1] - 1) > 0.02)
    }

    @Test
    fun gravityConvention() {
        // Phone flat, screen up: gravity reaction +z → plane normal faces the camera (−z).
        val n = Leveling.normalFromGravity(0.0, 0.0, 1.0)
        assertEquals(-1.0, n[2], 0.0)
    }
}
