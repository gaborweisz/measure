package com.trainig.measure

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.IntSize
import com.trainig.measure.ui.result.ZoomState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ZoomStateTest {

    private fun state() = ZoomState().also { it.setSizeForTest(IntSize(1000, 800)) }

    @Test
    fun zoomKeepsPointUnderFingersFixed() {
        val z = state()
        z.transform(Offset(300f, 200f), 2f)
        assertEquals(2f, z.zoom, 1e-6f)
        // Content point at (300, 200) before zoom must still be at (300, 200): offset = p − 2p.
        assertEquals(-300f, z.offset.x, 1e-3f)
        assertEquals(-200f, z.offset.y, 1e-3f)
    }

    @Test
    fun panIsClampedToImage() {
        val z = state()
        z.transform(Offset(0f, 0f), 2f)
        z.pan(Offset(-5000f, -5000f))
        assertEquals(-1000f, z.offset.x, 1e-3f)
        assertEquals(-800f, z.offset.y, 1e-3f)
        z.pan(Offset(9000f, 9000f))
        assertEquals(Offset.Zero, z.offset)
    }

    @Test
    fun zoomIsBoundedAndDoubleTapToggles() {
        val z = state()
        z.transform(Offset(500f, 400f), 100f)
        assertEquals(8f, z.zoom, 1e-6f)
        z.transform(Offset(500f, 400f), 0.001f)
        assertEquals(1f, z.zoom, 1e-6f)
        z.toggleAt(Offset(500f, 400f))
        assertTrue(z.zoomed)
        z.toggleAt(Offset(500f, 400f))
        assertFalse(z.zoomed)
        assertEquals(Offset.Zero, z.offset)
    }
}
