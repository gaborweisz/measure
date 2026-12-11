package com.trainig.measure.core.model

import com.trainig.measure.core.geom.Vec2
import kotlinx.serialization.Serializable

@Serializable
enum class ReferenceKind { CARD, COIN }

@Serializable
enum class ShapeType { CIRCLE, ELLIPSE, RECTANGLE, SQUARE, POLYGON, SLOT, IRREGULAR }

@Serializable
enum class ShapeRole { OUTLINE, HOLE }

@Serializable
enum class DimensionKind {
    DIAMETER, ROUNDNESS, MAJOR_AXIS, MINOR_AXIS, WIDTH, HEIGHT, CORNER_RADIUS,
    SIDES, SIDE_LENGTH, ACROSS_FLATS, ACROSS_CORNERS, LENGTH, AREA, PERIMETER;

    /** Dimensions that are lengths (formatted with a length unit). */
    val isLength: Boolean get() = this != SIDES && this != AREA

    /** Dimensions that drive the low-confidence decision. */
    val isPrimary: Boolean
        get() = this in setOf(DIAMETER, MAJOR_AXIS, MINOR_AXIS, WIDTH, HEIGHT, ACROSS_FLATS, ACROSS_CORNERS, LENGTH)
}

/** A measured value in millimetres (mm² for AREA, a count for SIDES) with a 95 % ± uncertainty. */
@Serializable
data class Dimension(val kind: DimensionKind, val value: Double, val uncertainty: Double = 0.0)

/** Quality problems, mapped to user messages by the app. */
@Serializable
enum class QualityIssue {
    REFERENCE_NOT_FOUND,
    TILTED,
    BLURRY,
    LIGHTING,
    OBJECT_AT_EDGE,
    OBJECT_TOUCHES_REFERENCE,
    MULTIPLE_OBJECTS,
    LOW_CONTRAST,
    LOW_CONFIDENCE,
    NO_OBJECT,
    RING_NOT_ROUND,
    REFLECTIONS_IGNORED,
}

@Serializable
data class ReferenceInfo(
    val kind: ReferenceKind,
    /** Coin id from [References.coins] when kind == COIN. */
    val coinId: String? = null,
    /** Size of the reference used for scaling (card width or coin diameter), mm. */
    val sizeMm: Double,
    /** Coin the app suggested from size and colour, if any. */
    val suggestedCoinId: String? = null,
)

/** Correction for the object's top edge sitting above the reference plane. */
@Serializable
data class HeightCorrection(
    val objectHeightMm: Double,
    val cameraDistanceMm: Double,
    /** Point on the plane directly below the camera, mm. */
    val nadir: Vec2,
    val heightSigmaMm: Double = 0.5,
    /**
     * Height of the plane the scale was taken on (the card's top face, 0.76 mm for an
     * ID-1 card). Objects are corrected relative to it, not to the surface.
     */
    val referenceHeightMm: Double = 0.0,
) {
    val factor: Double get() = (cameraDistanceMm - (objectHeightMm - referenceHeightMm)) / cameraDistanceMm
}

/** Everything needed to (re)compute measurements from raw contours. */
@Serializable
data class MeasureContext(
    val reference: ReferenceInfo,
    /** 1σ relative scale error from the reference fit. */
    val scaleRelSigma: Double,
    /** 1σ edge localisation error, mm. */
    val edgeSigmaMm: Double,
    val heightCorrection: HeightCorrection? = null,
    val fitToleranceMm: Double = 0.1,
    val alignToCard: Boolean = false,
    val ringSizing: Boolean = false,
)

/** Raw, uncorrected contours of one object in plane millimetres, plus user edits. */
@Serializable
data class RawObject(
    val outline: List<Vec2>,
    val holes: List<List<Vec2>>,
    val overrides: Map<String, ShapeType> = emptyMap(),
    val hidden: Set<String> = emptySet(),
    /** Openings judged to be reflections on a shiny surface; not measured unless restored. */
    val ignoredHoles: List<List<Vec2>> = emptyList(),
)

/** Fitted model of one closed edge. Geometry fields are used for drawing. */
@Serializable
data class ShapeFit(
    val type: ShapeType,
    val center: Vec2,
    val angle: Double,
    val rms: Double,
    val dims: List<Dimension>,
    val radius: Double = 0.0,
    val a: Double = 0.0,
    val b: Double = 0.0,
    val width: Double = 0.0,
    val height: Double = 0.0,
    val cornerRadius: Double = 0.0,
    val sides: Int = 0,
    val vertices: List<Vec2> = emptyList(),
)

@Serializable
data class Shape(
    val label: String,
    val role: ShapeRole,
    val contour: List<Vec2>,
    val fit: ShapeFit,
    val hidden: Boolean = false,
    val typeOverridden: Boolean = false,
) {
    val type: ShapeType get() = fit.type
    val dims: List<Dimension> get() = fit.dims
}

@Serializable
data class HolePosition(
    val label: String,
    /** Centre offset along the outline's own x / y axes, mm. */
    val dx: Dimension,
    val dy: Dimension,
    /** For rectangular outlines: distance from hole centre to the −x, +x, −y, +y edges. */
    val edgeDistances: List<Dimension> = emptyList(),
    val narrowestWall: Dimension,
    val centred: Boolean,
)

@Serializable
data class CenterDistance(val from: String, val to: String, val distance: Dimension)

@Serializable
data class RingSizes(
    val innerDiameter: Dimension,
    val outerDiameter: Dimension?,
    val bandWidth: Dimension?,
    val circumferenceMm: Double,
    val eu: Double,
    val us: List<Double>,
    val uk: List<String>,
)

@Serializable
data class MeasuredObject(
    val shapes: List<Shape>,
    val overallWidth: Dimension,
    val overallHeight: Dimension,
    val overallCenter: Vec2,
    val overallAngle: Double,
    /** Frame used for hole positions (outline centre and axis). */
    val frameCenter: Vec2,
    val frameAngle: Double,
    val positions: List<HolePosition>,
    val centerDistances: List<CenterDistance>,
    val ring: RingSizes?,
    val lowConfidence: Boolean,
    val issues: List<QualityIssue>,
) {
    val outline: Shape get() = shapes.first()
}

/** Where the stored (rectified, privacy-blurred) photo sits in plane millimetres. */
@Serializable
data class ImageFrame(
    val widthPx: Int,
    val heightPx: Int,
    val pxPerMm: Double,
    val originXMm: Double,
    val originYMm: Double,
) {
    fun toPx(p: Vec2) = Vec2((p.x - originXMm) * pxPerMm, (p.y - originYMm) * pxPerMm)
    fun toMm(px: Vec2) = Vec2(px.x / pxPerMm + originXMm, px.y / pxPerMm + originYMm)
}

@Serializable
data class MeasurementResult(
    val context: MeasureContext,
    val raw: List<RawObject>,
    val objects: List<MeasuredObject>,
    val selected: Int,
    val image: ImageFrame,
    /** Reference outline in plane mm (card rectangle or coin circle polygon) for drawing. */
    val referenceOutline: List<Vec2>,
    val issues: List<QualityIssue>,
    val createdAt: Long,
    /**
     * Objects whose measurements are shown (indices into [objects]). Empty means only the
     * [selected] (active) object. The active object is the one edits apply to.
     */
    val visible: Set<Int> = emptySet(),
) {
    val current: MeasuredObject? get() = objects.getOrNull(selected)

    /** Indices of shown objects, in order; always contains [selected]. */
    val visibleObjects: List<Int>
        get() = (visible + selected).filter { it in objects.indices }.sorted()

    fun isVisible(index: Int) = index in visibleObjects
}
