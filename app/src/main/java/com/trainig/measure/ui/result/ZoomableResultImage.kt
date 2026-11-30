package com.trainig.measure.ui.result

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.trainig.measure.R
import com.trainig.measure.core.UnitFormatter
import com.trainig.measure.core.geom.Vec2
import com.trainig.measure.data.SessionMeasurement
import com.trainig.measure.ui.AnnotationRenderer
import com.trainig.measure.ui.Labels
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.min

internal const val HANDLES = 24
private const val MAX_ZOOM = 8f
private const val DOUBLE_TAP_ZOOM = 2.5f

/** Zoom (≥ 1) and pan offset of the annotated photo, in view pixels. */
@Stable
class ZoomState {
    var zoom by mutableFloatStateOf(1f)
        private set
    var offset by mutableStateOf(Offset.Zero)
        private set
    private var size = IntSize.Zero

    val zoomed: Boolean get() = zoom > 1.01f

    internal fun setSize(s: IntSize) {
        size = s
        offset = clamp(offset, zoom)
    }

    @androidx.annotation.VisibleForTesting
    fun setSizeForTest(s: IntSize) = setSize(s)

    /** Zooms by [factor] keeping the content under [centroid] fixed, then pans by [pan]. */
    fun transform(centroid: Offset, factor: Float, pan: Offset = Offset.Zero) {
        val z = (zoom * factor).coerceIn(1f, MAX_ZOOM)
        val k = z / zoom
        val o = centroid - (centroid - offset) * k + pan
        zoom = z
        offset = clamp(o, z)
    }

    fun pan(delta: Offset) {
        offset = clamp(offset + delta, zoom)
    }

    fun toggleAt(p: Offset) = if (zoomed) reset() else transform(p, DOUBLE_TAP_ZOOM / zoom)

    fun reset() {
        zoom = 1f
        offset = Offset.Zero
    }

    private fun clamp(o: Offset, z: Float): Offset {
        val minX = size.width - size.width * z
        val minY = size.height - size.height * z
        return Offset(o.x.coerceIn(minX, 0f), o.y.coerceIn(minY, 0f))
    }
}

/** Moves contour points near handle [idx] by [delta], with a smooth Gaussian falloff along the contour. */
internal fun deform(c: List<Vec2>, idx: Int, delta: Vec2): List<Vec2> {
    val n = c.size
    val sigma = n / HANDLES.toDouble() * 0.6
    return c.mapIndexed { j, p ->
        var d = abs(j - idx)
        d = min(d, n - d)
        val w = exp(-(d / sigma) * (d / sigma))
        if (w < 1e-3) p else p + delta * w
    }
}

/**
 * The rectified photo with shapes and dimension lines. Pinch to zoom, drag to pan when
 * zoomed, double-tap to zoom in / reset, tap to select a shape or object. While an edge is
 * being adjusted, a one-finger drag that starts on a handle moves the handle instead.
 * [modifier] must give the composable a size with the image's aspect ratio.
 */
