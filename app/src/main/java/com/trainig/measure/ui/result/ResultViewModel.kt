package com.trainig.measure.ui.result

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.trainig.measure.core.LengthUnit
import com.trainig.measure.core.MeasurementCore
import com.trainig.measure.core.References
import com.trainig.measure.core.geom.Polygons
import com.trainig.measure.core.geom.Vec2
import com.trainig.measure.core.model.MeasurementResult
import com.trainig.measure.core.model.ReferenceInfo
import com.trainig.measure.core.model.ReferenceKind
import com.trainig.measure.core.model.ShapeType
import com.trainig.measure.data.AppSettings
import com.trainig.measure.data.HistoryRepository
import com.trainig.measure.data.MeasurementSession
import com.trainig.measure.data.SessionMeasurement
import com.trainig.measure.data.SettingsRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

/** Edge-adjust state: the shape being edited and its contour when editing began. */
data class EditState(val label: String, val original: List<Vec2>)

@HiltViewModel
class ResultViewModel @Inject constructor(
    private val session: MeasurementSession,
    private val settingsRepo: SettingsRepository,
    private val history: HistoryRepository,
) : ViewModel() {

    val current: StateFlow<SessionMeasurement?> = session.current
    val settings: StateFlow<AppSettings> = settingsRepo.settings.stateIn(viewModelScope, SharingStarted.Eagerly, AppSettings())

    private val _selected = MutableStateFlow<String?>(null)
    val selected: StateFlow<String?> = _selected.asStateFlow()
    private val _edit = MutableStateFlow<EditState?>(null)
    val edit: StateFlow<EditState?> = _edit.asStateFlow()

    @OptIn(ExperimentalCoroutinesApi::class)
    private val worker = Dispatchers.Default.limitedParallelism(1)
    private var dragJob: Job? = null

    /** Applies an edit off the main thread; results replace the session's measurement. */
    private fun mutate(f: (MeasurementResult) -> MeasurementResult) {
        viewModelScope.launch(worker) {
            val cur = session.current.value ?: return@launch
            val r = f(cur.result)
            session.update { it.copy(result = r) }
        }
    }

    fun select(label: String?) {
        if (_edit.value != null) return
        _selected.value = if (_selected.value == label) null else label
    }

    /** Makes [index] the active object and shows its measurements. */
    fun selectObject(index: Int) {
        if (_edit.value != null) return
        _selected.value = null
        mutate { MeasurementCore.selectObject(it, index) }
    }

    /** Selects shape [label] of object [index] (activating that object if needed). */
    fun selectShape(index: Int, label: String) {
        if (_edit.value != null) return
        val r = current.value?.result ?: return
        if (index == r.selected) {
            select(label)
        } else {
            _selected.value = label
            mutate { MeasurementCore.selectObject(it, index) }
        }
    }

    /** Shows or hides an object's measurements (chips). */
    fun setObjectVisible(index: Int, visible: Boolean) {
        if (_edit.value != null) return
        _selected.value = null
        mutate { MeasurementCore.setObjectVisible(it, index, visible) }
    }

    fun showAllObjects() = mutate { MeasurementCore.showAllObjects(it) }

    /**
     * Hit test in plane mm. The active object is checked first, then the other shown
     * objects, then objects not yet shown (tapping one shows its measurements).
     */
    fun tapAt(p: Vec2) {
        if (_edit.value != null) return
        val r = current.value?.result ?: return
        val order = listOf(r.selected) + r.visibleObjects.filter { it != r.selected } +
            r.objects.indices.filter { !r.isVisible(it) }
        for (i in order) {
            val obj = r.objects.getOrNull(i) ?: continue
            val shown = r.isVisible(i)
            if (shown) {
                val hole = obj.shapes.drop(1).filter { !it.hidden }.firstOrNull { Polygons.contains(it.contour, p) }
                if (hole != null) { selectShape(i, hole.label); return }
            }
            if (Polygons.contains(obj.outline.contour, p)) {
                if (shown) selectShape(i, obj.outline.label) else selectObject(i)
                return
            }
        }
        select(null)
    }

    fun setHidden(label: String, hidden: Boolean) = mutate { MeasurementCore.setHidden(it, label, hidden) }
    fun setOutlineOnly(on: Boolean) {
        _selected.value = null
        mutate { MeasurementCore.setAllHolesHidden(it, on) }
    }
    fun restoreReflections() {
        _selected.value = null
        mutate { MeasurementCore.restoreIgnoredHoles(it) }
    }
    fun setType(label: String, type: ShapeType?) = mutate { MeasurementCore.setShapeType(it, label, type) }
    fun setObjectHeight(h: Double) = mutate { MeasurementCore.setObjectHeight(it, h) }
    fun setRingSizing(on: Boolean) {
        viewModelScope.launch { settingsRepo.setRingSizing(on) }
        mutate { MeasurementCore.setRingSizing(it, on) }
    }
    fun setUnit(u: LengthUnit) = viewModelScope.launch { settingsRepo.setUnit(u) }

    fun changeCoin(id: String) {
        val coin = References.coin(id) ?: return
        mutate { r ->
            MeasurementCore.changeReference(
                r, r.context.reference.copy(kind = ReferenceKind.COIN, coinId = coin.id, sizeMm = coin.diameterMm),
            )
        }
        viewModelScope.launch { settingsRepo.setCoin(id) }
    }

    fun startEdit(label: String) {
        val shape = current.value?.result?.current?.shapes?.firstOrNull { it.label == label } ?: return
        _selected.value = label
        _edit.value = EditState(label, shape.contour)
    }

    /** Live update while dragging: only the latest contour matters. */
    fun updateEditedContour(contour: List<Vec2>) {
        val label = _edit.value?.label ?: return
        dragJob?.cancel()
        dragJob = viewModelScope.launch(worker) {
            val cur = session.current.value ?: return@launch
            val r = MeasurementCore.replaceContour(cur.result, label, contour)
            ensureActive()
            session.update { it.copy(result = r) }
        }
    }

    fun resetEdit() {
        val e = _edit.value ?: return
        updateEditedContour(e.original)
    }

    fun finishEdit() {
        _edit.value = null
    }

    suspend fun save(name: String): Long? {
        val cur = current.value ?: return null
        val id = history.save(cur.result, cur.image, name, cur.savedId)
        session.update { it.copy(savedId = id, name = name) }
        return id
    }
}
