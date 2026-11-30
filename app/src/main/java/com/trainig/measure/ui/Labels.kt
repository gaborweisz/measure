package com.trainig.measure.ui

import android.content.Context
import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalConfiguration
import com.trainig.measure.R
import com.trainig.measure.core.Currency
import com.trainig.measure.core.LengthUnit
import com.trainig.measure.core.UnitFormatter
import com.trainig.measure.core.model.DimensionKind
import com.trainig.measure.core.model.MeasuredObject
import com.trainig.measure.core.model.QualityIssue
import com.trainig.measure.core.model.ReferenceKind
import com.trainig.measure.core.model.ShapeRole
import com.trainig.measure.core.model.ShapeType
import java.util.Locale

object Labels {
    @StringRes
    fun shape(t: ShapeType) = when (t) {
        ShapeType.CIRCLE -> R.string.shape_circle
        ShapeType.ELLIPSE -> R.string.shape_ellipse
        ShapeType.RECTANGLE -> R.string.shape_rectangle
        ShapeType.SQUARE -> R.string.shape_square
        ShapeType.POLYGON -> R.string.shape_polygon
        ShapeType.SLOT -> R.string.shape_slot
        ShapeType.IRREGULAR -> R.string.shape_irregular
    }

    @StringRes
    fun dimension(k: DimensionKind) = when (k) {
        DimensionKind.DIAMETER -> R.string.dim_diameter
        DimensionKind.ROUNDNESS -> R.string.dim_roundness
        DimensionKind.MAJOR_AXIS -> R.string.dim_major
        DimensionKind.MINOR_AXIS -> R.string.dim_minor
        DimensionKind.WIDTH -> R.string.dim_width
        DimensionKind.HEIGHT -> R.string.dim_height
        DimensionKind.CORNER_RADIUS -> R.string.dim_corner_radius
        DimensionKind.SIDES -> R.string.dim_sides
        DimensionKind.SIDE_LENGTH -> R.string.dim_side_length
        DimensionKind.ACROSS_FLATS -> R.string.dim_across_flats
        DimensionKind.ACROSS_CORNERS -> R.string.dim_across_corners
        DimensionKind.LENGTH -> R.string.dim_length
        DimensionKind.AREA -> R.string.dim_area
        DimensionKind.PERIMETER -> R.string.dim_perimeter
    }

    @StringRes
    fun issue(i: QualityIssue, reference: ReferenceKind = ReferenceKind.CARD) = when (i) {
        QualityIssue.REFERENCE_NOT_FOUND ->
            if (reference == ReferenceKind.COIN) R.string.msg_reference_not_found_coin else R.string.msg_reference_not_found
        QualityIssue.TILTED -> R.string.msg_tilted
        QualityIssue.BLURRY -> R.string.msg_blurry
        QualityIssue.LIGHTING -> R.string.msg_lighting
        QualityIssue.OBJECT_AT_EDGE, QualityIssue.OBJECT_TOUCHES_REFERENCE -> R.string.msg_object_at_edge
        QualityIssue.MULTIPLE_OBJECTS -> R.string.msg_multiple_objects
        QualityIssue.LOW_CONTRAST -> R.string.msg_low_contrast
        QualityIssue.LOW_CONFIDENCE -> R.string.msg_low_confidence
        QualityIssue.NO_OBJECT -> R.string.msg_no_object
        QualityIssue.RING_NOT_ROUND -> R.string.msg_ring_not_round
        QualityIssue.REFLECTIONS_IGNORED -> R.string.msg_reflections_ignored
    }

    @StringRes
    fun unit(u: LengthUnit) = when (u) {
        LengthUnit.MM -> R.string.unit_mm
        LengthUnit.CM -> R.string.unit_cm
        LengthUnit.INCH -> R.string.unit_inch
    }

    @StringRes
    fun currency(c: Currency) = when (c) {
        Currency.EUR -> R.string.currency_eur
        Currency.USD -> R.string.currency_usd
        Currency.HUF -> R.string.currency_huf
    }

    @StringRes
    fun role(r: ShapeRole) = if (r == ShapeRole.OUTLINE) R.string.result_outline else R.string.result_hole

    /** Plain-text summary of one object, used for sharing and accessibility. */
    fun summary(context: Context, obj: MeasuredObject, fmt: UnitFormatter): String = buildString {
        append(context.getString(R.string.result_overall)).append(": ")
        append(context.getString(R.string.result_overall_value, fmt.length(obj.overallWidth.value, obj.overallWidth.uncertainty), fmt.length(obj.overallHeight.value, obj.overallHeight.uncertainty)))
        append('\n')
        for (s in obj.shapes.filter { !it.hidden }) {
            append(context.getString(R.string.result_shape_header, s.label, context.getString(shape(s.type)), context.getString(role(s.role))))
            append(": ")
            append(s.dims.joinToString("; ") { d -> "${context.getString(dimension(d.kind))} ${fmt.dimensionWithUncertainty(d)}" })
            append('\n')
        }
        for (p in obj.positions) {
            append(p.label).append(": ")
            if (p.centred) append(context.getString(R.string.result_centred)).append("; ")
            else append(context.getString(R.string.result_offset, fmt.length(p.dx.value, p.dx.uncertainty), fmt.length(p.dy.value, p.dy.uncertainty))).append("; ")
            append(context.getString(R.string.result_wall, fmt.dimensionWithUncertainty(p.narrowestWall)))
            append('\n')
        }
        obj.ring?.let { r ->
            append(context.getString(R.string.ring_title)).append(": ")
            append(context.getString(R.string.ring_inner)).append(' ').append(fmt.dimensionWithUncertainty(r.innerDiameter)).append("; ")
            append(context.getString(R.string.ring_eu)).append(' ').append(fmt.ringSize(r.eu, 1)).append("; ")
            append(context.getString(R.string.ring_us)).append(' ').append(r.us.joinToString("/") { fmt.ringSize(it, 2) }).append("; ")
            append(context.getString(R.string.ring_uk)).append(' ').append(r.uk.joinToString("/"))
            append('\n')
        }
        if (obj.lowConfidence) append(context.getString(R.string.msg_low_confidence)).append('\n')
    }
}

@Composable
fun currentLocale(): Locale = LocalConfiguration.current.locales[0] ?: Locale.getDefault()

@Composable
fun rememberFormatter(unit: LengthUnit): UnitFormatter = UnitFormatter(unit, currentLocale())
