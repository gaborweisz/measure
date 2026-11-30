package com.trainig.measure.core

import com.trainig.measure.core.model.MeasureContext
import com.trainig.measure.core.model.ReferenceKind
import kotlin.math.sqrt

/**
 * Uncertainty model. All returned values are expanded uncertainties (k = 2, ≈95 %).
 *
 * Contributions:
 * - scale: relative error of the reference fit (card edge lines / coin rim), plus the
 *   height-above-plane correction for the outer outline;
 * - edge: localisation error of each of the two edges a length spans, made of the
 *   context's systematic edge error and the shape fit's random residual.
 *
 * The coefficients are a first model; they are meant to be calibrated against the
 * caliper-measured reference set (see spec, Testing).
 */
object Uncertainty {

    private fun relSigma(ctx: MeasureContext, outline: Boolean): Double {
        val base = ctx.scaleRelSigma
        val h = ctx.heightCorrection
        val hRel = if (outline && h != null) h.heightSigmaMm / h.cameraDistanceMm else 0.0
        return sqrt(base * base + hRel * hRel)
    }

    /** 1σ edge location error for a shape fitted with residual [fitRms] over [n] points. */
    fun edgeSigma(ctx: MeasureContext, fitRms: Double, n: Int): Double {
        val effective = maxOf(1.0, n / 10.0)
        return sqrt(ctx.edgeSigmaMm * ctx.edgeSigmaMm + fitRms * fitRms / effective)
    }

    /** A length measured across two edges (diameter, width, wall thickness…). */
    fun length(value: Double, ctx: MeasureContext, edgeSigma: Double, outline: Boolean): Double {
        val s = relSigma(ctx, outline) * value
        return 2 * sqrt(s * s + 2 * edgeSigma * edgeSigma)
    }

    /** A position (centre offset, centre distance) — edge noise largely averages out. */
    fun position(value: Double, ctx: MeasureContext, edgeSigma: Double): Double {
        val s = ctx.scaleRelSigma * value
        return 2 * sqrt(s * s + edgeSigma * edgeSigma)
    }

    fun area(area: Double, perimeter: Double, ctx: MeasureContext, edgeSigma: Double, outline: Boolean): Double {
        val s = 2 * relSigma(ctx, outline) * area
        val e = perimeter * edgeSigma
        return 2 * sqrt(s * s + e * e)
    }

    /** Accuracy target from the spec for a dimension of size [value]. */
    fun target(value: Double, reference: ReferenceKind): Double = when (reference) {
        ReferenceKind.CARD -> if (value <= 25.0) 0.25 else maxOf(0.4, 0.005 * value)
        ReferenceKind.COIN -> maxOf(0.5, 0.01 * value)
    }
}
