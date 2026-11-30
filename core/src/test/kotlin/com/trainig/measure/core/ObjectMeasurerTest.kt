package com.trainig.measure.core

import com.trainig.measure.core.geom.Homography
import com.trainig.measure.core.geom.Vec2
import com.trainig.measure.core.model.DimensionKind
import com.trainig.measure.core.model.HeightCorrection
import com.trainig.measure.core.model.ImageFrame
import com.trainig.measure.core.model.MeasureContext
import com.trainig.measure.core.model.MeasurementResult
import com.trainig.measure.core.model.RawObject
import com.trainig.measure.core.model.ReferenceInfo
import com.trainig.measure.core.model.ReferenceKind
import com.trainig.measure.core.model.ShapeType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ObjectMeasurerTest {

    private val ctx = MeasureContext(
        reference = ReferenceInfo(ReferenceKind.CARD, sizeMm = References.CARD_WIDTH_MM),
        scaleRelSigma = 0.0008,
        edgeSigmaMm = 0.03,
    )

    @Test
    fun squarePlateWithCentredRoundHole() {
        val c = Vec2(50.0, 80.0)
        val raw = RawObject(
            outline = Synthetic.roundedRect(c, 40.0, 40.0, 0.0, 0.15),
            holes = listOf(Synthetic.circle(c, 12.4)),
        )
        val obj = ObjectMeasurer.measure(raw, ctx)
        assertEquals(ShapeType.SQUARE, obj.outline.type)
        val b = obj.shapes[1]
        assertEquals("B", b.label)
        assertEquals(ShapeType.CIRCLE, b.type)
        assertEquals(12.4, b.dims.first { it.kind == DimensionKind.DIAMETER }.value, 0.02)
        val pos = obj.positions.single()
        assertTrue(pos.centred)
        assertEquals(13.8, pos.narrowestWall.value, 0.05)
        assertEquals(4, pos.edgeDistances.size)
        pos.edgeDistances.forEach { assertEquals(20.0, it.value, 0.05) }
        assertEquals(40.0, obj.overallWidth.value, 0.05)
        assertFalse(obj.lowConfidence)
        // Uncertainty on a 12.4 mm hole stays inside the ±0.25 mm target.
        assertTrue(b.dims.first().uncertainty < 0.25)
    }

    @Test
    fun offCentreHolesAndCentreDistance() {
        val c = Vec2(0.0, 0.0)
        val raw = RawObject(
            outline = Synthetic.roundedRect(c, 80.0, 30.0, 0.0, 0.0),
            holes = listOf(Synthetic.circle(Vec2(-25.0, 0.0), 6.0, seed = 7), Synthetic.circle(Vec2(25.0, 5.0), 6.0, seed = 8)),
        )
        val obj = ObjectMeasurer.measure(raw, ctx)
        val pB = obj.positions.first { it.label == "B" }
        assertEquals(-25.0, pB.dx.value, 0.05)
        assertFalse(pB.centred)
        val d = obj.centerDistances.single().distance.value
        assertEquals(kotlin.math.hypot(50.0, 5.0), d, 0.05)
    }

    @Test
    fun ringSizing() {
        val c = Vec2(0.0, 0.0)
        val raw = RawObject(outline = Synthetic.circle(c, 21.3), holes = listOf(Synthetic.circle(c, 17.3, seed = 9)))
        val obj = ObjectMeasurer.measure(raw, ctx.copy(ringSizing = true))
        val ring = obj.ring!!
        assertEquals(17.3, ring.innerDiameter.value, 0.02)
        assertEquals(2.0, ring.bandWidth!!.value, 0.03)
        assertEquals(54.5, ring.eu, 0.0)
        assertTrue(7.0 in ring.us)
        assertTrue("N½" in ring.uk)
    }

    @Test
    fun heightCorrectionShrinksOutline() {
        val c = Vec2(0.0, 0.0)
        val raw = RawObject(outline = Synthetic.circle(c, 50.0), holes = emptyList())
        val hc = HeightCorrection(objectHeightMm = 3.0, cameraDistanceMm = 250.0, nadir = c)
        val obj = ObjectMeasurer.measure(raw, ctx.copy(heightCorrection = hc))
        assertEquals(50.0 * 247.0 / 250.0, obj.outline.dims.first().value, 0.02)
    }

    @Test
    fun coinChangeRescalesAndSerialises() {
        val c = Vec2(0.0, 0.0)
        val raw = listOf(RawObject(outline = Synthetic.circle(c, 20.0), holes = emptyList()))
        val coinCtx = ctx.copy(reference = ReferenceInfo(ReferenceKind.COIN, "eur_1", 23.25))
        val r0 = MeasurementResult(coinCtx, raw, emptyList(), 0, ImageFrame(100, 100, 10.0, 0.0, 0.0), emptyList(), emptyList(), 0L)
        val r1 = MeasurementCore.recompute(r0)
        val r2 = MeasurementCore.changeReference(r1, ReferenceInfo(ReferenceKind.COIN, "eur_2", 25.75))
        assertEquals(20.0 * 25.75 / 23.25, r2.current!!.outline.dims.first().value, 0.02)
        val back = MeasurementCore.decode(MeasurementCore.encode(r2))
        assertEquals(r2.current!!.outline.dims.first().value, back.current!!.outline.dims.first().value, 1e-9)
    }

    @Test
    fun homographyRoundTrip() {
        val src = listOf(Vec2(100.0, 120.0), Vec2(900.0, 140.0), Vec2(880.0, 650.0), Vec2(120.0, 600.0))
        val dst = listOf(Vec2(0.0, 0.0), Vec2(85.6, 0.0), Vec2(85.6, 53.98), Vec2(0.0, 53.98))
        val h = Homography.fromPoints(src, dst)!!
        for (i in src.indices) {
            val p = h.apply(src[i])
            assertEquals(dst[i].x, p.x, 1e-6)
            assertEquals(dst[i].y, p.y, 1e-6)
        }
        val back = h.inverse().apply(dst[2])
        assertEquals(src[2].x, back.x, 1e-6)
    }

    @Test
    fun ringSizerBoundaries() {
        assertEquals(listOf(7.0), RingSizer.us(11.63 + 0.8128 * 7))
        // Just at a quarter boundary → both neighbours.
        assertEquals(listOf(7.0, 7.25), RingSizer.us(11.63 + 0.8128 * 7.125))
        assertEquals("A", RingSizer.ukName(0))
        assertEquals("N½", RingSizer.ukName(27))
        assertEquals("Z+1", RingSizer.ukName(52))
    }

    @Test
    fun localeFormatting() {
        val hu = UnitFormatter(LengthUnit.MM, java.util.Locale.forLanguageTag("hu-HU"))
        assertEquals("17,3 mm", hu.length(17.3))
        val en = UnitFormatter(LengthUnit.INCH, java.util.Locale.US)
        assertEquals("1.000 in", en.length(25.4))
    }

    @Test
    fun csvExport() {
        val c = Vec2(0.0, 0.0)
        val raw = listOf(RawObject(outline = Synthetic.circle(c, 20.0), holes = emptyList()))
        val r = MeasurementCore.recompute(
            MeasurementResult(ctx, raw, emptyList(), 0, ImageFrame(1, 1, 1.0, 0.0, 0.0), emptyList(), emptyList(), 0L)
        )
        val csv = CsvExporter.export(listOf(ExportItem("Washer, small", 0L, r)))
        assertTrue(csv.lines()[1].startsWith("\"Washer, small\""))
        assertTrue(csv.contains("diameter,20.0"))
    }
}
