package com.trainig.measure.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.trainig.measure.R

val OkGreen = Color(0xFF2E7D32)
val WarnAmber = Color(0xFFF9A825)

/** Check badge: icon + text, never colour alone (accessibility). */
@Composable
fun CheckBadge(label: String, ok: Boolean, modifier: Modifier = Modifier) {
    val desc = if (ok) stringResource(R.string.cd_check_ok, label) else stringResource(R.string.cd_check_fail, label)
    Row(
        modifier = modifier
            .heightIn(min = 32.dp)
            .background(if (ok) OkGreen.copy(alpha = 0.9f) else Color.Black.copy(alpha = 0.6f), RoundedCornerShape(16.dp))
            .padding(horizontal = 10.dp, vertical = 4.dp)
            .semantics(mergeDescendants = true) { contentDescription = desc },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Icon(
            if (ok) Icons.Filled.CheckCircle else Icons.Filled.ErrorOutline,
            contentDescription = null,
            tint = if (ok) Color.White else WarnAmber,
            modifier = Modifier.size(18.dp),
        )
        Text(label, color = Color.White, style = MaterialTheme.typography.labelLarge)
    }
}