@Composable
fun ZoomableResultImage(
    sm: SessionMeasurement,
    fmt: UnitFormatter,
    selectedLabel: String?,
    edit: EditState?,
    zoom: ZoomState,
    onTap: (Vec2) -> Unit,
    onContour: (List<Vec2>) -> Unit,
    modifier: Modifier = Modifier,
) {
    val img = remember(sm.image) { sm.image.asImageBitmap() }
    val density = LocalDensity.current
    val renderer = remember(density.density) { AnnotationRenderer(density.density) }
    var box by remember { mutableStateOf(IntSize.Zero) }
    val baseScale = if (img.width > 0) box.width / img.width.toFloat() else 1f
    val result = sm.result
    // Mapping reads zoom state, so it is recomputed on every change.
    val mapping = AnnotationRenderer.Mapping(result, baseScale * zoom.zoom, zoom.offset.x, zoom.offset.y)
    val currentMapping by rememberUpdatedState(mapping)
    val editShapeContour = edit?.let { e -> result.current?.shapes?.firstOrNull { it.label == e.label }?.contour }
    val currentEditContour by rememberUpdatedState(editShapeContour)
    val currentOnTap by rememberUpdatedState(onTap)
    val currentOnContour by rememberUpdatedState(onContour)
    var working by remember { mutableStateOf<List<Vec2>?>(null) }
    var activeHandle by remember { mutableIntStateOf(-1) }

    val context = LocalContext.current
    val summary = result.visibleObjects.mapNotNull { result.objects.getOrNull(it) }
        .joinToString("\n") { Labels.summary(context, it, fmt) }
    val desc = stringResource(R.string.cd_annotated_photo, summary)
    val handleColor = MaterialTheme.colorScheme.primary
    val editing = edit != null

    Canvas(
        modifier
            .clipToBounds()
            .onSizeChanged { box = it; zoom.setSize(it) }
            .semantics { contentDescription = desc }
            // Pinch zoom, pan, and handle drags.
            .pointerInput(editing) {
                val grab = 32.dp.toPx()
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    var handle = -1
                    var contour: List<Vec2>? = null
                    if (editing) {
                        contour = currentEditContour
                        val c = contour
                        if (c != null && c.isNotEmpty()) {
                            val m = currentMapping
                            val best = (0 until HANDLES).map { k -> k * c.size / HANDLES }.minByOrNull { i ->
                                val (x, y) = m.map(c[i]); hypot(x - down.position.x, y - down.position.y)
                            }
                            if (best != null) {
                                val (x, y) = m.map(c[best])
                                if (hypot(x - down.position.x, y - down.position.y) < grab) handle = best
                            }
                        }
                    }
                    if (handle >= 0) { activeHandle = handle; working = contour }
                    do {
                        val event = awaitPointerEvent()
                        val pressed = event.changes.filter { it.pressed }
                        if (pressed.size >= 2) {
                            // Pinch: zoom about the fingers' centroid and follow their pan.
                            handle = -1
                            activeHandle = -1
                            zoom.transform(event.calculateCentroid(), event.calculateZoom(), event.calculatePan())
                            event.changes.forEach { it.consume() }
                        } else if (pressed.size == 1) {
                            val ch = pressed[0]
                            val d = ch.positionChange()
                            if (d == Offset.Zero) continue
                            val c = working
                            if (handle >= 0 && c != null) {
                                val k = currentMapping.pxPerMm.toDouble()
                                val next = deform(c, handle, Vec2(d.x / k, d.y / k))
                                working = next
                                currentOnContour(next)
                                ch.consume()
                            } else if (zoom.zoomed) {
                                zoom.pan(d)
                                ch.consume()
                            }
                        }
                    } while (event.changes.any { it.pressed })
                    activeHandle = -1
                }
            }
            .pointerInput(Unit) {
                detectTapGestures(
                    onDoubleTap = { p -> zoom.toggleAt(p) },
                    onTap = { p -> currentOnTap(currentMapping.unmap(p.x, p.y)) },
                )
            }
    ) {
        drawImage(
            img,
            dstOffset = IntOffset(zoom.offset.x.toInt(), zoom.offset.y.toInt()),
            dstSize = IntSize((size.width * zoom.zoom).toInt(), (size.height * zoom.zoom).toInt()),
        )
        drawIntoCanvas { renderer.draw(it.nativeCanvas, mapping, fmt, selectedLabel) }
        if (editing) {
            val c = (if (activeHandle >= 0) working else null) ?: editShapeContour
            if (c != null && c.isNotEmpty()) {
                for (k in 0 until HANDLES) {
                    val i = k * c.size / HANDLES
                    val (x, y) = mapping.map(c[i])
                    drawCircle(Color.White, 9.dp.toPx(), Offset(x, y))
                    drawCircle(handleColor, 9.dp.toPx(), Offset(x, y), style = Stroke(3.dp.toPx()))
                    if (i == activeHandle) drawCircle(handleColor, 5.dp.toPx(), Offset(x, y))
                }
            }
        }
    }
}
