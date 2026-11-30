package com.trainig.measure.core

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Converts a ring's inner diameter into ring sizes.
 *
 * - EU / ISO 8653: size = inner circumference in mm (π·d), to the nearest 0.5.
 * - US / Canada: (d − 11.63) / 0.8128, to the nearest quarter size.
 * - UK / Australia: letter sizes, A = 37.5 mm circumference, 0.625 mm per half size.
 *
 * When d is within [BOUNDARY_MM] of a size boundary both neighbouring sizes are returned.
 */
object RingSizer {
    const val US_BASE_MM = 11.63
    const val US_STEP_MM = 0.8128
    const val UK_A_CIRCUMFERENCE_MM = 37.5
    const val UK_HALF_STEP_MM = 0.625
    const val BOUNDARY_MM = 0.1

    fun circumference(d: Double) = PI * d

    fun eu(d: Double): Double = (circumference(d) * 2).roundToInt() / 2.0

    fun usExact(d: Double) = (d - US_BASE_MM) / US_STEP_MM

    fun us(d: Double): List<Double> {
        val exact = usExact(d)
        val q = (exact * 4).roundToInt() / 4.0
        val out = sortedSetOf(q)
        for (sign in listOf(-1, 1)) {
            val boundary = US_BASE_MM + US_STEP_MM * (q + sign * 0.125)
            if (abs(d - boundary) < BOUNDARY_MM) out += q + sign * 0.25
        }
        return out.filter { it >= 0.0 }.ifEmpty { listOf(0.0) }
    }

    fun ukIndex(d: Double) = (circumference(d) - UK_A_CIRCUMFERENCE_MM) / UK_HALF_STEP_MM

    fun uk(d: Double): List<String> {
        val exact = ukIndex(d)
        val i = exact.roundToInt()
        val out = sortedSetOf(i)
        val boundaryCirc = BOUNDARY_MM * PI
        for (sign in listOf(-1, 1)) {
            val boundary = UK_A_CIRCUMFERENCE_MM + UK_HALF_STEP_MM * (i + sign * 0.5)
            if (abs(circumference(d) - boundary) < boundaryCirc) out += i + sign
        }
        return out.filter { it >= 0 }.map { ukName(it) }.ifEmpty { listOf(ukName(0)) }
    }

    /** Half-size index (0 = A, 1 = A½, 2 = B …) to a UK size name; beyond Z: Z+1, Z+2 … */
    fun ukName(halfIndex: Int): String {
        val whole = halfIndex / 2
        val half = if (halfIndex % 2 == 1) "½" else ""
        return if (whole <= 25) "${'A' + whole}$half" else "Z+${whole - 25}$half"
    }
}
