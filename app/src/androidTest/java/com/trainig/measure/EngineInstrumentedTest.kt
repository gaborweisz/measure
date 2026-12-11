package com.trainig.measure

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.trainig.measure.core.References
import com.trainig.measure.core.model.DimensionKind
import com.trainig.measure.core.model.ReferenceKind
import com.trainig.measure.core.model.ShapeType
import com.trainig.measure.vision.EngineInput
import com.trainig.measure.vision.EngineOutcome
import com.trainig.measure.vision.MeasurementEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.BeforeClass
import org.junit.Test
import org.junit.runner.RunWith
import org.opencv.android.OpenCVLoader
import java.io.ByteArrayOutputStream

/**
 * Runs the full on-device pipeline on synthetic photos with known geometry: a sheet of
 * paper, an ID-1 card and a test object, drawn in plane millimetres and then projected
 * with a perspective tilt (as from a slightly tilted phone).
 */
@RunWith(AndroidJUnit4::class)
class EngineInstrumentedTest {

    companion object {
        private const val PX_PER_MM = 12f
        private const val PLANE_W_MM = 260f
        private const val PLANE_H_MM = 195f

        @BeforeClass
        @JvmStatic
        fun init() {
            assertTrue(OpenCVLoader.initLocal())
        }
    }

    /** Renders the plane top-down, then warps it with a keystone to mimic a few degrees of tilt. */
    private fun photo(keystone: Boolean = true, drawObject: (Canvas, Paint) -> Unit): ByteArray {
        val w = (PLANE_W_MM * PX_PER_MM).toInt()
        val h = (PLANE_H_MM * PX_PER_MM).toInt()
        val plane = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(plane)
        c.drawColor(Color.rgb(238, 238, 234))
        c.save()
        c.scale(PX_PER_MM, PX_PER_MM)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        // Card at (25, 60) mm, with some print on it.
        p.color = Color.rgb(26, 61, 124)
        c.drawRoundRect(RectF(25f, 60f, 25f + 85.6f, 60f + 53.98f), 3.18f, 3.18f, p)
        p.color = Color.rgb(212, 175, 55)
        c.drawRoundRect(RectF(35f, 80f, 47f, 89f), 1.5f, 1.5f, p)
        p.color = Color.rgb(200, 210, 230)
        c.drawRect(RectF(35f, 100f, 95f, 104f), p)
        drawObject(c, p)
        c.restore()

        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val oc = Canvas(out)
        oc.drawColor(Color.rgb(90, 90, 90))
        val m = Matrix()
        val src = floatArrayOf(0f, 0f, w.toFloat(), 0f, w.toFloat(), h.toFloat(), 0f, h.toFloat())
        val dst = if (keystone) floatArrayOf(60f, 40f, w - 30f, 0f, w - 0f, h - 20f, 20f, h - 60f) else src.copyOf()
        m.setPolyToPoly(src, 0, dst, 0, 4)
        oc.drawBitmap(plane, m, Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG))
        plane.recycle()
        val bos = ByteArrayOutputStream()
        out.compress(Bitmap.CompressFormat.JPEG, 95, bos)
        out.recycle()
        return bos.toByteArray()
    }

    private fun run(jpeg: ByteArray, ring: Boolean = false, outlineOnly: Boolean = false): EngineOutcome.Success {
        val t0 = System.currentTimeMillis()
        val outcome = MeasurementEngine().analyze(
            EngineInput(jpeg = jpeg, rotationDegrees = 0, intrinsics = null, reference = ReferenceKind.CARD, objectHeightMm = 0.0, ringSizing = ring, outlineOnly = outlineOnly)
        )
        Log.i("EngineTest", "analysis took ${System.currentTimeMillis() - t0} ms: $outcome")
        if (outcome !is EngineOutcome.Success) fail("Engine failed: $outcome")
        return outcome as EngineOutcome.Success
    }

    @Test
    fun squarePlateWithRoundHole() {
        val bg = Color.rgb(238, 238, 234)
        val jpeg = photo { c, p ->
            c.save()
            c.rotate(12f, 190f, 100f)
            p.color = Color.rgb(48, 48, 48)
            c.drawRect(RectF(170f, 80f, 210f, 120f), p)
            p.color = bg
            c.drawCircle(190f, 100f, 6.2f, p)
            c.restore()
        }
        val obj = run(jpeg).result.current!!
        val a = obj.outline
        Log.i("EngineTest", "outline ${a.type} ${a.dims}; holes ${obj.shapes.drop(1).map { it.type to it.dims }}; pos ${obj.positions}")
        assertEquals(ShapeType.SQUARE, a.type)
        assertEquals(40.0, a.dims.first { it.kind == DimensionKind.WIDTH }.value, 0.15)
        assertEquals(40.0, a.dims.first { it.kind == DimensionKind.HEIGHT }.value, 0.15)
        val b = obj.shapes[1]
        assertEquals(ShapeType.CIRCLE, b.type)
        assertEquals(12.4, b.dims.first { it.kind == DimensionKind.DIAMETER }.value, 0.15)
        val pos = obj.positions.single()
        assertEquals(13.8, pos.narrowestWall.value, 0.15)
        assertTrue("hole should be centred within 0.15 mm", kotlin.math.hypot(pos.dx.value, pos.dy.value) < 0.15)
        assertTrue(b.dims.first().uncertainty < 0.25)
    }

    @Test
    fun ringSize() {
        val bg = Color.rgb(238, 238, 234)
        val jpeg = photo { c, p ->
            p.color = Color.rgb(60, 55, 50)
            c.drawCircle(185f, 90f, 21.3f / 2, p)
            p.color = bg
            c.drawCircle(185f, 90f, 17.3f / 2, p)
        }
        val obj = run(jpeg, ring = true).result.current!!
        val ring = obj.ring!!
        Log.i("EngineTest", "ring $ring")
        assertEquals(17.3, ring.innerDiameter.value, 0.15)
        assertEquals(21.3, ring.outerDiameter!!.value, 0.15)
        assertTrue(7.0 in ring.us)
    }

    @Test
    fun hexagonAndSlot() {
        val bg = Color.rgb(238, 238, 234)
        val jpeg = photo { c, p ->
            // Hexagon nut-like plate, 30 mm across flats, with a 14 × 5 mm slot.
            val path = android.graphics.Path()
            val r = 15f / kotlin.math.cos(Math.PI / 6).toFloat()
            for (i in 0 until 6) {
                val t = Math.toRadians(60.0 * i + 10).toFloat()
                val x = 185f + r * kotlin.math.cos(t)
                val y = 110f + r * kotlin.math.sin(t)
                if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
            }
            path.close()
            p.color = Color.rgb(40, 40, 40)
            c.drawPath(path, p)
            p.color = bg
            c.drawRoundRect(RectF(178f, 107.5f, 192f, 112.5f), 2.5f, 2.5f, p)
        }
        val obj = run(jpeg).result.current!!
        Log.i("EngineTest", "hex ${obj.outline.type} ${obj.outline.dims}; ${obj.shapes.drop(1).map { it.type to it.dims }}")
        assertEquals(ShapeType.POLYGON, obj.outline.type)
        assertEquals(30.0, obj.outline.dims.first { it.kind == DimensionKind.ACROSS_FLATS }.value, 0.2)
        val slot = obj.shapes[1]
        assertEquals(ShapeType.SLOT, slot.type)
        assertEquals(14.0, slot.dims.first { it.kind == DimensionKind.LENGTH }.value, 0.15)
        assertEquals(5.0, slot.dims.first { it.kind == DimensionKind.WIDTH }.value, 0.15)
    }

    @Test
    fun coinReference() {
        val bg = Color.rgb(238, 238, 234)
        // Hide the card and put a bimetallic €2 (Ø 25.75 mm) at (60, 150) mm. Shot top-down: without a
        // gravity vector the coin path can only remove scale, not perspective.
        val coinAt = floatArrayOf(60f, 150f)
        val jpeg = photo(keystone = false) { c, p ->
            p.color = bg
            c.drawRect(RectF(20f, 55f, 115f, 120f), p)
            p.color = Color.rgb(205, 172, 70)
            c.drawCircle(coinAt[0], coinAt[1], 25.75f / 2, p)
            p.color = Color.rgb(175, 175, 172)
            c.drawCircle(coinAt[0], coinAt[1], 18.5f / 2, p)
            p.color = Color.rgb(48, 48, 48)
            c.drawRect(RectF(160f, 80f, 190f, 110f), p)
        }
        // Tap position on the coin centre (no keystone).
        val w = PLANE_W_MM * PX_PER_MM
        val h = PLANE_H_MM * PX_PER_MM
        val m = Matrix()
        m.setPolyToPoly(
            floatArrayOf(0f, 0f, w, 0f, w, h, 0f, h), 0,
            floatArrayOf(0f, 0f, w, 0f, w, h, 0f, h), 0, 4,
        )
        val pt = floatArrayOf(coinAt[0] * PX_PER_MM, coinAt[1] * PX_PER_MM)
        m.mapPoints(pt)
        val outcome = MeasurementEngine().analyze(
            EngineInput(
                jpeg = jpeg, rotationDegrees = 0, intrinsics = null, reference = ReferenceKind.COIN,
                coinId = "eur_2", currency = com.trainig.measure.core.Currency.EUR,
                coinTap = com.trainig.measure.core.geom.Vec2((pt[0] / w).toDouble(), (pt[1] / h).toDouble()),
                objectHeightMm = 0.0,
            )
        )
        if (outcome !is EngineOutcome.Success) fail("Engine failed: $outcome")
        val r = (outcome as EngineOutcome.Success).result
        val a = r.current!!.outline
        Log.i("EngineTest", "coin ref ${r.context.reference}; outline ${a.type} ${a.dims}")
        assertEquals(ShapeType.SQUARE, a.type)
        assertEquals(30.0, a.dims.first { it.kind == DimensionKind.WIDTH }.value, 0.5)
    }

    @Test
    fun multipleObjectsShowOnlySelected() {
        val jpeg = photo { c, p ->
            p.color = Color.rgb(48, 48, 48)
            c.drawRect(RectF(150f, 40f, 200f, 70f), p) // 50 × 30, largest
            c.drawCircle(180f, 130f, 10f, p) // Ø 20
            c.drawRect(RectF(60f, 140f, 75f, 155f), p) // 15 × 15
        }
        val r = run(jpeg).result
        Log.i("EngineTest", "objects ${r.objects.map { it.outline.type to it.outline.dims.first().value }}")
        assertEquals(3, r.objects.size)
        assertTrue(com.trainig.measure.core.model.QualityIssue.MULTIPLE_OBJECTS in r.issues)
        assertEquals(listOf(0), r.visibleObjects)
        assertEquals(ShapeType.RECTANGLE, r.objects[0].outline.type)
        val r2 = com.trainig.measure.core.MeasurementCore.selectObject(r, 1)
        assertEquals(listOf(0, 1), r2.visibleObjects)
        assertEquals(20.0, r2.current!!.outline.dims.first { it.kind == DimensionKind.DIAMETER }.value, 0.15)
    }

    @Test
    fun shinyPlateKeepsOnlyOutlineAndRealHole() {
        val bg = Color.rgb(238, 238, 234)
        val plate = Color.rgb(48, 48, 48)
        val jpeg = photo { c, p ->
            p.color = plate
            c.drawRect(RectF(150f, 40f, 200f, 70f), p)
            // 1. Clipped specular highlight with a soft falloff.
            p.shader = android.graphics.RadialGradient(165f, 55f, 6f, Color.WHITE, plate, android.graphics.Shader.TileMode.CLAMP)
            c.drawCircle(165f, 55f, 6f, p)
            // 2. Paper-bright reflection with a soft border (not clipped).
            p.shader = android.graphics.RadialGradient(185f, 48f, 4f, intArrayOf(bg, bg, plate), floatArrayOf(0f, 0.4f, 1f), android.graphics.Shader.TileMode.CLAMP)
            c.drawCircle(185f, 48f, 4f, p)
            p.shader = null
            // 3. Saturated glare along the bottom edge (would bite a notch into the outline).
            p.color = Color.WHITE
            c.drawRect(RectF(155f, 68.5f, 175f, 70f), p)
            // 4. A real Ø 6 mm hole showing the paper.
            p.color = bg
            c.drawCircle(190f, 62f, 3f, p)
        }
        val r = run(jpeg).result
        val obj = r.current!!
        Log.i("EngineTest", "shiny: objects=${r.objects.size} outline ${obj.outline.type} ${obj.outline.dims}; holes ${obj.shapes.drop(1).map { it.type to it.dims }}; ignored=${r.raw[0].ignoredHoles.size}; issues=${obj.issues}")
        assertEquals(1, r.objects.size)
        assertEquals(ShapeType.RECTANGLE, obj.outline.type)
        assertEquals(50.0, obj.outline.dims.first { it.kind == DimensionKind.WIDTH }.value, 0.15)
        assertEquals(30.0, obj.outline.dims.first { it.kind == DimensionKind.HEIGHT }.value, 0.15)
        val holes = obj.shapes.drop(1)
        assertEquals(1, holes.size)
        assertEquals(ShapeType.CIRCLE, holes[0].type)
        assertEquals(6.0, holes[0].dims.first { it.kind == DimensionKind.DIAMETER }.value, 0.15)
        assertTrue(r.raw[0].ignoredHoles.isNotEmpty())
        assertTrue(com.trainig.measure.core.model.QualityIssue.REFLECTIONS_IGNORED in obj.issues)
    }

    @Test
    fun outlineOnlyIgnoresEverythingInside() {
        val bg = Color.rgb(238, 238, 234)
        val plate = Color.rgb(48, 48, 48)
        val jpeg = photo { c, p ->
            p.color = plate
            c.drawRect(RectF(150f, 40f, 200f, 70f), p)
            // Glare, printed text-like marks, a crack and a real hole: all inside the outline.
            p.shader = android.graphics.RadialGradient(165f, 55f, 6f, Color.WHITE, plate, android.graphics.Shader.TileMode.CLAMP)
            c.drawCircle(165f, 55f, 6f, p)
            p.shader = null
            p.color = Color.WHITE
            c.drawRect(RectF(155f, 68.5f, 175f, 70f), p)
            p.color = bg
            for (i in 0 until 5) c.drawRect(RectF(175f + 3 * i, 45f, 176.5f + 3 * i, 50f), p)
            c.drawRect(RectF(160f, 63f, 180f, 63.6f), p)
            c.drawCircle(190f, 62f, 3f, p)
        }
        val r = run(jpeg, outlineOnly = true).result
        val obj = r.current!!
        assertEquals(1, r.objects.size)
        assertEquals(1, obj.shapes.size)
        assertEquals(ShapeType.RECTANGLE, obj.outline.type)
        assertEquals(50.0, obj.outline.dims.first { it.kind == DimensionKind.WIDTH }.value, 0.15)
        assertEquals(30.0, obj.outline.dims.first { it.kind == DimensionKind.HEIGHT }.value, 0.15)
    }

    @Test
    fun missingCardIsRejected() {
        val jpeg = photo { c, p ->
            // Cover the card: draw paper over it.
            p.color = Color.rgb(238, 238, 234)
            c.drawRect(RectF(20f, 55f, 115f, 120f), p)
            p.color = Color.DKGRAY
            c.drawCircle(185f, 90f, 10f, p)
        }
        val outcome = MeasurementEngine().analyze(EngineInput(jpeg, 0, null, ReferenceKind.CARD))
        assertTrue(outcome is EngineOutcome.Failure)
        assertEquals(References.CARD_WIDTH_MM, 85.60, 0.0)
    }
}
