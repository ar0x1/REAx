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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.freefall.android.protocol.RoutinePlan
import com.freefall.android.ui.components.Arq0nEmptyState
import com.freefall.android.ui.components.Arq0nPanel
import com.freefall.android.ui.components.Arq0nPrimaryButton
import com.freefall.android.ui.components.Arq0nSecondaryButton
import com.freefall.android.ui.components.Arq0nSectionLabel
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
            .padding(horizontal = Arq0nSpacing.lg, vertical = Arq0nSpacing.md),
        verticalArrangement = Arrangement.spacedBy(Arq0nSpacing.md),
    ) {
        item {
            Text("Workflows", style = MaterialTheme.typography.headlineSmall)
            Spacer(Modifier.height(4.dp))
            Text(
                "Saved workflows store semantic roles and labels only — never coordinates, element IDs, or password text.",
                style = MaterialTheme.typography.bodySmall,
            )
            Spacer(Modifier.height(Arq0nSpacing.md))
            Arq0nSectionLabel(title = "Saved Library", trailing = "${routines.size} TOTAL")
        }

        if (pendingCandidate != null) {
            item {
                Arq0nPanel(
                    borderColor = c.accent,
                    backgroundColor = c.accentMuted,
                ) {
                    Text(
                        "REVIEW CANDIDATE",
                        style = MaterialTheme.typography.labelSmall,
                        color = c.accent,
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(pendingCandidate.request, style = MaterialTheme.typography.titleMedium)
                    Text("Target: ${pendingCandidate.target}", style = MaterialTheme.typography.bodySmall)
                    Spacer(Modifier.height(8.dp))
                    pendingCandidate.steps.forEachIndexed { idx, step ->
                        Text(
                            "${idx + 1}. ${step.action} ${step.role.orEmpty()} \"${step.label.orEmpty()}\"",
                            style = MaterialTheme.typography.bodySmall,
                            color = c.textPrimary,
                        )
                    }
                    Spacer(Modifier.height(12.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Arq0nPrimaryButton(text = "Save Workflow", onClick = onApproveCandidate)
                        Arq0nSecondaryButton(text = "Dismiss", onClick = onDismissCandidate)
                    }
                }
            }
        }

        if (routines.isEmpty()) {
            item {
                Arq0nEmptyState(
                    title = "No saved workflows yet",
                    subtitle = "Complete actions in Private Mode to propose reusable workflows for ARQ0N, then approve them here.",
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
                        Column(modifier = Modifier.weight(1f)) {
                            Text(plan.request, style = MaterialTheme.typography.titleMedium)
                            Spacer(Modifier.height(2.dp))
                            Text(
                                "${plan.target} • ${plan.steps.size} STEPS",
                                style = MaterialTheme.typography.labelSmall,
                                color = c.textMuted,
                            )
                        }
                        IconButton(onClick = { onRunRoutine(plan) }) {
                            Icon(Icons.Rounded.PlayArrow, contentDescription = "Run workflow", tint = c.accent)
                        }
                        IconButton(onClick = { onDeleteRoutine(plan) }) {
                            Icon(Icons.Rounded.Delete, contentDescription = "Delete workflow", tint = c.textSecondary)
                        }
                    }
                }
            }
        }
    }
}
