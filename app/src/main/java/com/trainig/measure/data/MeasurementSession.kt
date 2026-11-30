package com.trainig.measure.data

import android.graphics.Bitmap
import com.trainig.measure.core.model.MeasurementResult
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject
import javax.inject.Singleton

/** The measurement currently on the result screen (fresh capture or opened from history). */
data class SessionMeasurement(
    val result: MeasurementResult,
    val image: Bitmap,
    val savedId: Long? = null,
    val name: String = "",
)

@Singleton
class MeasurementSession @Inject constructor() {
    private val _current = MutableStateFlow<SessionMeasurement?>(null)
    val current: StateFlow<SessionMeasurement?> = _current.asStateFlow()

    fun set(m: SessionMeasurement?) {
        _current.value = m
    }

    fun update(f: (SessionMeasurement) -> SessionMeasurement) {
        _current.value?.let { _current.value = f(it) }
    }
}
