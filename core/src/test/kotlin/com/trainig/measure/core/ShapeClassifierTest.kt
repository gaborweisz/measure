package com.trainig.measure.core

import com.trainig.measure.core.geom.Vec2
import com.trainig.measure.core.model.DimensionKind
import com.trainig.measure.core.model.ShapeType
import org.junit.Assert.assertEquals
import org.junit.Test

class ShapeClassifierTest {

    private fun dim(fit: com.trainig.measure.core.model.ShapeFit, k: DimensionKind) = fit.dims.first { it.kind == k }.value

    @Test
    fun circle() {
        val fit = ShapeClassifier.classify(Synthetic.circle(Vec2(10.0, 5.0), 12.4))
        assertEquals(ShapeType.CIRCLE, fit.type)
        assertEquals(12.4, dim(fit, DimensionKind.DIAMETER), 0.01)
        assertEquals(10.0, fit.center.x, 0.01)
    }

    @Test
    fun ellipse() {
        val fit = ShapeClassifier.classify(Synthetic.ellipse(Vec2(0.0, 0.0), 30.0, 18.0, 0.4))
        assertEquals(ShapeType.ELLIPSE, fit.type)
        assertEquals(30.0, dim(fit, DimensionKind.MAJOR_AXIS), 0.02)
        assertEquals(18.0, dim(fit, DimensionKind.MINOR_AXIS), 0.02)
    }

    @Test
    fun squareWithRoundedCorners() {
        val fit = ShapeClassifier.classify(Synthetic.roundedRect(Vec2(3.0, 4.0), 40.0, 40.0, 2.0, 0.3))
        assertEquals(ShapeType.SQUARE, fit.type)
        assertEquals(40.0, dim(fit, DimensionKind.WIDTH), 0.02)
        assertEquals(40.0, dim(fit, DimensionKind.HEIGHT), 0.02)
        assertEquals(2.0, dim(fit, DimensionKind.CORNER_RADIUS), 0.15)
    }

    @Test
    fun rectangleSharpCorners() {
        val fit = ShapeClassifier.classify(Synthetic.roundedRect(Vec2(0.0, 0.0), 60.0, 25.0, 0.0, -0.7))
        assertEquals(ShapeType.RECTANGLE, fit.type)
        assertEquals(60.0, dim(fit, DimensionKind.WIDTH), 0.02)
        assertEquals(25.0, dim(fit, DimensionKind.HEIGHT), 0.02)
    }

    @Test
    fun slot() {
        val fit = ShapeClassifier.classify(Synthetic.slot(Vec2(0.0, 0.0), 20.0, 6.0, 0.2))
        assertEquals(ShapeType.SLOT, fit.type)
        assertEquals(20.0, dim(fit, DimensionKind.LENGTH), 0.03)
        assertEquals(6.0, dim(fit, DimensionKind.WIDTH), 0.03)
    }

    @Test
    fun hexagon() {
        val fit = ShapeClassifier.classify(Synthetic.regularPolygon(Vec2(0.0, 0.0), 17.0, 6, 0.1))
        assertEquals(ShapeType.POLYGON, fit.type)
        assertEquals(6.0, dim(fit, DimensionKind.SIDES), 0.0)
        assertEquals(17.0, dim(fit, DimensionKind.ACROSS_FLATS), 0.03)
        assertEquals(17.0 / kotlin.math.cos(Math.PI / 6), dim(fit, DimensionKind.ACROSS_CORNERS), 0.05)
    }

    @Test
    fun forcedCircleOnEllipse() {
        val fit = ShapeClassifier.classify(Synthetic.ellipse(Vec2(0.0, 0.0), 20.0, 18.0, 0.0), forced = ShapeType.CIRCLE)
        assertEquals(ShapeType.CIRCLE, fit.type)
    }

    @Test
    fun irregularFallback() {
        // An L-shape is none of the models.
        val pts = Synthetic.roundedRect(Vec2(0.0, 0.0), 30.0, 10.0, 0.0, 0.0).filter { !(it.x > 5 && it.y > 0) } +
            listOf(Vec2(5.0, 15.0))
        val fit = ShapeClassifier.classify(pts)
        assertEquals(ShapeType.IRREGULAR, fit.type)
    }
}
