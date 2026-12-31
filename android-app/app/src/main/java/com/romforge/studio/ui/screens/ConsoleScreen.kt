package com.romforge.studio.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.romforge.studio.ui.components.ForgeCard
import com.romforge.studio.ui.components.StatusPill
import com.romforge.studio.ui.theme.ForgeColors
import com.romforge.studio.vm.StudioUiState
import com.romforge.studio.vm.StudioViewModel

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ConsoleScreen(
    state: StudioUiState,
    vm: StudioViewModel,
) {
    var filterText by rememberSaveable { mutableStateOf("") }
    val selectedJob = state.jobs.firstOrNull { it.jobId == state.selectedJobId }
    val filteredLines = if (filterText.isBlank()) {
        state.consoleLines
    } else {
        state.consoleLines.filter { it.contains(filterText, ignoreCase = true) }
    }
    val listState = rememberLazyListState()

    LaunchedEffect(filteredLines.size) {
        if (filteredLines.isNotEmpty()) {
            listState.scrollToItem(filteredLines.lastIndex)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("Build Console & Watchdog", style = MaterialTheme.typography.headlineSmall)
            OutlinedButton(onClick = { vm.refreshAll() }) {
                Icon(Icons.Rounded.Refresh, contentDescription = null)
                Text(" Sync")
            }
        }

        if (state.jobs.isNotEmpty()) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                state.jobs.take(6).forEach { job ->
                    FilterChip(
                        selected = job.jobId == state.selectedJobId,
                        onClick = { vm.selectJob(job.jobId) },
                        label = { Text("${job.kind}: ${job.jobId.take(6)}") },
                    )
                }
            }
        }

        selectedJob?.let { job ->
            ForgeCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(job.title, style = MaterialTheme.typography.titleMedium)
                        Text(job.statusReason, style = MaterialTheme.typography.bodySmall, color = ForgeColors.TextMuted)
                    }
                    StatusPill(
                        label = job.status.uppercase(),
                        color = when (job.status) {
                            "completed" -> ForgeColors.EmeraldOk
                            "failed", "cancelled" -> ForgeColors.CrimsonErr
                            "running" -> ForgeColors.CyanAccent
                            else -> ForgeColors.AmberWarn
                        },
                    )
                }
                val isActiveJob = job.status in setOf("running", "paused_ram", "paused_thermal", "paused_manual")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = { vm.controlSelectedJob("pause") },
                        enabled = isActiveJob && job.status == "running",
                    ) {
                        Icon(Icons.Rounded.Pause, contentDescription = null)
                        Text(" Pause")
                    }
                    OutlinedButton(
                        onClick = { vm.controlSelectedJob("resume") },
                        enabled = isActiveJob && job.status != "running",
                    ) {
                        Icon(Icons.Rounded.PlayArrow, contentDescription = null)
                        Text(" Resume")
                    }
                    Button(
                        onClick = { vm.controlSelectedJob("cancel") },
                        enabled = isActiveJob,
                        colors = ButtonDefaults.buttonColors(containerColor = ForgeColors.CrimsonErr),
                    ) {
                        Icon(Icons.Rounded.Stop, contentDescription = null)
                        Text(" Stop")
                    }
                }
                if (job.artifacts.isNotEmpty()) {
                    Text("Artifacts:", style = MaterialTheme.typography.labelMedium, color = ForgeColors.EmeraldOk)
                    job.artifacts.forEach { art ->
                        Text("• $art", style = MaterialTheme.typography.bodySmall, color = ForgeColors.CyanAccent)
                    }
                }
            }
        }

        OutlinedTextField(
            value = filterText,
            onValueChange = { filterText = it },
            label = { Text("Filter logs (e.g. error, STAGE, RAM-GUARD)") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .heightIn(min = 180.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(ForgeColors.Obsidian)
                .padding(10.dp),
        ) {
            if (filteredLines.isEmpty()) {
                Text(
                    "No log lines yet. Start a Kernel/Recovery/ROM job in Pipelines.",
                    style = MaterialTheme.typography.bodySmall,
                    color = ForgeColors.TextMuted,
                )
            } else {
                LazyColumn(state = listState, modifier = Modifier.fillMaxSize()) {
                    items(filteredLines) { line ->
                        val color = when {
                            line.contains("ERROR", ignoreCase = true) || line.contains("failed", ignoreCase = true) -> ForgeColors.CrimsonErr
                            line.contains("[RAM-GUARD]") || line.contains("WARN") -> ForgeColors.AmberWarn
                            line.contains("[STAGE]") || line.contains("[ARTIFACT]") -> ForgeColors.CyanAccent
                            else -> ForgeColors.TextPrimary
                        }
                        Text(
                            text = line,
                            style = MaterialTheme.typography.bodySmall,
                            fontFamily = FontFamily.Monospace,
                            color = color,
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                        )
                    }
                }
            }
        }
    }
}
