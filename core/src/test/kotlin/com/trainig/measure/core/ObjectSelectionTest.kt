package com.trainig.measure.core

import com.trainig.measure.core.geom.Vec2
import com.trainig.measure.core.model.ImageFrame
import com.trainig.measure.core.model.MeasureContext
import com.trainig.measure.core.model.MeasurementResult
import com.trainig.measure.core.model.RawObject
import com.trainig.measure.core.model.ReferenceInfo
import com.trainig.measure.core.model.ReferenceKind
import org.junit.Assert.assertEquals
import org.junit.Test

class ObjectSelectionTest {

    private fun result(): MeasurementResult {
        val ctx = MeasureContext(ReferenceInfo(ReferenceKind.CARD, sizeMm = 85.6), 0.001, 0.03)
        val raw = listOf(
            RawObject(Synthetic.circle(Vec2(0.0, 0.0), 30.0), emptyList()),
            RawObject(Synthetic.circle(Vec2(60.0, 0.0), 20.0), emptyList()),
            RawObject(Synthetic.circle(Vec2(120.0, 0.0), 10.0), emptyList()),
        )
        return MeasurementCore.recompute(
            MeasurementResult(ctx, raw, emptyList(), 0, ImageFrame(1, 1, 1.0, 0.0, 0.0), emptyList(), emptyList(), 0L)
        )
    }

    @Test
    fun defaultShowsOnlyActive() {
        assertEquals(listOf(0), result().visibleObjects)
    }

    @Test
    fun selectingAddsAndActivates() {
        val r = MeasurementCore.selectObject(result(), 2)
        assertEquals(listOf(0, 2), r.visibleObjects)
        assertEquals(2, r.selected)
    }

    @Test
    fun hidingActiveMovesActivityAndLastStays() {
        var r = MeasurementCore.selectObject(result(), 1)
        r = MeasurementCore.setObjectVisible(r, 1, false)
        assertEquals(listOf(0), r.visibleObjects)
        assertEquals(0, r.selected)
        r = MeasurementCore.setObjectVisible(r, 0, false)
        assertEquals(listOf(0), r.visibleObjects)
    }

    @Test
    fun visibilitySurvivesEditsAndSerialisation() {
        var r = MeasurementCore.showAllObjects(result())
        r = MeasurementCore.setHidden(r, "A", true)
        val back = MeasurementCore.decode(MeasurementCore.encode(r))
        assertEquals(listOf(0, 1, 2), back.visibleObjects)
    }
}
