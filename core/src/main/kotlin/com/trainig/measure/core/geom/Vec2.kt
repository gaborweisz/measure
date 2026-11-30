package com.trainig.measure.core.geom

import kotlinx.serialization.Serializable
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/** 2-D point / vector. Units depend on context (pixels or millimetres). */
@Serializable
data class Vec2(val x: Double, val y: Double) {
    operator fun plus(o: Vec2) = Vec2(x + o.x, y + o.y)
    operator fun minus(o: Vec2) = Vec2(x - o.x, y - o.y)
    operator fun times(s: Double) = Vec2(x * s, y * s)
    operator fun div(s: Double) = Vec2(x / s, y / s)
    operator fun unaryMinus() = Vec2(-x, -y)

    infix fun dot(o: Vec2) = x * o.x + y * o.y
    infix fun cross(o: Vec2) = x * o.y - y * o.x

    val length: Double get() = hypot(x, y)
    val angle: Double get() = atan2(y, x)

    fun normalized(): Vec2 {
        val l = length
        return if (l == 0.0) this else Vec2(x / l, y / l)
    }

    /** Perpendicular vector (rotated +90°). */
    fun perp() = Vec2(-y, x)

    fun rotate(rad: Double): Vec2 {
        val c = cos(rad)
        val s = sin(rad)
        return Vec2(c * x - s * y, s * x + c * y)
    }

    fun distanceTo(o: Vec2) = hypot(x - o.x, y - o.y)

    companion object {
        val ZERO = Vec2(0.0, 0.0)
        fun ofAngle(rad: Double) = Vec2(cos(rad), sin(rad))
    }
}

fun List<Vec2>.mean(): Vec2 {
    var sx = 0.0
    var sy = 0.0
    for (p in this) {
        sx += p.x; sy += p.y
    }
    return Vec2(sx / size, sy / size)
}
