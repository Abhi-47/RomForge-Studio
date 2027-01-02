package com.romforge.studio.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Build
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Science
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.romforge.studio.ui.components.CodeBlockBox
import com.romforge.studio.ui.components.ForgeCard
import com.romforge.studio.ui.components.MetricBar
import com.romforge.studio.ui.components.QuickActionTile
import com.romforge.studio.ui.components.StatusPill
import com.romforge.studio.ui.theme.ForgeColors
import com.romforge.studio.vm.ForgeTab
import com.romforge.studio.vm.StudioUiState
import com.romforge.studio.vm.StudioViewModel

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DashboardScreen(
    state: StudioUiState,
    vm: StudioViewModel,
) {
    val tele = state.telemetry
    val mem = tele.memory
    val ramFrac = if (mem.memTotalMb > 0) mem.memUsedMb.toFloat() / mem.memTotalMb else 0f
    val swapFrac = if (mem.swapTotalMb > 0) mem.swapUsedMb.toFloat() / mem.swapTotalMb else 0f
    val diskFrac = (tele.diskUsedPct / 100.0).toFloat()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column {
                Text("RomForge Studio", style = MaterialTheme.typography.headlineSmall)
                Text(
                    "${state.hardware?.brand ?: "Android"} ${state.hardware?.device ?: ""} · ${tele.arch.ifBlank { "aarch64" }}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = ForgeColors.TextMuted,
                )
            }
            StatusPill(
                label = if (state.health.online) "Engine Online" else "Engine Offline",
                color = if (state.health.online) ForgeColors.EmeraldOk else ForgeColors.AmberWarn,
            )
        }

        // Quick-Start 1-Tap Tiles
        ForgeCard {
            Text("Quick Actions", style = MaterialTheme.typography.titleMedium)
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                QuickActionTile(
                    title = "Custom ROM",
                    subtitle = "10 ROMs · Cloud / 8GB",
                    icon = Icons.Rounded.Build,
                    accent = ForgeColors.CyanAccent,
                    onClick = { vm.openPipeline(1) },
                    modifier = Modifier.weight(1f),
                )
                QuickActionTile(
                    title = "Kernel + KSU",
                    subtitle = "LLVM · AnyKernel3",
                    icon = Icons.Rounded.Memory,
                    accent = ForgeColors.EmeraldOk,
                    onClick = { vm.openPipeline(0) },
                    modifier = Modifier.weight(1f),
                )
            }
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                QuickActionTile(
                    title = "TWRP / Fox",
                    subtitle = "${state.discoveredTrees.size} tree(s) ready",
                    icon = Icons.Rounded.Security,
                    accent = ForgeColors.AmberWarn,
                    onClick = { vm.openPipeline(2) },
                    modifier = Modifier.weight(1f),
                )
                QuickActionTile(
                    title = "Swap & Lab",
                    subtitle = "8GB RAM + CI Cloud",
                    icon = if (state.health.online) Icons.Rounded.Science else Icons.Rounded.Cloud,
                    accent = ForgeColors.CyanAccent,
                    onClick = { vm.selectTab(if (state.health.online) ForgeTab.LAB else ForgeTab.CLOUD) },
                    modifier = Modifier.weight(1f),
                )
            }
        }

        // Chroot Engine Bridge Card
        ForgeCard(
            borderColor = if (state.health.online) ForgeColors.EmeraldOk.copy(alpha = 0.45f) else ForgeColors.AmberWarn.copy(alpha = 0.45f),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Ubuntu Build Engine Bridge", style = MaterialTheme.typography.titleMedium)
                OutlinedButton(onClick = { vm.refreshAll() }) {
                    Icon(Icons.Rounded.Refresh, contentDescription = null)
                    Text(" Refresh", modifier = Modifier.padding(start = 4.dp))
                }
            }
            Text(
                if (state.health.online) {
                    "Connected to ${state.settings.baseUrl} (v${state.health.version}). " +
                        if (state.settings.daemonToken.isBlank()) "Auth token missing — pair in Lab."
                        else "Bearer token paired."
                } else {
                    "Start the Ubuntu chroot daemon to run local Kernel/ROM builds & live RamWatchdog, or use Cloud tab directly."
                },
                style = MaterialTheme.typography.bodyMedium,
                color = ForgeColors.TextMuted,
            )
            if (!state.health.online || state.settings.daemonToken.isBlank()) {
                var quickToken by rememberSaveable { mutableStateOf("") }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (state.hardware?.rootAvailable == true) {
                        Button(
                            onClick = { vm.launchEngineAndPairViaRoot() },
                            enabled = !state.busyAction,
                        ) {
                            Icon(Icons.Rounded.PlayArrow, contentDescription = null)
                            Text(if (state.health.online) " Pair Token (Root)" else " Start & Pair (Root)")
                        }
                    }
                    OutlinedButton(onClick = { vm.selectTab(ForgeTab.LAB) }) {
                        Icon(Icons.Rounded.Security, contentDescription = null)
                        Text(" Lab / Pair")
                    }
                }
                if (state.health.online && state.settings.daemonToken.isBlank()) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        OutlinedTextField(
                            value = quickToken,
                            onValueChange = { quickToken = it },
                            label = { Text("Or paste daemon token") },
                            visualTransformation = PasswordVisualTransformation(),
                            singleLine = true,
                            modifier = Modifier.weight(1f),
                        )
                        Button(
                            onClick = { vm.updateSettings(state.settings.copy(daemonToken = quickToken)) },
                            enabled = quickToken.trim().length >= 20,
                        ) { Text("Pair") }
                    }
                }
                CodeBlockBox(
                    title = if (state.health.online) "Get token inside Ubuntu terminal" else "Or start inside Ubuntu chroot terminal",
                    code = if (state.health.online) {
                        "/home/ubuntu/logs/romforge/engine/romforge_ctl.sh token"
                    } else {
                        "/home/ubuntu/logs/romforge/engine/romforge_ctl.sh start && /home/ubuntu/logs/romforge/engine/romforge_ctl.sh token"
                    },
                    onCopied = { vm.showBanner(it) },
                )
            }
        }

        // 8 GB Live Hardware Telemetry Card
        ForgeCard {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("8 GB Hardware Telemetry", style = MaterialTheme.typography.titleMedium)
                Text(
                    "${tele.cpuCores} cores · ${if (tele.socTempC > 0) "${tele.socTempC}°C" else "temp n/a"}",
                    style = MaterialTheme.typography.labelMedium,
                    color = if (tele.socTempC >= 80) ForgeColors.CrimsonErr else ForgeColors.CyanAccent,
                )
            }
            MetricBar(
                label = "RAM (${mem.memAvailableMb} MB free)",
                detail = "${mem.memUsedMb} / ${mem.memTotalMb} MB",
                fraction = ramFrac,
                barColor = if (mem.memAvailableMb < 600) ForgeColors.CrimsonErr else ForgeColors.CyanAccent,
            )
            MetricBar(
                label = "Swap / zRAM",
                detail = if (mem.swapTotalMb > 0) "${mem.swapUsedMb} / ${mem.swapTotalMb} MB" else "0 MB active (Add in Lab)",
                fraction = swapFrac,
                barColor = if (mem.swapTotalMb < 4096) ForgeColors.AmberWarn else ForgeColors.EmeraldOk,
            )
            MetricBar(
                label = "Workspace Storage",
                detail = "${tele.diskFreeGb} GB free / ${tele.diskTotalGb} GB",
                fraction = diskFrac,
                barColor = if (tele.diskFreeGb < 40.0) ForgeColors.AmberWarn else ForgeColors.EmeraldOk,
            )
            if (tele.psiMemFullAvg10 > 0.0 || tele.loadAvg1 > 0.0) {
                Text(
                    "Load 1m: ${tele.loadAvg1} · PSI Memory Full: ${tele.psiMemFullAvg10}%",
                    style = MaterialTheme.typography.bodySmall,
                    color = ForgeColors.TextMuted,
                )
            }
        }

        // 8 GB Survival Profile Selector
        ForgeCard {
            Text("8 GB Survival Strategy", style = MaterialTheme.typography.titleMedium)
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                listOf(
                    "conservative_8gb" to "Conservative 8GB",
                    "balanced_8gb" to "Balanced",
                    "extreme_aosp_8gb" to "Extreme AOSP (-j1)",
                    "cloud_only" to "Cloud Offload",
                ).forEach { (id, label) ->
                    FilterChip(
                        selected = state.settings.survivalProfile == id,
                        onClick = { vm.updateSettings(state.settings.copy(survivalProfile = id)) },
                        label = { Text(label) },
                    )
                }
            }
        }

        // Discovered Local Device Trees (e.g. twrp_device_motorola_eqe)
        if (state.discoveredTrees.isNotEmpty()) {
            ForgeCard {
                Text("Detected Local Device Trees", style = MaterialTheme.typography.titleMedium)
                state.discoveredTrees.forEach { tree ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(tree.name, style = MaterialTheme.typography.titleMedium, color = ForgeColors.CyanAccent)
                            Text(
                                "${tree.arch} · platform=${tree.platform.ifBlank { "n/a" }} · A/B=${tree.abUpdater} · test_tree=${tree.hasTestScript}",
                                style = MaterialTheme.typography.bodySmall,
                                color = ForgeColors.TextMuted,
                            )
                            Text(tree.path, style = MaterialTheme.typography.bodySmall, color = ForgeColors.TextMuted)
                        }
                        OutlinedButton(onClick = { vm.inspectTree(tree.path) }) {
                            Text("Inspect")
                        }
                    }
                }
                if (state.inspectedTreeJson.isNotBlank()) {
                    CodeBlockBox(
                        title = "Tree Inspection Details",
                        code = state.inspectedTreeJson,
                        onCopied = { vm.showBanner(it) },
                    )
                }
            }
        }

        // Recent Jobs Summary
        if (state.jobs.isNotEmpty()) {
            ForgeCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("Recent Build Jobs", style = MaterialTheme.typography.titleMedium)
                    OutlinedButton(onClick = { vm.selectTab(ForgeTab.CONSOLE) }) {
                        Text("Open Console")
                    }
                }
                state.jobs.take(3).forEach { job ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(job.title, style = MaterialTheme.typography.bodyMedium)
                            Text(job.statusReason.ifBlank { job.kind }, style = MaterialTheme.typography.bodySmall, color = ForgeColors.TextMuted)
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
                }
            }
        }
    }
}
