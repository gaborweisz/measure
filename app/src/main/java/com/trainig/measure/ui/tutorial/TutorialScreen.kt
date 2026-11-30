package com.trainig.measure.ui.tutorial

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.background
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.trainig.measure.R
import com.trainig.measure.data.SettingsRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class TutorialViewModel @Inject constructor(private val settings: SettingsRepository) : ViewModel() {
    fun markSeen() = viewModelScope.launch { settings.setTutorialSeen(true) }
}

private data class Step(val title: Int, val body: Int)

/** One-time tutorial: card as reference, plain paper, straight-down shot. */
@Composable
fun TutorialScreen(onDone: () -> Unit, vm: TutorialViewModel = hiltViewModel()) {
    val steps = listOf(
        Step(R.string.tutorial_step1_title, R.string.tutorial_step1_body),
        Step(R.string.tutorial_step2_title, R.string.tutorial_step2_body),
        Step(R.string.tutorial_step3_title, R.string.tutorial_step3_body),
    )
    val pager = rememberPagerState { steps.size }
    val scope = rememberCoroutineScope()
    val finish = { vm.markSeen(); onDone() }
    Surface(Modifier.fillMaxSize()) {
        Column(Modifier.systemBarsPadding().padding(16.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = finish) { Text(stringResource(R.string.tutorial_skip)) }
            }
            HorizontalPager(state = pager, modifier = Modifier.weight(1f)) { page ->
                Column(
                    Modifier
                        .fillMaxSize()
                        .padding(8.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
                ) {
                    Illustration(page)
                    Text(stringResource(steps[page].title), style = MaterialTheme.typography.headlineSmall)
                    Text(stringResource(steps[page].body), style = MaterialTheme.typography.bodyLarge)
                }
            }
            Row(
                Modifier.fillMaxWidth().padding(vertical = 16.dp),
                horizontalArrangement = Arrangement.Center,
            ) {
                repeat(steps.size) { i ->
                    Spacer(
                        Modifier
                            .padding(4.dp)
                            .size(8.dp)
                            .background(
                                if (i == pager.currentPage) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                                CircleShape,
                            )
                    )
                }
            }
            Button(
                onClick = {
                    if (pager.currentPage < steps.size - 1) scope.launch { pager.animateScrollToPage(pager.currentPage + 1) } else finish()
                },
                modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
            ) {
                Text(stringResource(if (pager.currentPage < steps.size - 1) R.string.tutorial_next else R.string.tutorial_done))
            }
        }
    }
}

/** Simple vector illustrations: card + object on paper, seen from above. */
@Composable
private fun Illustration(page: Int) {
    val primary = MaterialTheme.colorScheme.primary
    Canvas(
        Modifier
            .fillMaxWidth()
            .aspectRatio(1.6f)
    ) {
        val w = size.width
        val h = size.height
        drawRoundRect(Color(0xFFF5F5F5), Offset(w * 0.05f, h * 0.08f), Size(w * 0.9f, h * 0.84f), CornerRadius(8f))
        val cardW = w * 0.38f
        val cardH = cardW / 1.586f
        drawRoundRect(primary, Offset(w * 0.1f, h * 0.5f - cardH / 2), Size(cardW, cardH), CornerRadius(cardW * 0.04f))
        drawRoundRect(Color.White.copy(alpha = 0.5f), Offset(w * 0.13f, h * 0.5f - cardH * 0.1f), Size(cardW * 0.4f, cardH * 0.12f), CornerRadius(4f))
        val cx = w * 0.72f
        val cy = h * 0.5f
        val r = h * 0.22f
        drawRoundRect(Color(0xFF37474F), Offset(cx - r, cy - r), Size(2 * r, 2 * r), CornerRadius(r * 0.15f))
        drawCircle(Color(0xFFF5F5F5), r * 0.35f, Offset(cx, cy))
        when (page) {
            1 -> drawLine(Color(0xFF2E7D32), Offset(w * 0.1f + cardW + 6f, cy), Offset(cx - r - 6f, cy), strokeWidth = 4f)
            2 -> {
                drawCircle(primary, h * 0.42f, Offset(w * 0.5f, h * 0.5f), style = Stroke(width = 3f))
                drawCircle(Color(0xFF2E7D32), 10f, Offset(w * 0.5f, h * 0.5f))
            }
        }
    }
}
