package com.freefall.android.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.freefall.android.protocol.RoutinePlan
import com.freefall.android.ui.theme.CardBg
import com.freefall.android.ui.theme.CardBorder
import com.freefall.android.ui.theme.SkyAccent

@Composable
fun RoutinesScreen(
    routines: List<RoutinePlan>,
    pendingCandidate: RoutinePlan?,
    onApproveCandidate: () -> Unit,
    onDismissCandidate: () -> Unit,
    onRunRoutine: (RoutinePlan) -> Unit,
    onDeleteRoutine: (RoutinePlan) -> Unit,
) {
    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Text("Saved Routines", style = MaterialTheme.typography.headlineSmall)
            Text(
                "Review candidate routines from completed tasks before saving. Saved routines store roles and labels only — never coordinates, element IDs, or password text.",
                style = MaterialTheme.typography.bodySmall,
            )
        }

        if (pendingCandidate != null) {
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = CardBg),
                    border = BorderStroke(1.5.dp, SkyAccent),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Text("Review Candidate", style = MaterialTheme.typography.titleMedium, color = SkyAccent)
                        Spacer(Modifier.height(4.dp))
                        Text(pendingCandidate.request, style = MaterialTheme.typography.bodyMedium)
                        Text("Target: ${pendingCandidate.target}", style = MaterialTheme.typography.bodySmall)
                        Spacer(Modifier.height(8.dp))
                        pendingCandidate.steps.forEachIndexed { idx, step ->
                            Text(
                                "${idx + 1}. ${step.action} ${step.role.orEmpty()} \"${step.label.orEmpty()}\"",
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                        Spacer(Modifier.height(12.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(onClick = onApproveCandidate) { Text("Save Routine") }
                            OutlinedButton(onClick = onDismissCandidate) { Text("Dismiss") }
                        }
                    }
                }
            }
        }

        if (routines.isEmpty()) {
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = CardBg),
                    border = BorderStroke(1.dp, CardBorder),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Text("No saved routines yet", style = MaterialTheme.typography.titleMedium)
                        Spacer(Modifier.height(4.dp))
                        Text(
                            "Run actions in Private mode to generate reusable routine candidates, then review and save them here.",
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
            }
        } else {
            items(routines, key = { "${it.target}:${it.request}" }) { plan ->
                Card(
                    colors = CardDefaults.cardColors(containerColor = CardBg),
                    border = BorderStroke(1.dp, CardBorder),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(plan.request, style = MaterialTheme.typography.titleMedium)
                            Text("${plan.target} • ${plan.steps.size} steps", style = MaterialTheme.typography.bodySmall)
                        }
                        IconButton(onClick = { onRunRoutine(plan) }) {
                            Icon(Icons.Rounded.PlayArrow, contentDescription = "Run", tint = SkyAccent)
                        }
                        IconButton(onClick = { onDeleteRoutine(plan) }) {
                            Icon(Icons.Rounded.Delete, contentDescription = "Delete")
                        }
                    }
                }
            }
        }
    }
}
