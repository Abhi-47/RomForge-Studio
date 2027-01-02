package com.romforge.studio.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.romforge.studio.data.PresetCatalog
import com.romforge.studio.ui.components.CodeBlockBox
import com.romforge.studio.ui.components.ForgeCard
import com.romforge.studio.ui.components.ForgeDropdown
import com.romforge.studio.ui.components.StatusPill
import com.romforge.studio.ui.theme.ForgeColors
import com.romforge.studio.vm.StudioUiState
import com.romforge.studio.vm.StudioViewModel

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun LabScreen(
    state: StudioUiState,
    vm: StudioViewModel,
) {
    var host by rememberSaveable(state.settings.daemonHost) { mutableStateOf(state.settings.daemonHost) }
    var port by rememberSaveable(state.settings.daemonPort) { mutableStateOf(state.settings.daemonPort.toString()) }
    var token by rememberSaveable(state.settings.daemonToken) { mutableStateOf(state.settings.daemonToken) }
    var startCmd by rememberSaveable(state.settings.chrootStartCmd) { mutableStateOf(state.settings.chrootStartCmd) }
    var thermalPause by rememberSaveable(state.settings.thermalPauseC) { mutableFloatStateOf(state.settings.thermalPauseC) }
    var minRamMb by rememberSaveable(state.settings.minAvailRamMb) { mutableFloatStateOf(state.settings.minAvailRamMb.toFloat()) }
    var swapTarget by rememberSaveable { mutableStateOf("recovery") }
    var swapSizeGb by rememberSaveable { mutableIntStateOf(16) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("8 GB Lab & Preflight", style = MaterialTheme.typography.headlineSmall)

        // Daemon Pairing & Watchdog Thresholds
        ForgeCard {
            Text("Chroot Daemon & RamWatchdog", style = MaterialTheme.typography.titleMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(value = host, onValueChange = { host = it }, label = { Text("Host") }, singleLine = true, modifier = Modifier.weight(1.4f))
                OutlinedTextField(value = port, onValueChange = { port = it }, label = { Text("Port") }, singleLine = true, modifier = Modifier.weight(0.7f))
            }
            OutlinedTextField(
                value = token,
                onValueChange = { token = it },
                label = { Text("Daemon Bearer Token") },
                visualTransformation = PasswordVisualTransformation(),
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = startCmd,
                onValueChange = { startCmd = it },
                label = { Text("Custom Root Start Command (leave blank for auto-discover)") },
                supportingText = { Text("Leave blank to auto-discover chroot across /proc & /data, or set custom su -c 'chroot ...'") },
                modifier = Modifier.fillMaxWidth(),
            )

            Text("Thermal Pause Threshold: ${thermalPause.toInt()}°C", style = MaterialTheme.typography.labelMedium)
            Slider(value = thermalPause, onValueChange = { thermalPause = it }, valueRange = 70f..92f)

            Text("Min Free RAM Guard Floor: ${minRamMb.toInt()} MB", style = MaterialTheme.typography.labelMedium)
            Slider(value = minRamMb, onValueChange = { minRamMb = it }, valueRange = 250f..1200f)

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = {
                        vm.updateSettings(
                            state.settings.copy(
                                daemonHost = host,
                                daemonPort = port.toIntOrNull() ?: 8790,
                                daemonToken = token,
                                chrootStartCmd = startCmd,
                                thermalPauseC = thermalPause,
                                minAvailRamMb = minRamMb.toInt(),
                            )
                        )
                    }
                ) { Text("Save") }
                if (state.hardware?.rootAvailable == true) {
                    OutlinedButton(onClick = { vm.pairTokenViaRoot() }) {
                        Text("Pair Token (Root)")
                    }
                }
            }
        }

        // Swapfile & zRAM Planner
        ForgeCard {
            Text("8 GB Swap & zRAM Planner", style = MaterialTheme.typography.titleMedium)
            Text(
                "Pick your build target & swap size to generate reviewable setup & cleanup scripts.",
                style = MaterialTheme.typography.bodyMedium,
                color = ForgeColors.TextMuted,
            )
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("kernel" to "Kernel", "recovery" to "TWRP", "rom" to "Full ROM").forEach { (id, lbl) ->
                    FilterChip(
                        selected = swapTarget == id,
                        onClick = {
                            swapTarget = id
                            swapSizeGb = when (id) {
                                "kernel" -> 8
                                "rom" -> 24
                                else -> 16
                            }
                        },
                        label = { Text(lbl) },
                    )
                }
            }
            ForgeDropdown(
                label = "Swapfile Size",
                items = PresetCatalog.swapSizeOptions,
                selectedLabel = PresetCatalog.swapSizeOptions.firstOrNull { it.id == swapSizeGb.toString() }?.label ?: "$swapSizeGb GB",
                itemLabel = { it.label },
                onSelect = { swapSizeGb = it.id.toIntOrNull() ?: 16 },
            )
            Button(
                onClick = { vm.loadSwapPlan(swapTarget, sizeGb = swapSizeGb) },
                enabled = !state.busyAction,
            ) { Text("Generate Swap Plan (${swapSizeGb}G)") }

            state.swapPlan?.let { plan ->
                Text(
                    "Recommended total swap: ${plan.recommendedTotalGb} GB (additional needed: ${plan.additionalGb} GB)",
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (plan.needsSwap) ForgeColors.AmberWarn else ForgeColors.EmeraldOk,
                )
                CodeBlockBox(title = "Setup Script (run with sudo in Ubuntu)", code = plan.setupScript, onCopied = { vm.showBanner(it) })
                CodeBlockBox(title = "Teardown Script", code = plan.teardownScript, onCopied = { vm.showBanner(it) })
            }
        }

        // ADB Device Probe
        ForgeCard {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text("Connected ADB Probe", style = MaterialTheme.typography.titleMedium)
                OutlinedButton(
                    onClick = { vm.probeAdbDeviceProps() },
                    enabled = state.health.online && !state.busyAction,
                ) { Text("Scan ADB") }
            }
            if (state.adbDetectedProps.isEmpty()) {
                Text(
                    "Tap Scan ADB when a target phone is connected to auto-fill its device preset.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = ForgeColors.TextMuted,
                )
            } else {
                val summary = state.adbDetectedProps.entries.joinToString("\n") { "${it.key}=${it.value}" }
                CodeBlockBox(title = "Detected ADB Props", code = summary, onCopied = { vm.showBanner(it) })
            }
        }

        // Toolchain Preflight Audit
        ForgeCard {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text("Toolchain Preflight Audit", style = MaterialTheme.typography.titleMedium)
                OutlinedButton(onClick = { vm.refreshAll() }) { Text("Re-scan") }
            }
            val pf = state.preflight
            if (pf == null) {
                Text(
                    "Connect Ubuntu engine to scan clang, lld, gcc, java, repo, box64, and qemu-x86_64.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = ForgeColors.TextMuted,
                )
            } else {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    pf.tools.entries.sortedBy { it.key }.forEach { (tool, ok) ->
                        StatusPill(
                            label = tool,
                            color = if (ok) ForgeColors.EmeraldOk else ForgeColors.CrimsonErr,
                        )
                    }
                }
                if (pf.kernelAptCommand.isNotBlank()) {
                    Button(
                        onClick = { vm.autoInstallMissingModules("kernel") },
                        enabled = !state.busyAction,
                    ) { Text("Auto-Install Kernel Modules") }
                    CodeBlockBox(title = "Kernel Dependencies (apt)", code = pf.kernelAptCommand, onCopied = { vm.showBanner(it) })
                }
                if (pf.romAptCommand.isNotBlank()) {
                    OutlinedButton(
                        onClick = { vm.autoInstallMissingModules("rom") },
                        enabled = !state.busyAction,
                    ) { Text("Auto-Install All ROM Modules") }
                    CodeBlockBox(title = "Full ROM Dependencies (apt)", code = pf.romAptCommand, onCopied = { vm.showBanner(it) })
                }
                if (pf.repoHint.isNotBlank()) {
                    CodeBlockBox(title = "Install Google repo tool", code = pf.repoHint, onCopied = { vm.showBanner(it) })
                }
            }
        }

        Spacer(Modifier.height(24.dp))
    }
}
