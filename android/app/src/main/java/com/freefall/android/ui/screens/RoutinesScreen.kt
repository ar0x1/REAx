package com.freefall.android.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.freefall.android.protocol.RoutinePlan
import com.freefall.android.ui.components.Arq0nEmptyState
import com.freefall.android.ui.components.Arq0nIconTile
import com.freefall.android.ui.components.Arq0nPanel
import com.freefall.android.ui.components.Arq0nPrimaryButton
import com.freefall.android.ui.components.Arq0nSecondaryButton
import com.freefall.android.ui.theme.Arq0nSpacing
import com.freefall.android.ui.theme.Arq0nTokens

@Composable
fun RoutinesScreen(
    routines: List<RoutinePlan>,
    pendingCandidate: RoutinePlan?,
    onApproveCandidate: () -> Unit,
    onDismissCandidate: () -> Unit,
    onRunRoutine: (RoutinePlan) -> Unit,
    onDeleteRoutine: (RoutinePlan) -> Unit,
) {
    val c = Arq0nTokens.colors
    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(c.canvas)
            .padding(horizontal = Arq0nSpacing.lg),
        verticalArrangement = Arrangement.spacedBy(Arq0nSpacing.md),
        contentPadding = PaddingValues(vertical = Arq0nSpacing.lg),
    ) {
        item {
            Column {
                Text("Saved", style = MaterialTheme.typography.headlineMedium)
                Spacer(Modifier.height(4.dp))
                Text(
                    if (routines.isEmpty()) "Your one-tap shortcuts" else "${routines.size} shortcuts ready",
                    style = MaterialTheme.typography.bodySmall,
                    color = c.textMuted,
                )
            }
        }

        if (pendingCandidate != null) {
            item {
                Arq0nPanel(
                    borderColor = c.accent.copy(alpha = 0.5f),
                    backgroundColor = c.accentMuted,
                ) {
                    Text("Save this shortcut?", style = MaterialTheme.typography.bodySmall, color = c.accent)
                    Spacer(Modifier.height(6.dp))
                    Text(pendingCandidate.request, style = MaterialTheme.typography.titleMedium)
                    Text(
                        "${pendingCandidate.steps.size} steps • ${pendingCandidate.target}",
                        style = MaterialTheme.typography.bodySmall,
                        color = c.textMuted,
                    )
                    Spacer(Modifier.height(16.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Arq0nPrimaryButton(text = "Save", onClick = onApproveCandidate, modifier = Modifier.weight(1f))
                        Arq0nSecondaryButton(text = "Skip", onClick = onDismissCandidate, modifier = Modifier.weight(1f))
                    }
                }
            }
        }

        if (routines.isEmpty()) {
            item {
                Arq0nEmptyState(
                    icon = Icons.Rounded.AutoAwesome,
                    title = "No shortcuts yet",
                    subtitle = "Complete a task once and ARQ0N will offer to save it here.",
                )
            }
        } else {
            items(routines, key = { "${it.target}:${it.request}" }) { plan ->
                Arq0nPanel(
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Arq0nIconTile(
                            icon = Icons.Rounded.Bolt,
                            tint = c.accent,
                            containerColor = c.accentMuted,
                            size = 40.dp,
                        )
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(plan.request, style = MaterialTheme.typography.titleMedium)
                            Text(
                                "${plan.steps.size} steps",
                                style = MaterialTheme.typography.bodySmall,
                                color = c.textMuted,
                            )
                        }
                        Surface(
                            onClick = { onRunRoutine(plan) },
                            shape = CircleShape,
                            color = c.accent,
                            modifier = Modifier.size(38.dp),
                        ) {
                            Icon(
                                Icons.Rounded.PlayArrow,
                                contentDescription = "Run",
                                tint = c.onAccent,
                                modifier = Modifier.padding(8.dp),
                            )
                        }
                        IconButton(onClick = { onDeleteRoutine(plan) }) {
                            Icon(Icons.Rounded.DeleteOutline, contentDescription = "Delete", tint = c.textMuted)
                        }
                    }
                }
            }
        }
    }
}
