package com.trainig.measure.ui.camera

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.HelpOutline
import androidx.compose.material.icons.filled.AutoMode
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconToggleButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.trainig.measure.R
import com.trainig.measure.core.References
import com.trainig.measure.core.UnitFormatter
import com.trainig.measure.core.LengthUnit
import com.trainig.measure.core.geom.Vec2
import com.trainig.measure.core.model.ReferenceKind
import com.trainig.measure.ui.Labels
import com.trainig.measure.ui.components.CheckBadge
import com.trainig.measure.ui.components.OkGreen
import com.trainig.measure.ui.components.WarnAmber
import com.trainig.measure.ui.currentLocale
import kotlinx.coroutines.launch
import java.util.concurrent.Executors
import kotlin.math.roundToInt

@Composable
fun CameraScreen(
    onBack: () -> Unit,
    onHelp: () -> Unit,
    onResult: () -> Unit,
    vm: CameraViewModel = hiltViewModel(),
) {
    val context = LocalContext.current
    var granted by remember {
        mutableStateOf(ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED)
    }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted = it }
    LaunchedEffect(Unit) { if (!granted) launcher.launch(Manifest.permission.CAMERA) }

    if (!granted) {
        Column(
            Modifier.fillMaxSize().systemBarsPadding().padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(stringResource(R.string.camera_permission_title), style = MaterialTheme.typography.headlineSmall)
            Text(stringResource(R.string.camera_permission_body), textAlign = TextAlign.Center)
            Button(onClick = { launcher.launch(Manifest.permission.CAMERA) }) { Text(stringResource(R.string.camera_permission_grant)) }
            TextButton(onClick = onBack) { Text(stringResource(R.string.cd_back)) }
        }
        return
    }
    CameraContent(vm, onBack, onHelp, onResult)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CameraContent(vm: CameraViewModel, onBack: () -> Unit, onHelp: () -> Unit, onResult: () -> Unit) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    val settings by vm.settings.collectAsStateWithLifecycle()
    val checks by vm.checks.collectAsStateWithLifecycle()
    val tilt by vm.tilt.collectAsStateWithLifecycle()
    val ui by vm.ui.collectAsStateWithLifecycle()
    val ready by vm.ready.collectAsStateWithLifecycle()
    val reference by vm.reference.collectAsStateWithLifecycle()

    val previewView = remember {
        PreviewView(context).apply {
            scaleType = PreviewView.ScaleType.FIT_CENTER
            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
        }
    }
    val analysisExecutor = remember { Executors.newSingleThreadExecutor() }
    var bound by remember { mutableStateOf<BoundCamera?>(null) }

    LaunchedEffect(Unit) {
        val provider = CameraBinder.provider(context)
        bound = CameraBinder.bind(provider, lifecycleOwner, previewView, analysisExecutor, vm.analyzer).also {
            vm.intrinsics = it.intrinsics
        }
    }
    DisposableEffect(Unit) {
        onDispose { analysisExecutor.shutdown() }
    }

    // Shutter and auto-capture both come through captureRequests.
    LaunchedEffect(bound) {
        val b = bound ?: return@LaunchedEffect
        vm.captureRequests.collect {
            if (vm.ui.value.analyzing) return@collect
            vm.onCaptureStarted()
            val shot = runCatching { CameraBinder.takePicture(b.capture, ContextCompat.getMainExecutor(context)) }.getOrNull()
            if (shot == null) vm.onCaptureFailed() else vm.analyze(shot.first, shot.second, onResult)
        }
    }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        AndroidView(factory = { previewView }, modifier = Modifier.fillMaxSize())

        // Overlay: detected reference, mapped into the 3:4 area the preview is fitted to.
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val boxW = constraints.maxWidth.toFloat()
            val boxH = constraints.maxHeight.toFloat()
            val (fw, fh) = if (boxW / boxH > 3f / 4f) boxH * 3f / 4f to boxH else boxW to boxW * 4f / 3f
            val ox = (boxW - fw) / 2
            val oy = (boxH - fh) / 2
            Canvas(
                Modifier
                    .fillMaxSize()
                    .pointerInput(reference, bound) {
                        detectTapGestures { pos ->
                            val nx = (pos.x - ox) / fw
                            val ny = (pos.y - oy) / fh
                            if (nx in 0f..1f && ny in 0f..1f) {
                                if (reference == ReferenceKind.COIN) vm.setCoinTap(Vec2(nx.toDouble(), ny.toDouble()))
                                bound?.let { CameraBinder.focusAt(it, previewView, pos.x, pos.y) }
                            }
                        }
                    }
            ) {
                val color = if (checks.referenceFound) OkGreen else WarnAmber
                checks.cardQuad?.let { q ->
                    val path = Path()
                    q.forEachIndexed { i, p ->
                        val x = ox + p.x.toFloat() * fw
                        val y = oy + p.y.toFloat() * fh
                        if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
                    }
                    path.close()
                    drawPath(path, color, style = Stroke(width = 4.dp.toPx()))
                }
                checks.coin?.let { (c, r) ->
                    drawCircle(color, r.toFloat() * fw, Offset(ox + c.x.toFloat() * fw, oy + c.y.toFloat() * fh), style = Stroke(width = 4.dp.toPx()))
                }
                ui.coinTap?.let { t ->
                    drawCircle(Color.White, 6.dp.toPx(), Offset(ox + t.x.toFloat() * fw, oy + t.y.toFloat() * fh))
                }
            }
        }

        Column(Modifier.fillMaxSize().systemBarsPadding().padding(12.dp)) {
            // Top bar
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.cd_back), tint = Color.White) }
                Spacer(Modifier.weight(1f))
                listOf(ReferenceKind.CARD to R.string.reference_card, ReferenceKind.COIN to R.string.reference_coin).forEach { (k, res) ->
                    FilterChip(
                        selected = reference == k,
                        onClick = { vm.setReference(k) },
                        label = { Text(stringResource(res)) },
                        colors = FilterChipDefaults.filterChipColors(labelColor = Color.White),
                        modifier = Modifier.padding(horizontal = 2.dp),
                    )
                }
                IconToggleButton(checked = settings.autoCapture, onCheckedChange = { vm.setAutoCapture(it) }) {
                    Icon(
                        Icons.Filled.AutoMode, stringResource(R.string.camera_auto_capture),
                        tint = if (settings.autoCapture) OkGreen else Color.White,
                    )
                }
                IconButton(onClick = onHelp) { Icon(Icons.AutoMirrored.Filled.HelpOutline, stringResource(R.string.camera_help), tint = Color.White) }
            }
            // Check badges
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                CheckBadge(stringResource(if (reference == ReferenceKind.COIN) R.string.check_reference_coin else R.string.check_reference), checks.referenceFound)
                CheckBadge(stringResource(R.string.check_level), tilt.level)
                CheckBadge(stringResource(R.string.check_sharp), checks.sharp)
                CheckBadge(stringResource(R.string.check_light), checks.lightOk)
            }
            if (reference == ReferenceKind.COIN) {
                CoinPicker(settings.coinId, settings.currency, vm::setCoin)
            }
            Spacer(Modifier.weight(1f))
            LevelIndicator(tilt.x, tilt.y, tilt.degrees, Modifier.align(Alignment.CenterHorizontally))
            Spacer(Modifier.height(12.dp))
            HintText(reference, checks, tilt.level, ui.coinTap != null, ready)
            Spacer(Modifier.height(12.dp))
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                val shutterDesc = stringResource(R.string.cd_shutter)
                Box(
                    Modifier
                        .size(80.dp)
                        .border(4.dp, Color.White, CircleShape)
                        .padding(8.dp)
                        .background(if (ready) Color.White else Color.White.copy(alpha = 0.25f), CircleShape)
                        .semantics { contentDescription = shutterDesc }
                        .pointerInput(ready) { detectTapGestures { if (ready) scope.launch { vm.requestCapture() } } },
                )
            }
        }

        if (ui.analyzing) {
            Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.6f)), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    CircularProgressIndicator(color = Color.White)
                    Spacer(Modifier.height(12.dp))
                    Text(stringResource(R.string.camera_analyzing), color = Color.White)
                }
            }
        }
    }

    ui.problem?.let { p ->
        val msg = when (p) {
            is CaptureProblem.Issue -> stringResource(Labels.issue(p.issue, reference))
            CaptureProblem.CameraError -> stringResource(R.string.camera_error)
        }
        AlertDialog(
            onDismissRequest = vm::dismissProblem,
            title = { Text(stringResource(R.string.camera_failed_title)) },
            text = { Text(msg) },
            confirmButton = { TextButton(onClick = vm::dismissProblem) { Text(stringResource(R.string.camera_retry)) } },
        )
    }
}

