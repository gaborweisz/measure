package com.trainig.measure.ui.camera

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.trainig.measure.core.geom.Vec2
import com.trainig.measure.core.model.QualityIssue
import com.trainig.measure.core.model.ReferenceKind
import com.trainig.measure.data.AppSettings
import com.trainig.measure.data.MeasurementSession
import com.trainig.measure.data.SessionMeasurement
import com.trainig.measure.data.SettingsRepository
import com.trainig.measure.sensors.Tilt
import com.trainig.measure.sensors.TiltSensor
import com.trainig.measure.vision.CameraIntrinsics
import com.trainig.measure.vision.EngineInput
import com.trainig.measure.vision.EngineOutcome
import com.trainig.measure.vision.LiveAnalyzer
import com.trainig.measure.vision.LiveChecks
import com.trainig.measure.vision.LiveConfig
import com.trainig.measure.vision.MeasurementEngine
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

sealed interface CaptureProblem {
    data class Issue(val issue: QualityIssue) : CaptureProblem
    data object CameraError : CaptureProblem
}

data class CameraUiState(
    val analyzing: Boolean = false,
    val problem: CaptureProblem? = null,
    val coinTap: Vec2? = null,
    /** Reference chosen on this screen; null = default from settings. */
    val referenceOverride: ReferenceKind? = null,
)

@HiltViewModel
class CameraViewModel @Inject constructor(
    @ApplicationContext context: Context,
    private val settingsRepo: SettingsRepository,
    private val session: MeasurementSession,
) : ViewModel() {

    val settings: StateFlow<AppSettings> = settingsRepo.settings.stateIn(viewModelScope, SharingStarted.Eagerly, AppSettings())
    val tilt: StateFlow<Tilt> = TiltSensor.flow(context).stateIn(viewModelScope, SharingStarted.WhileSubscribed(1000), Tilt(90f, 0f, 0f))
    private val _checks = MutableStateFlow(LiveChecks())
    val checks: StateFlow<LiveChecks> = _checks.asStateFlow()
    private val _ui = MutableStateFlow(CameraUiState())
    val ui: StateFlow<CameraUiState> = _ui.asStateFlow()
    private val _captureRequests = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    val captureRequests: SharedFlow<Unit> = _captureRequests.asSharedFlow()

    @Volatile
    var intrinsics: CameraIntrinsics? = null

    val reference: StateFlow<ReferenceKind> = combine(settings, ui) { s, u -> u.referenceOverride ?: s.reference }
        .stateIn(viewModelScope, SharingStarted.Eagerly, ReferenceKind.CARD)

    /** All live checks pass: reference, level, sharp, light. */
    val ready: StateFlow<Boolean> = combine(checks, tilt, ui) { c, t, u ->
        !u.analyzing && c.referenceFound && t.level && c.sharp && c.lightOk &&
            System.currentTimeMillis() - c.timestamp < 1000
    }.stateIn(viewModelScope, SharingStarted.Eagerly, false)

    val analyzer = LiveAnalyzer(
        config = { LiveConfig(reference.value, _ui.value.coinTap, intrinsics) },
        onChecks = { _checks.value = it },
    )

    private val engine = MeasurementEngine()

    init {
        // Auto-capture after 1 s of stable framing.
        viewModelScope.launch {
            var since = 0L
            while (true) {
                delay(100)
                val ok = ready.value && settings.value.autoCapture
                if (!ok) { since = 0L; continue }
                if (since == 0L) since = System.currentTimeMillis()
                if (System.currentTimeMillis() - since >= 1000) {
                    since = 0L
                    _captureRequests.tryEmit(Unit)
                }
            }
        }
    }

    fun setReference(kind: ReferenceKind) {
        _ui.update { it.copy(referenceOverride = kind, coinTap = null) }
        _checks.value = LiveChecks()
    }

    fun setCoinTap(p: Vec2) = _ui.update { it.copy(coinTap = p) }
    fun setAutoCapture(on: Boolean) = viewModelScope.launch { settingsRepo.setAutoCapture(on) }
    fun setCoin(id: String?) = viewModelScope.launch { settingsRepo.setCoin(id) }
    fun dismissProblem() = _ui.update { it.copy(problem = null) }
    fun requestCapture() { _captureRequests.tryEmit(Unit) }

    fun onCaptureStarted() = _ui.update { it.copy(analyzing = true, problem = null) }
    fun onCaptureFailed() = _ui.update { it.copy(analyzing = false, problem = CaptureProblem.CameraError) }

    /** Runs the measurement engine; on success stores the result for the result screen. */
    fun analyze(jpeg: ByteArray, rotation: Int, onSuccess: () -> Unit) {
        viewModelScope.launch {
            val s = settings.first()
            val input = EngineInput(
                jpeg = jpeg,
                rotationDegrees = rotation,
                intrinsics = intrinsics,
                reference = reference.value,
                coinId = s.coinId,
                currency = s.currency,
                coinTap = _ui.value.coinTap,
                objectHeightMm = s.objectHeightMm,
                ringSizing = s.ringSizing,
                alignToCard = s.alignToCard,
                outlineOnly = s.outlineOnly,
                gravity = tilt.value.takeIf { it.z != 0f }?.let { doubleArrayOf(it.x.toDouble(), it.y.toDouble(), it.z.toDouble()) },
            )
            val outcome = withContext(Dispatchers.Default) {
                runCatching { engine.analyze(input) }.getOrElse { EngineOutcome.Failure(QualityIssue.REFERENCE_NOT_FOUND) }
            }
            when (outcome) {
                is EngineOutcome.Success -> {
                    session.set(SessionMeasurement(outcome.result, outcome.image))
                    _ui.update { it.copy(analyzing = false) }
                    onSuccess()
                }
                is EngineOutcome.Failure -> _ui.update { it.copy(analyzing = false, problem = CaptureProblem.Issue(outcome.issue)) }
            }
        }
    }
}
