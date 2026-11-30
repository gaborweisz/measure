package com.trainig.measure.ui.home

import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.compose.foundation.selection.toggleable
import com.trainig.measure.R
import com.trainig.measure.core.LengthUnit
import com.trainig.measure.core.UnitFormatter
import com.trainig.measure.data.AppSettings
import com.trainig.measure.data.HistoryItem
import com.trainig.measure.data.HistoryRepository
import com.trainig.measure.data.MeasurementSession
import com.trainig.measure.data.SessionMeasurement
import com.trainig.measure.data.SettingsRepository
import com.trainig.measure.ui.currentLocale
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.text.DateFormat
import java.util.Date
import javax.inject.Inject

@HiltViewModel
class HomeViewModel @Inject constructor(
    private val settingsRepo: SettingsRepository,
    private val history: HistoryRepository,
    private val session: MeasurementSession,
) : ViewModel() {
    val settings: StateFlow<AppSettings> = settingsRepo.settings.stateIn(viewModelScope, SharingStarted.Eagerly, AppSettings())
    val recent: StateFlow<List<HistoryItem>> = history.observeRecent(3)
        .map { list -> list.map { HistoryItem(it, history.summaryOf(it)) } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    fun setRingSizing(on: Boolean) = viewModelScope.launch { settingsRepo.setRingSizing(on) }

    suspend fun tutorialSeen(): Boolean = settingsRepo.settings.first().tutorialSeen

    suspend fun open(id: Long): Boolean {
        val (e, result, bmp) = history.load(id) ?: return false
        session.set(SessionMeasurement(result, bmp, savedId = e.id, name = e.name))
        return true
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    vm: HomeViewModel = hiltViewModel(),
    onMeasure: () -> Unit,
    onOpenItem: (Long) -> Unit,
    onHistory: () -> Unit,
    onSettings: () -> Unit,
) {
    val settings by vm.settings.collectAsStateWithLifecycle()
    val recent by vm.recent.collectAsStateWithLifecycle()
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.app_name)) },
                actions = {
                    IconButton(onClick = onHistory) { Icon(Icons.Filled.History, stringResource(R.string.history_title)) }
                    IconButton(onClick = onSettings) { Icon(Icons.Filled.Settings, stringResource(R.string.settings_title)) }
                },
            )
        },
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Button(
                onClick = onMeasure,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 72.dp),
                shape = RoundedCornerShape(20.dp),
            ) {
                Icon(Icons.Filled.PhotoCamera, contentDescription = null, modifier = Modifier.size(28.dp))
                Spacer(Modifier.size(12.dp))
                Text(stringResource(R.string.home_measure), style = MaterialTheme.typography.headlineSmall)
            }
            Card(Modifier.fillMaxWidth()) {
                Row(
                    Modifier
                        .toggleable(value = settings.ringSizing, role = Role.Switch, onValueChange = { vm.setRingSizing(it) })
                        .padding(16.dp)
                        .heightIn(min = 48.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(stringResource(R.string.home_ring_switch), style = MaterialTheme.typography.titleMedium)
                        Text(stringResource(R.string.home_ring_switch_desc), style = MaterialTheme.typography.bodySmall)
                    }
                    Switch(checked = settings.ringSizing, onCheckedChange = null)
                }
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.home_recent), style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                TextButton(onClick = onHistory) { Text(stringResource(R.string.home_see_all)) }
            }
            if (recent.isEmpty()) {
                Text(stringResource(R.string.home_empty_recent), style = MaterialTheme.typography.bodyMedium)
            } else {
                recent.forEach { item -> HistoryRow(item, settings.unit) { onOpenItem(item.entity.id) } }
            }

            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(stringResource(R.string.home_howto_title), style = MaterialTheme.typography.titleMedium)
                    listOf(R.string.home_howto_1, R.string.home_howto_2, R.string.home_howto_3).forEachIndexed { i, res ->
                        Row {
                            Text("${i + 1}.", modifier = Modifier.padding(end = 8.dp), style = MaterialTheme.typography.bodyMedium)
                            Text(stringResource(res), style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}

/** List row shared by Home and History. */
@Composable
fun HistoryRow(item: HistoryItem, unit: LengthUnit, modifier: Modifier = Modifier, trailing: @Composable () -> Unit = {}, onClick: () -> Unit) {
    val locale = currentLocale()
    val fmt = UnitFormatter(unit, locale)
    val name = item.entity.name.ifBlank { stringResource(R.string.history_unnamed) }
    val thumb = remember(item.entity.thumbPath) { BitmapFactory.decodeFile(item.entity.thumbPath)?.asImageBitmap() }
    val s = item.summary
    val main = when {
        s.main.size == 1 -> "Ø " + fmt.length(s.main[0].value, s.main[0].uncertainty)
        s.main.size >= 2 -> "${fmt.value(s.main[0].value, s.main[0].uncertainty)} × ${fmt.length(s.main[1].value, s.main[1].uncertainty)}"
        else -> ""
    }
    val holes = if (s.holes > 0) " · " + pluralStringResource(R.plurals.history_holes, s.holes, s.holes) else ""
    val ring = s.ringEu?.let { eu ->
        " · " + stringResource(R.string.history_ring, s.ringUs.joinToString("/") { fmt.ringSize(it, 2) }, fmt.ringSize(eu, 1))
    } ?: ""
    val date = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT, locale).format(Date(item.entity.createdAt))
    Card(
        modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .semantics(mergeDescendants = true) { stateDescription = "$main$holes$ring" },
    ) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            if (thumb != null) {
                Image(
                    thumb, contentDescription = stringResource(R.string.cd_thumbnail, name),
                    modifier = Modifier
                        .size(56.dp)
                        .clip(RoundedCornerShape(8.dp)),
                    contentScale = ContentScale.Crop,
                )
                Spacer(Modifier.size(12.dp))
            }
            Column(Modifier.weight(1f)) {
                Text(name, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(date, style = MaterialTheme.typography.bodySmall)
                Text(main + holes + ring, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            trailing()
        }
    }
}
