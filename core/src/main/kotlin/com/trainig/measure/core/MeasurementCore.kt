package com.trainig.measure.core

import com.trainig.measure.core.geom.Polygons
import com.trainig.measure.core.geom.Vec2
import com.trainig.measure.core.model.MeasureContext
import com.trainig.measure.core.model.MeasurementResult
import com.trainig.measure.core.model.QualityIssue
import com.trainig.measure.core.model.RawObject
import com.trainig.measure.core.model.ReferenceInfo
import com.trainig.measure.core.model.ShapeType
import kotlinx.serialization.json.Json

/** Pure functions that (re)build a [MeasurementResult] from raw contours and user edits. */
object MeasurementCore {

    val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = false
    }

    fun encode(result: MeasurementResult): String = json.encodeToString(MeasurementResult.serializer(), result)
    fun decode(text: String): MeasurementResult = json.decodeFromString(MeasurementResult.serializer(), text)

    /** Recomputes every object after a change of raw contours or context. */
    fun recompute(result: MeasurementResult, raw: List<RawObject> = result.raw, ctx: MeasureContext = result.context): MeasurementResult {
        val objects = raw.map { ObjectMeasurer.measure(it, ctx) }
        return result.copy(raw = raw, context = ctx, objects = objects)
    }

    fun setShapeType(result: MeasurementResult, label: String, type: ShapeType?): MeasurementResult =
        editRaw(result) { r -> r.copy(overrides = if (type == null) r.overrides - label else r.overrides + (label to type)) }

    fun setHidden(result: MeasurementResult, label: String, hidden: Boolean): MeasurementResult =
        editRaw(result) { r -> r.copy(hidden = if (hidden) r.hidden + label else r.hidden - label) }

    /** "Outline only": hides (or shows again) every hole of the active object. */
    fun setAllHolesHidden(result: MeasurementResult, hidden: Boolean): MeasurementResult =
        editRaw(result) { r ->
            val labels = (1..r.holes.size).map { ObjectMeasurer.label(it) }.toSet()
            r.copy(hidden = if (hidden) r.hidden + labels else emptySet())
        }

    /**
     * Turns the openings that were set aside as reflections back into measured holes
     * (for a real hole the check misjudged). Holes are re-sorted, so labels may change.
     */
    fun restoreIgnoredHoles(result: MeasurementResult): MeasurementResult =
        editRaw(result) { r ->
            if (r.ignoredHoles.isEmpty()) r
            else r.copy(
                holes = (r.holes + r.ignoredHoles).sortedByDescending { Polygons.area(it) },
                ignoredHoles = emptyList(),
                hidden = emptySet(),
                overrides = emptyMap(),
            )
        }

    /**
     * Replaces the raw contour of [label] (in raw, uncorrected plane mm). The outline's
     * displayed contour is height-corrected, so callers pass display coordinates and this
     * function undoes the correction.
     */
    fun replaceContour(result: MeasurementResult, label: String, displayContour: List<Vec2>): MeasurementResult =
        editRaw(result) { r ->
            if (label == ObjectMeasurer.label(0)) {
                val hc = result.context.heightCorrection
                val raw = if (hc == null) displayContour
                else displayContour.map { hc.nadir + (it - hc.nadir) / hc.factor }
                r.copy(outline = raw)
            } else {
                val idx = (0 until r.holes.size).firstOrNull { ObjectMeasurer.label(it + 1) == label } ?: return@editRaw r
                r.copy(holes = r.holes.toMutableList().also { it[idx] = displayContour })
            }
        }

    /** Makes [index] the active object and shows its measurements (others stay as they are). */
    fun selectObject(result: MeasurementResult, index: Int): MeasurementResult {
        if (index !in result.objects.indices) return result
        return result.copy(selected = index, visible = result.visibleObjects.toSet() + index)
    }

    /**
     * Shows or hides an object's measurements. Showing also makes it active. The last
     * shown object cannot be hidden; hiding the active object moves activity to another
     * shown one.
     */
    fun setObjectVisible(result: MeasurementResult, index: Int, visible: Boolean): MeasurementResult {
        if (index !in result.objects.indices) return result
        if (visible) return selectObject(result, index)
        val remaining = result.visibleObjects - index
        if (remaining.isEmpty()) return result
        val active = if (result.selected == index) remaining.first() else result.selected
        return result.copy(selected = active, visible = remaining.toSet())
    }

    fun showAllObjects(result: MeasurementResult): MeasurementResult =
        result.copy(visible = result.objects.indices.toSet())

    /** Rescales everything after the user picks a different coin (scale ∝ coin diameter). */
    fun changeReference(result: MeasurementResult, reference: ReferenceInfo): MeasurementResult {
        val k = reference.sizeMm / result.context.reference.sizeMm
        val scale = { p: Vec2 -> p * k }
        val raw = result.raw.map { r ->
            r.copy(
                outline = r.outline.map(scale),
                holes = r.holes.map { h -> h.map(scale) },
                ignoredHoles = r.ignoredHoles.map { h -> h.map(scale) },
            )
        }
        val hc = result.context.heightCorrection?.let {
            it.copy(cameraDistanceMm = it.cameraDistanceMm * k, nadir = scale(it.nadir))
        }
        val img = result.image.copy(
            pxPerMm = result.image.pxPerMm / k,
            originXMm = result.image.originXMm * k,
            originYMm = result.image.originYMm * k,
        )
        val ctx = result.context.copy(reference = reference, heightCorrection = hc)
        return recompute(result.copy(image = img, referenceOutline = result.referenceOutline.map(scale)), raw, ctx)
    }

    fun setObjectHeight(result: MeasurementResult, heightMm: Double): MeasurementResult {
        val hc = result.context.heightCorrection ?: return result
        return recompute(result, ctx = result.context.copy(heightCorrection = hc.copy(objectHeightMm = heightMm)))
    }

    fun setRingSizing(result: MeasurementResult, on: Boolean) =
        recompute(result, ctx = result.context.copy(ringSizing = on))

    private fun editRaw(result: MeasurementResult, f: (RawObject) -> RawObject): MeasurementResult {
        val idx = result.selected
        if (idx !in result.raw.indices) return result
        val raw = result.raw.toMutableList()
        raw[idx] = f(raw[idx])
        return recompute(result, raw)
    }

    /** Sorts objects (largest first) and holes (largest first) so labels are stable. */
    fun normaliseRaw(objects: List<RawObject>): List<RawObject> =
        objects.map { o -> o.copy(holes = o.holes.sortedByDescending { Polygons.area(it) }) }
            .sortedByDescending { Polygons.area(it.outline) }

    fun issuesFor(result: MeasurementResult): List<QualityIssue> =
        (result.issues + (result.current?.issues ?: emptyList())).distinct()
}