@Composable
private fun HintText(reference: ReferenceKind, checks: com.trainig.measure.vision.LiveChecks, level: Boolean, coinTapped: Boolean, ready: Boolean) {
    val fmt = UnitFormatter(LengthUnit.CM, currentLocale())
    val primary = when {
        reference == ReferenceKind.COIN && !coinTapped -> stringResource(R.string.camera_tap_coin)
        !checks.referenceFound -> stringResource(Labels.issue(com.trainig.measure.core.model.QualityIssue.REFERENCE_NOT_FOUND, reference))
        !level -> stringResource(R.string.msg_tilted)
        !checks.sharp -> stringResource(R.string.msg_blurry)
        !checks.lightOk -> stringResource(R.string.msg_lighting)
        ready -> stringResource(R.string.camera_ready)
        else -> ""
    }
    val distance = checks.distanceMm?.let { d ->
        val cm = fmt.number(d / 10, 0)
        when {
            d < 180 -> stringResource(R.string.camera_distance_farther, cm)
            d > 330 -> stringResource(R.string.camera_distance_closer, cm)
            else -> stringResource(R.string.camera_distance_ok, cm)
        }
    }
    Column(
        Modifier
            .fillMaxWidth()
            .background(Color.Black.copy(alpha = 0.55f), RoundedCornerShape(12.dp))
            .padding(12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (primary.isNotEmpty()) Text(primary, color = Color.White, textAlign = TextAlign.Center, style = MaterialTheme.typography.bodyLarge)
        if (distance != null) Text(distance, color = Color.White.copy(alpha = 0.8f), style = MaterialTheme.typography.bodySmall)
    }
}

/** Bubble level: the dot sits in the centre ring when the phone is flat. */
@Composable
private fun LevelIndicator(gx: Float, gy: Float, degrees: Float, modifier: Modifier = Modifier) {
    val desc = stringResource(R.string.cd_level, degrees.roundToInt())
    Canvas(modifier.size(72.dp).semantics { contentDescription = desc }) {
        val r = size.minDimension / 2
        val c = Offset(size.width / 2, size.height / 2)
        drawCircle(Color.Black.copy(alpha = 0.4f), r, c)
        drawCircle(Color.White, r, c, style = Stroke(2.dp.toPx()))
        val okR = r * (10f / 30f)
        drawCircle(Color.White.copy(alpha = 0.7f), okR, c, style = Stroke(1.5.dp.toPx()))
        // Gravity in the screen plane: x to the right, y up on the device → bubble moves opposite.
        val scale = r / 0.5f
        val bx = (-gx * scale).coerceIn(-r, r)
        val by = (gy * scale).coerceIn(-r, r)
        drawCircle(if (degrees < 10f) OkGreen else WarnAmber, 8.dp.toPx(), Offset(c.x + bx, c.y + by))
    }
}

@Composable
private fun CoinPicker(coinId: String?, currency: com.trainig.measure.core.Currency, onSelect: (String?) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val coin = References.coin(coinId)?.takeIf { it.currency == currency }
    Box(Modifier.padding(top = 6.dp)) {
        FilterChip(
            selected = coin != null,
            onClick = { open = true },
            label = { Text(if (coin == null) stringResource(R.string.camera_coin_auto) else stringResource(R.string.camera_coin_selected, coin.label)) },
            colors = FilterChipDefaults.filterChipColors(labelColor = Color.White),
        )
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            DropdownMenuItem(text = { Text(stringResource(R.string.camera_coin_auto)) }, onClick = { onSelect(null); open = false })
            References.coinsFor(currency).forEach { c ->
                DropdownMenuItem(text = { Text("${c.label} (Ø ${c.diameterMm})") }, onClick = { onSelect(c.id); open = false })
            }
        }
    }
}
