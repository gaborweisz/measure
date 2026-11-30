package com.trainig.measure.core

import com.trainig.measure.core.model.Dimension
import com.trainig.measure.core.model.DimensionKind
import java.text.NumberFormat
import java.util.Locale
import kotlin.math.abs

enum class LengthUnit(val symbol: String, val mmPerUnit: Double) {
    MM("mm", 1.0), CM("cm", 10.0), INCH("in", 25.4)
}

/** Locale-aware number formatting (e.g. "17,3 mm" in Hungarian). */
class UnitFormatter(val unit: LengthUnit, val locale: Locale = Locale.getDefault()) {

    private fun decimalsFor(uncertaintyMm: Double): Int {
        val base = when (unit) {
            LengthUnit.MM -> if (uncertaintyMm in 0.0..0.099) 2 else 1
            LengthUnit.CM -> if (uncertaintyMm in 0.0..0.099) 3 else 2
            LengthUnit.INCH -> 3
        }
        return base
    }

    fun number(value: Double, decimals: Int): String {
        val nf = NumberFormat.getNumberInstance(locale)
        nf.minimumFractionDigits = decimals
        nf.maximumFractionDigits = decimals
        nf.isGroupingUsed = false
        return nf.format(value)
    }

    /** "12.4" in the current unit, no symbol. */
    fun value(mm: Double, uncertaintyMm: Double = 0.2): String =
        number(mm / unit.mmPerUnit, decimalsFor(uncertaintyMm))

    /** "12.4 mm". */
    fun length(mm: Double, uncertaintyMm: Double = 0.2): String = "${value(mm, uncertaintyMm)} ${unit.symbol}"

    /** "±0.2". */
    fun plusMinus(uncertaintyMm: Double): String {
        val u = abs(uncertaintyMm) / unit.mmPerUnit
        val decimals = when (unit) {
            LengthUnit.MM -> if (abs(uncertaintyMm) < 0.1) 2 else 1
            LengthUnit.CM -> if (abs(uncertaintyMm) < 0.1) 3 else 2
            LengthUnit.INCH -> 3
        }
        return "±${number(u, decimals)}"
    }

    fun area(mm2: Double): String = when (unit) {
        LengthUnit.MM -> "${number(mm2, 1)} mm²"
        LengthUnit.CM -> "${number(mm2 / 100, 2)} cm²"
        LengthUnit.INCH -> "${number(mm2 / (25.4 * 25.4), 3)} in²"
    }

    /** Formats a dimension's value with unit (no uncertainty). */
    fun dimension(d: Dimension): String = when (d.kind) {
        DimensionKind.SIDES -> d.value.toInt().toString()
        DimensionKind.AREA -> area(d.value)
        else -> length(d.value, d.uncertainty)
    }

    /** "12.4 mm ±0.2" or the area / count form. */
    fun dimensionWithUncertainty(d: Dimension): String = when (d.kind) {
        DimensionKind.SIDES -> dimension(d)
        DimensionKind.AREA -> "${area(d.value)} ${plusMinusArea(d.uncertainty)}"
        else -> "${length(d.value, d.uncertainty)} ${plusMinus(d.uncertainty)}"
    }

    private fun plusMinusArea(u: Double): String = when (unit) {
        LengthUnit.MM -> "±${number(u, 1)}"
        LengthUnit.CM -> "±${number(u / 100, 2)}"
        LengthUnit.INCH -> "±${number(u / (25.4 * 25.4), 3)}"
    }

    fun ringSize(value: Double, decimals: Int): String = number(value, decimals)
}
