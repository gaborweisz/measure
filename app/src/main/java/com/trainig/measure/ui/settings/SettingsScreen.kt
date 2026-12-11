package com.trainig.measure.ui.settings

import androidx.appcompat.app.AppCompatDelegate
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.core.os.LocaleListCompat
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.trainig.measure.R
import com.trainig.measure.core.Currency
import com.trainig.measure.core.LengthUnit
import com.trainig.measure.core.model.ReferenceKind
import com.trainig.measure.data.AppSettings
import com.trainig.measure.data.RingSystem
import com.trainig.measure.data.SettingsRepository
import com.trainig.measure.ui.Labels
import com.trainig.measure.ui.rememberFormatter
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class SettingsViewModel @Inject constructor(private val repo: SettingsRepository) : ViewModel() {
    val settings: StateFlow<AppSettings> = repo.settings.stateIn(viewModelScope, SharingStarted.Eagerly, AppSettings())
    fun setReference(v: ReferenceKind) = viewModelScope.launch { repo.setReference(v) }
    fun setCurrency(v: Currency) = viewModelScope.launch { repo.setCurrency(v) }
    fun setUnit(v: LengthUnit) = viewModelScope.launch { repo.setUnit(v) }
    fun setRingSystem(v: RingSystem?) = viewModelScope.launch { repo.setRingSystem(v) }
    fun setObjectHeight(v: Double) = viewModelScope.launch { repo.setObjectHeight(v) }
    fun setAlign(v: Boolean) = viewModelScope.launch { repo.setAlignToCard(v) }
    fun setOutlineOnly(v: Boolean) = viewModelScope.launch { repo.setOutlineOnly(v) }
    fun setAutoCapture(v: Boolean) = viewModelScope.launch { repo.setAutoCapture(v) }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(onBack: () -> Unit, onTutorial: () -> Unit, vm: SettingsViewModel = hiltViewModel()) {
    val s by vm.settings.collectAsStateWithLifecycle()
    val fmt = rememberFormatter(s.unit)
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.settings_title)) },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.cd_back)) } },
            )
        },
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Section(stringResource(R.string.settings_reference)) {
                Chips(
                    listOf(ReferenceKind.CARD to stringResource(R.string.reference_card), ReferenceKind.COIN to stringResource(R.string.reference_coin)),
                    s.reference, vm::setReference,
                )
            }
            Section(stringResource(R.string.settings_currency)) {
                Chips(Currency.entries.map { it to stringResource(Labels.currency(it)) }, s.currency, vm::setCurrency)
            }
            Section(stringResource(R.string.settings_units)) {
                Chips(LengthUnit.entries.map { it to stringResource(Labels.unit(it)) }, s.unit, vm::setUnit)
            }
            Section(stringResource(R.string.settings_ring_system)) {
                Chips(
                    listOf<Pair<RingSystem?, String>>(
                        null to stringResource(R.string.ring_system_auto),
                        RingSystem.US to stringResource(R.string.ring_us),
                        RingSystem.EU to stringResource(R.string.ring_eu),
                        RingSystem.UK to stringResource(R.string.ring_uk),
                    ),
                    s.ringSystem, vm::setRingSystem,
                )
            }
            Section(stringResource(R.string.settings_object_height)) {
                var h by remember(s.objectHeightMm) { mutableFloatStateOf(s.objectHeightMm.toFloat()) }
                Text(stringResource(R.string.settings_object_height_desc, fmt.length(h.toDouble())), style = MaterialTheme.typography.bodySmall)
                Slider(
                    value = h, onValueChange = { h = (it * 2).toInt() / 2f }, valueRange = 0f..20f, steps = 39,
                    onValueChangeFinished = { vm.setObjectHeight(h.toDouble()) },
                )
            }
            SwitchRow(stringResource(R.string.settings_auto_capture), stringResource(R.string.settings_auto_capture_desc), s.autoCapture, vm::setAutoCapture)
            SwitchRow(stringResource(R.string.settings_outline_only), stringResource(R.string.settings_outline_only_desc), s.outlineOnly, vm::setOutlineOnly)
            SwitchRow(stringResource(R.string.settings_align_card), stringResource(R.string.settings_align_card_desc), s.alignToCard, vm::setAlign)
            Section(stringResource(R.string.settings_language)) {
                val current = AppCompatDelegate.getApplicationLocales().toLanguageTags()
                val selected = when {
                    current.startsWith("hu") -> "hu"
                    current.startsWith("en") -> "en"
                    else -> ""
                }
                Chips(
                    listOf("" to stringResource(R.string.language_system), "en" to stringResource(R.string.language_en), "hu" to stringResource(R.string.language_hu)),
                    selected,
                ) { tag ->
                    AppCompatDelegate.setApplicationLocales(
                        if (tag.isEmpty()) LocaleListCompat.getEmptyLocaleList() else LocaleListCompat.forLanguageTags(tag)
                    )
                }
            }
            HorizontalDivider()
            Section(stringResource(R.string.settings_privacy)) {
                Text(stringResource(R.string.settings_privacy_body), style = MaterialTheme.typography.bodyMedium)
            }
            OutlinedButton(onClick = onTutorial, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                Text(stringResource(R.string.settings_replay_tutorial))
            }
        }
    }
}

@Composable
private fun Section(title: String, content: @Composable () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(title, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
        content()
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun <T> Chips(options: List<Pair<T, String>>, selected: T, onSelect: (T) -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        options.forEach { (value, label) ->
            FilterChip(
                selected = value == selected,
                onClick = { onSelect(value) },
                label = { Text(label) },
                modifier = Modifier.heightIn(min = 48.dp),
            )
        }
    }
}

@Composable
private fun SwitchRow(title: String, desc: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .toggleable(value = checked, role = Role.Switch, onValueChange = onChange),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            Text(desc, style = MaterialTheme.typography.bodySmall)
        }
        Switch(checked = checked, onCheckedChange = null)
    }
}
