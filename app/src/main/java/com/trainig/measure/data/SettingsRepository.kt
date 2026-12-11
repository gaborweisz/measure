package com.trainig.measure.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.doublePreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.trainig.measure.core.Currency
import com.trainig.measure.core.LengthUnit
import com.trainig.measure.core.model.ReferenceKind
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

enum class RingSystem { US, EU, UK }

data class AppSettings(
    val reference: ReferenceKind = ReferenceKind.CARD,
    val currency: Currency = Currency.EUR,
    /** Last coin the user picked; null = let the app suggest. */
    val coinId: String? = null,
    val unit: LengthUnit = LengthUnit.MM,
    /** Null = follow the language (EU/ISO for Hungarian, US otherwise). */
    val ringSystem: RingSystem? = null,
    val objectHeightMm: Double = 2.0,
    val ringSizing: Boolean = false,
    val autoCapture: Boolean = false,
    val alignToCard: Boolean = false,
    /** Measure only the outer outline (ignore holes, print, reflections, cracks). */
    val outlineOnly: Boolean = true,
    val tutorialSeen: Boolean = false,
) {
    fun effectiveRingSystem(locale: Locale = Locale.getDefault()): RingSystem =
        ringSystem ?: if (locale.language == "hu") RingSystem.EU else RingSystem.US
}

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "settings")

@Singleton
class SettingsRepository @Inject constructor(@ApplicationContext private val context: Context) {

    private object Keys {
        val reference = stringPreferencesKey("reference")
        val currency = stringPreferencesKey("currency")
        val coinId = stringPreferencesKey("coin_id")
        val unit = stringPreferencesKey("unit")
        val ringSystem = stringPreferencesKey("ring_system")
        val objectHeight = doublePreferencesKey("object_height")
        val ringSizing = booleanPreferencesKey("ring_sizing")
        val autoCapture = booleanPreferencesKey("auto_capture")
        val alignToCard = booleanPreferencesKey("align_to_card")
        val outlineOnly = booleanPreferencesKey("outline_only")
        val tutorialSeen = booleanPreferencesKey("tutorial_seen")
    }

    private inline fun <reified T : Enum<T>> parse(v: String?, default: T): T =
        v?.let { runCatching { enumValueOf<T>(it) }.getOrNull() } ?: default

    val settings: Flow<AppSettings> = context.dataStore.data.map { p ->
        AppSettings(
            reference = parse(p[Keys.reference], ReferenceKind.CARD),
            currency = parse(p[Keys.currency], Currency.EUR),
            coinId = p[Keys.coinId],
            unit = parse(p[Keys.unit], LengthUnit.MM),
            ringSystem = p[Keys.ringSystem]?.let { runCatching { RingSystem.valueOf(it) }.getOrNull() },
            objectHeightMm = p[Keys.objectHeight] ?: 2.0,
            ringSizing = p[Keys.ringSizing] ?: false,
            autoCapture = p[Keys.autoCapture] ?: false,
            alignToCard = p[Keys.alignToCard] ?: false,
            outlineOnly = p[Keys.outlineOnly] ?: true,
            tutorialSeen = p[Keys.tutorialSeen] ?: false,
        )
    }

    suspend fun setReference(v: ReferenceKind) = context.dataStore.edit { it[Keys.reference] = v.name }
    suspend fun setCurrency(v: Currency) = context.dataStore.edit {
        it[Keys.currency] = v.name
        it.remove(Keys.coinId)
    }
    suspend fun setCoin(id: String?) = context.dataStore.edit { if (id == null) it.remove(Keys.coinId) else it[Keys.coinId] = id }
    suspend fun setUnit(v: LengthUnit) = context.dataStore.edit { it[Keys.unit] = v.name }
    suspend fun setRingSystem(v: RingSystem?) = context.dataStore.edit {
        if (v == null) it.remove(Keys.ringSystem) else it[Keys.ringSystem] = v.name
    }
    suspend fun setObjectHeight(v: Double) = context.dataStore.edit { it[Keys.objectHeight] = v }
    suspend fun setRingSizing(v: Boolean) = context.dataStore.edit { it[Keys.ringSizing] = v }
    suspend fun setAutoCapture(v: Boolean) = context.dataStore.edit { it[Keys.autoCapture] = v }
    suspend fun setAlignToCard(v: Boolean) = context.dataStore.edit { it[Keys.alignToCard] = v }
    suspend fun setOutlineOnly(v: Boolean) = context.dataStore.edit { it[Keys.outlineOnly] = v }
    suspend fun setTutorialSeen(v: Boolean) = context.dataStore.edit { it[Keys.tutorialSeen] = v }
}
