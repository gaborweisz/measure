package com.trainig.measure.core

import com.trainig.measure.core.geom.Vec2
import com.trainig.measure.core.model.DimensionKind
import com.trainig.measure.core.model.ImageFrame
import com.trainig.measure.core.model.MeasureContext
import com.trainig.measure.core.model.MeasurementResult
import com.trainig.measure.core.model.QualityIssue
import com.trainig.measure.core.model.RawObject
import com.trainig.measure.core.model.ReferenceInfo
import com.trainig.measure.core.model.ReferenceKind
import com.trainig.measure.core.model.ShapeType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ShinyObjectTest {

    private val ctx = MeasureContext(ReferenceInfo(ReferenceKind.CARD, sizeMm = 85.6), 0.001, 0.03)

    /** A 60 × 30 rectangle whose top edge has a 4 mm wide, 0.6 mm deep notch (glare bite). */
    private fun notchedRectangle(): List<Vec2> =
        Synthetic.roundedRect(Vec2(0.0, 0.0), 60.0, 30.0, 0.0, 0.0).map { p ->
            if (p.y > 14.9 && p.x in 8.0..12.0) Vec2(p.x, p.y - 0.6) else p
        }

    @Test
    fun notchDoesNotBreakRectangle() {
        val fit = ShapeClassifier.classify(notchedRectangle())
        assertEquals(ShapeType.RECTANGLE, fit.type)
        assertEquals(60.0, fit.dims.first { it.kind == DimensionKind.WIDTH }.value, 0.05)
        assertEquals(30.0, fit.dims.first { it.kind == DimensionKind.HEIGHT }.value, 0.05)
    }

    @Test
    fun ignoredReflectionsAreReportedAndRestorable() {
        val raw = RawObject(
            outline = Synthetic.roundedRect(Vec2(0.0, 0.0), 60.0, 30.0, 0.0, 0.0),
            holes = emptyList(),
            ignoredHoles = listOf(Synthetic.circle(Vec2(10.0, 0.0), 5.0), Synthetic.circle(Vec2(-15.0, 5.0), 3.0)),
        )
        val r0 = MeasurementCore.recompute(
            MeasurementResult(ctx, listOf(raw), emptyList(), 0, ImageFrame(1, 1, 1.0, 0.0, 0.0), emptyList(), emptyList(), 0L)
        )
        assertEquals(1, r0.current!!.shapes.size)
        assertTrue(QualityIssue.REFLECTIONS_IGNORED in r0.current!!.issues)
        val r1 = MeasurementCore.restoreIgnoredHoles(r0)
        assertEquals(3, r1.current!!.shapes.size)
        val r2 = MeasurementCore.setAllHolesHidden(r1, true)
        assertTrue(r2.current!!.shapes.drop(1).all { it.hidden })
        assertTrue(r2.current!!.positions.isEmpty())
    }
}
