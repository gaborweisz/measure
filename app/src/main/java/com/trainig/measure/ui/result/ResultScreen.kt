package com.trainig.measure.ui.result

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.ZoomOutMap
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Straighten
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.trainig.measure.R
import com.trainig.measure.core.Currency
import com.trainig.measure.core.LengthUnit
import com.trainig.measure.core.References
import com.trainig.measure.core.UnitFormatter
import com.trainig.measure.core.geom.Vec2
import com.trainig.measure.core.model.Dimension
import com.trainig.measure.core.model.MeasuredObject
import com.trainig.measure.core.model.QualityIssue
import com.trainig.measure.core.model.ReferenceKind
import com.trainig.measure.core.model.RingSizes
import com.trainig.measure.core.model.Shape
import com.trainig.measure.core.model.ShapeType
import com.trainig.measure.data.RingSystem
import com.trainig.measure.data.SessionMeasurement
import com.trainig.measure.ui.AnnotationRenderer
import com.trainig.measure.ui.Labels
import com.trainig.measure.ui.components.WarnAmber
import com.trainig.measure.ui.currentLocale
import com.trainig.measure.ui.rememberFormatter
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.roundToInt


@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ResultScreen(onBack: () -> Unit, onRetake: () -> Unit, vm: ResultViewModel = hiltViewModel()) {
    val current by vm.current.collectAsStateWithLifecycle()
    val settings by vm.settings.collectAsStateWithLifecycle()
    val selected by vm.selected.collectAsStateWithLifecycle()
    val edit by vm.edit.collectAsStateWithLifecycle()
    val sm = current
    if (sm == null) {
        LaunchedEffect(Unit) { onBack() }
        return
    }
    val result = sm.result
    val obj = result.current
    val fmt = rememberFormatter(settings.unit)
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    var showSave by remember { mutableStateOf(false) }
    var unitMenu by remember { mutableStateOf(false) }
    val savedMsg = stringResource(R.string.result_saved)
    val inlineZoom = remember { ZoomState() }
    var fullscreen by remember { mutableStateOf(false) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(sm.name.ifBlank { stringResource(R.string.result_title) }) },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.cd_back)) } },
                actions = {
                    Box {
                        IconButton(onClick = { unitMenu = true }) { Icon(Icons.Filled.Straighten, stringResource(R.string.result_units)) }
                        DropdownMenu(expanded = unitMenu, onDismissRequest = { unitMenu = false }) {
                            LengthUnit.entries.forEach { u ->
                                DropdownMenuItem(text = { Text(stringResource(Labels.unit(u))) }, onClick = { vm.setUnit(u); unitMenu = false })
                            }
                        }
                    }
                },
            )
        },
        bottomBar = {
            Row(
                Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.surfaceContainer)
                    .navigationBarsPadding()
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedButton(onClick = onRetake, modifier = Modifier.weight(1f).heightIn(min = 48.dp)) {
                    Icon(Icons.Filled.CameraAlt, null); Spacer(Modifier.size(6.dp)); Text(stringResource(R.string.result_retake))
                }
                OutlinedButton(
                    onClick = { scope.launch { ShareHelper.share(context, result, sm.image, fmt, sm.name) } },
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                ) {
                    Icon(Icons.Filled.Share, null); Spacer(Modifier.size(6.dp)); Text(stringResource(R.string.result_share))
                }
                Button(onClick = { showSave = true }, modifier = Modifier.weight(1f).heightIn(min = 48.dp)) {
                    Icon(Icons.Filled.Save, null); Spacer(Modifier.size(6.dp)); Text(stringResource(R.string.result_save))
                }
            }
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState(), enabled = edit == null)
                .padding(horizontal = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            val ratio = sm.image.width.toFloat() / sm.image.height.toFloat()
            Box(Modifier.fillMaxWidth().aspectRatio(ratio)) {
                ZoomableResultImage(
                    sm, fmt, selected, edit, inlineZoom,
                    onTap = vm::tapAt, onContour = vm::updateEditedContour,
                    modifier = Modifier.fillMaxSize(),
                )
                Row(Modifier.align(Alignment.TopEnd).padding(4.dp)) {
                    if (inlineZoom.zoomed) {
                        FilledTonalIconButton(onClick = inlineZoom::reset) {
                            Icon(Icons.Filled.ZoomOutMap, stringResource(R.string.cd_reset_zoom))
                        }
                    }
                    FilledTonalIconButton(onClick = { fullscreen = true }) {
                        Icon(Icons.Filled.Fullscreen, stringResource(R.string.cd_fullscreen))
                    }
                }
            }
            Text(stringResource(R.string.result_zoom_hint), style = MaterialTheme.typography.bodySmall)

            val shown = result.visibleObjects
            val issues = (result.issues + shown.flatMap { result.objects[it].issues }).distinct()
            issues.filter { it != QualityIssue.OBJECT_TOUCHES_REFERENCE || QualityIssue.OBJECT_AT_EDGE !in issues }.forEach { issue ->
                Banner(stringResource(Labels.issue(issue, result.context.reference.kind)))
            }

            if (result.objects.size > 1) {
                // Toggle which objects' measurements are shown; tapping an object on the photo also adds it.
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    result.objects.indices.forEach { i ->
                        FilterChip(
                            selected = i in shown,
                            onClick = { vm.setObjectVisible(i, i !in shown) },
                            label = { Text(stringResource(R.string.result_object_n, i + 1)) },
                            modifier = Modifier.heightIn(min = 48.dp),
                        )
                    }
                    if (shown.size < result.objects.size) {
                        AssistChip(
                            onClick = vm::showAllObjects,
                            label = { Text(stringResource(R.string.result_all_objects)) },
                            modifier = Modifier.heightIn(min = 48.dp),
                        )
                    }
                }
            }

            if (obj == null) return@Column

            val editing = edit
            if (editing != null) {
                Text(stringResource(R.string.result_editing_hint), style = MaterialTheme.typography.bodyMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = vm::resetEdit, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.result_reset_edit)) }
                    Button(onClick = vm::finishEdit, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.result_done_editing)) }
                }
            } else {
                val sel = obj.shapes.firstOrNull { it.label == selected }
                val selPrefix = if (result.visibleObjects.size > 1) "${result.selected + 1}" else ""
                if (sel != null) ShapeActions(sel, selPrefix, vm) else Text(stringResource(R.string.result_tap_shape), style = MaterialTheme.typography.bodySmall)

                // Shiny objects: keep just the outer shape, or bring back what was set aside as reflections.
                val holes = obj.shapes.drop(1)
                val ignored = result.raw.getOrNull(result.selected)?.ignoredHoles?.size ?: 0
                if (holes.isNotEmpty() || ignored > 0) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (holes.isNotEmpty()) {
                            val outlineOnly = holes.all { it.hidden }
                            FilterChip(
                                selected = outlineOnly,
                                onClick = { vm.setOutlineOnly(!outlineOnly) },
                                label = { Text(stringResource(R.string.result_outline_only)) },
                                modifier = Modifier.heightIn(min = 48.dp),
                            )
                        }
                        if (ignored > 0) {
                            AssistChip(
                                onClick = vm::restoreReflections,
                                label = { Text(stringResource(R.string.result_restore_reflections, ignored)) },
                                modifier = Modifier.heightIn(min = 48.dp),
                            )
                        }
                    }
                }
            }

            // Measurements of the shown objects only.
            for (i in shown) {
                val o = result.objects[i]
                val active = i == result.selected
                if (result.objects.size > 1) {
                    Text(
                        stringResource(R.string.result_object_n, i + 1),
                        style = MaterialTheme.typography.titleMedium,
                        color = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.padding(top = 6.dp),
                    )
                }
                val prefix = if (shown.size > 1) "${i + 1}" else ""
                Column(Modifier.alpha(if (o.lowConfidence) 0.45f else 1f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    SectionCard(stringResource(R.string.result_overall)) {
                        Text(
                            stringResource(
                                R.string.result_overall_value,
                                "${fmt.length(o.overallWidth.value, o.overallWidth.uncertainty)} ${fmt.plusMinus(o.overallWidth.uncertainty)}",
                                "${fmt.length(o.overallHeight.value, o.overallHeight.uncertainty)} ${fmt.plusMinus(o.overallHeight.uncertainty)}",
                            ),
                            style = MaterialTheme.typography.titleLarge,
                        )
                    }
                    o.shapes.filter { !it.hidden }.forEach { s -> ShapeCard(s, fmt, prefix, active && selected == s.label) { vm.selectShape(i, s.label) } }
                    // Hidden shapes are collapsed into one line instead of a card each.
                    val hiddenCount = o.shapes.count { it.hidden }
                    if (hiddenCount > 0) {
                        TextButton(
                            onClick = { vm.selectObject(i); vm.setOutlineOnly(false) },
                            modifier = Modifier.heightIn(min = 48.dp),
                        ) { Text(stringResource(R.string.result_show_hidden, hiddenCount)) }
                    }
                    if (o.positions.isNotEmpty()) PositionsCard(o, fmt, prefix)
                    o.ring?.let { RingCard(it, fmt, settings.effectiveRingSystem(currentLocale())) }
                }
            }

            SectionCard(stringResource(R.string.ring_title)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.home_ring_switch_desc), modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                    Switch(checked = result.context.ringSizing, onCheckedChange = vm::setRingSizing)
                }
            }
            ReferenceCard(sm, vm)
            result.context.heightCorrection?.let { hc ->
                SectionCard(stringResource(R.string.result_object_height)) {
                    var h by remember(hc.objectHeightMm) { mutableFloatStateOf(hc.objectHeightMm.toFloat()) }
                    Text(fmt.length(h.toDouble()), style = MaterialTheme.typography.titleMedium)
                    Text(stringResource(R.string.result_object_height_desc, UnitFormatter(LengthUnit.CM, currentLocale()).length(hc.cameraDistanceMm)), style = MaterialTheme.typography.bodySmall)
                    Slider(value = h, onValueChange = { h = (it * 2).roundToInt() / 2f }, valueRange = 0f..20f, steps = 39,
                        onValueChangeFinished = { vm.setObjectHeight(h.toDouble()) })
                }
            }
            Spacer(Modifier.size(16.dp))
        }
    }

    if (fullscreen) {
        FullscreenImage(sm, fmt, selected, edit, vm, onClose = { fullscreen = false })
    }

    if (showSave) {
        var name by remember { mutableStateOf(sm.name) }
        AlertDialog(
            onDismissRequest = { showSave = false },
            title = { Text(stringResource(R.string.save_title)) },
            text = { OutlinedTextField(value = name, onValueChange = { name = it }, singleLine = true, label = { Text(stringResource(R.string.save_name_hint)) }) },
            confirmButton = {
                TextButton(onClick = {
                    showSave = false
                    scope.launch { if (vm.save(name.trim()) != null) snackbar.showSnackbar(savedMsg) }
                }) { Text(stringResource(R.string.save)) }
            },
            dismissButton = { TextButton(onClick = { showSave = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

/** Full-screen, zoomable view of the annotated photo; taps select shapes/objects as inline. */
@Composable
private fun FullscreenImage(
    sm: SessionMeasurement,
    fmt: UnitFormatter,
    selected: String?,
    edit: EditState?,
    vm: ResultViewModel,
    onClose: () -> Unit,
) {
    val zoom = remember { ZoomState() }
    Dialog(
        onDismissRequest = onClose,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        Box(Modifier.fillMaxSize().background(Color.Black)) {
            BoxWithConstraints(Modifier.fillMaxSize().systemBarsPadding(), contentAlignment = Alignment.Center) {
                val ratio = sm.image.width.toFloat() / sm.image.height.toFloat()
                val w = if (maxWidth / maxHeight > ratio) maxHeight * ratio else maxWidth
                val h = w / ratio
                ZoomableResultImage(
                    sm, fmt, selected, edit, zoom,
                    onTap = vm::tapAt, onContour = vm::updateEditedContour,
                    modifier = Modifier.size(w, h),
                )
            }
            Row(Modifier.align(Alignment.TopEnd).systemBarsPadding().padding(8.dp)) {
                if (zoom.zoomed) {
                    FilledTonalIconButton(onClick = zoom::reset) { Icon(Icons.Filled.ZoomOutMap, stringResource(R.string.cd_reset_zoom)) }
                }
                FilledTonalIconButton(onClick = onClose) { Icon(Icons.Filled.Close, stringResource(R.string.close)) }
            }
            if (edit != null) {
                Button(
                    onClick = vm::finishEdit,
                    modifier = Modifier.align(Alignment.BottomCenter).systemBarsPadding().padding(16.dp).heightIn(min = 48.dp),
                ) { Text(stringResource(R.string.result_done_editing)) }
            }
        }
    }
}

@Composable
private fun Banner(text: String) {
    Row(
        Modifier
            .fillMaxWidth()
            .background(WarnAmber.copy(alpha = 0.18f), RoundedCornerShape(12.dp))
            .padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Filled.Warning, contentDescription = null, tint = WarnAmber)
        Spacer(Modifier.size(8.dp))
        Text(text, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun SectionCard(title: String, content: @Composable () -> Unit) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
            content()
        }
    }
}

@Composable
private fun DimRow(name: String, value: String) {
    Row(Modifier.fillMaxWidth().semantics(mergeDescendants = true) { }) {
        Text(name, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
        Text(value, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun ShapeCard(s: Shape, fmt: UnitFormatter, prefix: String, isSelected: Boolean, onClick: () -> Unit) {
    val header = stringResource(R.string.result_shape_header, prefix + s.label, stringResource(Labels.shape(s.type)), stringResource(Labels.role(s.role))) +
        if (s.hidden) " · " + stringResource(R.string.result_hidden) else ""
    Card(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth().alpha(if (s.hidden) 0.5f else 1f),
        colors = if (isSelected) CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer) else CardDefaults.cardColors(),
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(header, style = MaterialTheme.typography.titleSmall)
            if (!s.hidden) s.dims.forEach { d -> DimRow(stringResource(Labels.dimension(d.kind)), fmt.dimensionWithUncertainty(d)) }
        }
    }
}

@Composable
private fun PositionsCard(obj: MeasuredObject, fmt: UnitFormatter, prefix: String) {
    SectionCard(stringResource(R.string.result_positions)) {
        obj.positions.forEach { p ->
            Text(prefix + p.label, style = MaterialTheme.typography.titleSmall)
            if (p.centred) Text(stringResource(R.string.result_centred), style = MaterialTheme.typography.bodyMedium)
            else Text(stringResource(R.string.result_offset, signed(fmt, p.dx), signed(fmt, p.dy)), style = MaterialTheme.typography.bodyMedium)
            Text(stringResource(R.string.result_wall, fmt.dimensionWithUncertainty(p.narrowestWall)), style = MaterialTheme.typography.bodyMedium)
            if (p.edgeDistances.isNotEmpty()) {
                Text(stringResource(R.string.result_edges, p.edgeDistances.joinToString(" / ") { fmt.length(it.value, it.uncertainty) }), style = MaterialTheme.typography.bodySmall)
            }
        }
        if (obj.centerDistances.isNotEmpty()) HorizontalDivider(Modifier.padding(vertical = 4.dp))
        obj.centerDistances.forEach { c ->
            Text(stringResource(R.string.result_center_distance, prefix + c.from, prefix + c.to, fmt.dimensionWithUncertainty(c.distance)), style = MaterialTheme.typography.bodyMedium)
        }
    }
}

private fun signed(fmt: UnitFormatter, d: Dimension): String {
    val v = fmt.length(d.value, d.uncertainty)
    return if (d.value > 0) "+$v" else v
}

private fun ringNumber(fmt: UnitFormatter, v: Double): String {
    val decimals = when {
        abs(v - v.roundToInt()) < 1e-9 -> 0
        abs(v * 2 - (v * 2).roundToInt()) < 1e-9 -> 1
        else -> 2
    }
    return fmt.ringSize(v, decimals)
}

@Composable
private fun RingCard(r: RingSizes, fmt: UnitFormatter, primary: RingSystem) {
    SectionCard(stringResource(R.string.ring_title)) {
        val or = { list: List<String> -> if (list.size >= 2) list.joinToString(" / ") else list.firstOrNull() ?: "" }
        val rows = mapOf(
            RingSystem.EU to (stringResource(R.string.ring_eu) to ringNumber(fmt, r.eu)),
            RingSystem.US to (stringResource(R.string.ring_us) to or(r.us.map { ringNumber(fmt, it) })),
            RingSystem.UK to (stringResource(R.string.ring_uk) to or(r.uk)),
        )
        val order = listOf(primary) + RingSystem.entries.filter { it != primary }
        order.forEachIndexed { i, sys ->
            val (name, value) = rows.getValue(sys)
            Row(Modifier.fillMaxWidth()) {
                Text(name, modifier = Modifier.weight(1f), style = if (i == 0) MaterialTheme.typography.titleMedium else MaterialTheme.typography.bodyMedium)
                Text(value, style = if (i == 0) MaterialTheme.typography.titleLarge else MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold)
            }
        }
        if (r.us.size > 1 || r.uk.size > 1) Text(stringResource(R.string.ring_boundary_note), style = MaterialTheme.typography.bodySmall)
        HorizontalDivider(Modifier.padding(vertical = 4.dp))
        DimRow(stringResource(R.string.ring_inner), fmt.dimensionWithUncertainty(r.innerDiameter))
        DimRow(stringResource(R.string.ring_circumference), fmt.length(r.circumferenceMm))
        r.outerDiameter?.let { DimRow(stringResource(R.string.ring_outer), fmt.dimensionWithUncertainty(it)) }
        r.bandWidth?.let { DimRow(stringResource(R.string.ring_band), fmt.dimensionWithUncertainty(it)) }
    }
}

@Composable
private fun ShapeActions(s: Shape, prefix: String, vm: ResultViewModel) {
    var typeMenu by remember { mutableStateOf(false) }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(prefix + s.label, style = MaterialTheme.typography.titleMedium)
        AssistChip(
            onClick = { vm.setHidden(s.label, !s.hidden) },
            label = { Text(stringResource(if (s.hidden) R.string.result_show else R.string.result_hide)) },
            modifier = Modifier.heightIn(min = 48.dp),
        )
        Box {
            AssistChip(
                onClick = { typeMenu = true },
                label = { Text(stringResource(R.string.result_change_type)) },
                modifier = Modifier.heightIn(min = 48.dp),
            )
            DropdownMenu(expanded = typeMenu, onDismissRequest = { typeMenu = false }) {
                DropdownMenuItem(text = { Text(stringResource(R.string.result_type_auto)) }, onClick = { vm.setType(s.label, null); typeMenu = false })
                ShapeType.entries.filter { it != ShapeType.SQUARE }.forEach { t ->
                    DropdownMenuItem(text = { Text(stringResource(Labels.shape(t))) }, onClick = { vm.setType(s.label, t); typeMenu = false })
                }
            }
        }
        AssistChip(
            onClick = { vm.startEdit(s.label) },
            label = { Text(stringResource(R.string.result_edit_outline)) },
            modifier = Modifier.heightIn(min = 48.dp),
        )
    }
}

@Composable
private fun ReferenceCard(sm: SessionMeasurement, vm: ResultViewModel) {
    val ref = sm.result.context.reference
    SectionCard(stringResource(R.string.result_reference)) {
        if (ref.kind == ReferenceKind.CARD) {
            Text(stringResource(R.string.result_reference_card), style = MaterialTheme.typography.bodyMedium)
        } else {
            val coin = References.coin(ref.coinId)
            var open by remember { mutableStateOf(false) }
            Box {
                TextButton(onClick = { open = true }, modifier = Modifier.heightIn(min = 48.dp)) {
                    Text(stringResource(R.string.result_reference_coin, coin?.label ?: "?", UnitFormatter(LengthUnit.MM, currentLocale()).number(ref.sizeMm, 2)))
                }
                DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                    References.coinsFor(coin?.currency ?: Currency.EUR).forEach { c ->
                        DropdownMenuItem(text = { Text("${c.label} (Ø ${c.diameterMm})") }, onClick = { vm.changeCoin(c.id); open = false })
                    }
                }
            }
            if (ref.coinId == ref.suggestedCoinId) Text(stringResource(R.string.result_reference_suggested), style = MaterialTheme.typography.bodySmall)
        }
    }
}
