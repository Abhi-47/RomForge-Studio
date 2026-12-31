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
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.romforge.studio.ui.components.CodeBlockBox
import com.romforge.studio.ui.components.ForgeCard
import com.romforge.studio.ui.components.StatusPill
import com.romforge.studio.ui.theme.ForgeColors
import com.romforge.studio.vm.StudioUiState
import com.romforge.studio.vm.StudioViewModel
import org.json.JSONObject

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PipelinesScreen(
    state: StudioUiState,
    vm: StudioViewModel,
) {
    var modeIdx by rememberSaveable { mutableIntStateOf(0) }
    val pipelineLabels = listOf("Kernel + KSU", "Custom ROM", "TWRP Recovery", "Tree Wizard")

    // Kernel inputs
    var kCodename by rememberSaveable { mutableStateOf("eqe") }
    var kRepo by rememberSaveable { mutableStateOf("") }
    var kBranch by rememberSaveable { mutableStateOf("main") }
    var kLocalDir by rememberSaveable { mutableStateOf("") }
    var kDefconfig by rememberSaveable { mutableStateOf("gki_defconfig") }
    var ksuMode by rememberSaveable { mutableStateOf("kernelsu_next") }
    var kAnyKernel by rememberSaveable { mutableStateOf(true) }

    // Custom ROM inputs
    var rCodename by rememberSaveable { mutableStateOf("eqe") }
    var rFlavor by rememberSaveable { mutableStateOf("lineage-22.1") }
    var rTarget by rememberSaveable { mutableStateOf("bacon") }
    var rExecMode by rememberSaveable { mutableStateOf("cloud_github") }
    var rRoomservice by rememberSaveable { mutableStateOf("") }
    var rForceLocal by rememberSaveable { mutableStateOf(false) }

    // Recovery inputs
    var recTreePath by rememberSaveable {
        mutableStateOf(state.discoveredTrees.firstOrNull()?.path ?: "/home/ubuntu/logs/twrp_device_motorola_eqe")
    }
    var recFlavor by rememberSaveable { mutableStateOf("twrp-14.1") }
    var recMode by rememberSaveable { mutableStateOf("preflight_only") }

    // Device Tree Scaffolder inputs
    var tCodename by rememberSaveable { mutableStateOf((state.hardware?.device ?: "").ifBlank { "eqe" }) }
    var tBrand by rememberSaveable { mutableStateOf((state.hardware?.brand ?: "").ifBlank { "motorola" }) }
    var tModel by rememberSaveable { mutableStateOf((state.hardware?.model ?: "").ifBlank { "Motorola Device" }) }
    var tPlatform by rememberSaveable { mutableStateOf((state.hardware?.board ?: "").ifBlank { "crow" }) }
    var tWriteWorkspace by rememberSaveable { mutableStateOf(true) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("Build Pipelines", style = MaterialTheme.typography.headlineSmall)

        if (!state.health.online) {
            ForgeCard(borderColor = ForgeColors.AmberWarn.copy(alpha = 0.5f)) {
                Text(
                    "Ubuntu chroot daemon is offline — start it from Forge tab (or ./romforge_ctl.sh start) to preview plans and run local/SSH builds.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = ForgeColors.AmberWarn,
                )
            }
        }

        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            pipelineLabels.forEachIndexed { idx, label ->
                FilterChip(
                    selected = modeIdx == idx,
                    onClick = { modeIdx = idx },
                    label = { Text(label) },
                )
            }
        }

        when (modeIdx) {
            0 -> ForgeCard {
                Text("Android Kernel + KernelSU + AnyKernel3", style = MaterialTheme.typography.titleMedium)
                Text(
                    "Compiles natively on aarch64 8 GB RAM using LLVM=1 with ThinLTO disabled & RamWatchdog.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = ForgeColors.TextMuted,
                )
                OutlinedTextField(value = kCodename, onValueChange = { kCodename = it }, label = { Text("Device Codename") }, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = kDefconfig, onValueChange = { kDefconfig = it }, label = { Text("Defconfig (e.g. vendor/crow_GKI.config)") }, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = kRepo, onValueChange = { kRepo = it }, label = { Text("Kernel Git Repo URL (optional if local path set)") }, modifier = Modifier.fillMaxWidth())
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = kBranch, onValueChange = { kBranch = it }, label = { Text("Branch") }, modifier = Modifier.weight(1f))
                    OutlinedTextField(value = kLocalDir, onValueChange = { kLocalDir = it }, label = { Text("Or Local Source Dir") }, modifier = Modifier.weight(1.5f))
                }
                Text("KernelSU Integration", style = MaterialTheme.typography.labelMedium, color = ForgeColors.TextMuted)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("none" to "None", "kernelsu" to "KernelSU", "kernelsu_next" to "KernelSU-Next").forEach { (id, lbl) ->
                        FilterChip(selected = ksuMode == id, onClick = { ksuMode = id }, label = { Text(lbl) })
                    }
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("Package AnyKernel3 flashable ZIP", style = MaterialTheme.typography.bodyMedium)
                    Switch(checked = kAnyKernel, onCheckedChange = { kAnyKernel = it })
                }
                val kPayload = {
                    JSONObject()
                        .put("codename", kCodename)
                        .put("defconfig", kDefconfig)
                        .put("repo_url", kRepo)
                        .put("branch", kBranch)
                        .put("local_source_dir", kLocalDir)
                        .put("enable_ksu", ksuMode)
                        .put("package_anykernel3", kAnyKernel)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = { vm.previewOrStartBuild("/api/builds/kernel/plan", kPayload(), startJob = false) },
                        enabled = state.health.online && !state.busyAction,
                    ) {
                        Text("Dry-Run Plan")
                    }
                    Button(
                        onClick = { vm.previewOrStartBuild("/api/builds/kernel/start", kPayload(), startJob = true) },
                        enabled = state.health.online && !state.busyAction,
                    ) {
                        Text("Build Kernel")
                    }
                }
            }

            1 -> ForgeCard {
                Text("Full Custom ROM From Source", style = MaterialTheme.typography.titleMedium)
                Text(
                    "Choose Cloud Offload (GitHub Actions / Remote SSH) for reliable full ROM ZIPs, or test Experimental Local 8 GB Mode.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = ForgeColors.TextMuted,
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("lineage-22.1", "lineage-21.0", "crdroid-11.0", "aosp-15").forEach { f ->
                        FilterChip(selected = rFlavor == f, onClick = { rFlavor = f }, label = { Text(f) })
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = rCodename, onValueChange = { rCodename = it }, label = { Text("Codename") }, modifier = Modifier.weight(1f))
                    OutlinedTextField(value = rTarget, onValueChange = { rTarget = it }, label = { Text("Target (bacon/bootimage)") }, modifier = Modifier.weight(1.3f))
                }
                Text("Execution Mode", style = MaterialTheme.typography.labelMedium, color = ForgeColors.TextMuted)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(
                        "cloud_github" to "GitHub Actions",
                        "remote_ssh" to "Remote SSH",
                        "local_8gb_extreme" to "Local 8GB Extreme",
                    ).forEach { (id, lbl) ->
                        FilterChip(selected = rExecMode == id, onClick = { rExecMode = id }, label = { Text(lbl) })
                    }
                }
                OutlinedTextField(
                    value = rRoomservice,
                    onValueChange = { rRoomservice = it },
                    label = { Text("Optional roomservice.xml local manifest") },
                    minLines = 3,
                    modifier = Modifier.fillMaxWidth(),
                )
                val rPayload = {
                    JSONObject()
                        .put("codename", rCodename)
                        .put("rom_flavor", rFlavor)
                        .put("target", rTarget)
                        .put("execution_mode", rExecMode)
                        .put("roomservice_xml", rRoomservice)
                        .put("force_local", rForceLocal)
                }
                if (rExecMode == "local_8gb_extreme") {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("Force local override (bypass blockers)", style = MaterialTheme.typography.bodySmall, color = ForgeColors.AmberWarn)
                        Switch(checked = rForceLocal, onCheckedChange = { rForceLocal = it })
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = { vm.previewOrStartBuild("/api/builds/rom/plan", rPayload(), startJob = false) },
                        enabled = state.health.online && !state.busyAction,
                    ) {
                        Text("Check Feasibility & Plan")
                    }
                    when (rExecMode) {
                        "local_8gb_extreme" -> Button(
                            onClick = { vm.previewOrStartBuild("/api/builds/rom/start", rPayload(), startJob = true) },
                            enabled = state.health.online && !state.busyAction,
                        ) {
                            Text("Start Local")
                        }
                        "remote_ssh" -> Button(
                            onClick = { vm.startRomOnRemoteSsh(rPayload()) },
                            enabled = state.health.online && !state.busyAction,
                        ) {
                            Text("Start Remote SSH")
                        }
                        else -> Button(
                            onClick = {
                                val (mUrl, mBranch, lPrefix) = when (rFlavor) {
                                    "lineage-21.0" -> Triple("https://github.com/LineageOS/android.git", "lineage-21.0", "lineage")
                                    "crdroid-11.0" -> Triple("https://github.com/crdroidandroid/android.git", "15.0", "lineage")
                                    "aosp-15" -> Triple("https://android.googlesource.com/platform/manifest", "android-15.0.0_r5", "aosp")
                                    else -> Triple("https://github.com/LineageOS/android.git", "lineage-22.1", "lineage")
                                }
                                vm.generateWorkflowYaml(
                                    codename = rCodename,
                                    manifestUrl = mUrl,
                                    branch = mBranch,
                                    lunch = "${lPrefix}_${rCodename}-userdebug",
                                )
                            },
                            enabled = state.health.online && !state.busyAction,
                        ) {
                            Text("Render CI Workflow")
                        }
                    }
                }
            }

            2 -> ForgeCard {
                Text("Recovery Builder (TWRP / OrangeFox)", style = MaterialTheme.typography.titleMedium)
                if (state.discoveredTrees.isNotEmpty()) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        state.discoveredTrees.forEach { tree ->
                            FilterChip(
                                selected = recTreePath == tree.path,
                                onClick = { recTreePath = tree.path },
                                label = { Text(tree.name) },
                            )
                        }
                    }
                }
                OutlinedTextField(
                    value = recTreePath,
                    onValueChange = { recTreePath = it },
                    label = { Text("Device Tree Path") },
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = recFlavor,
                    onValueChange = { recFlavor = it },
                    label = { Text("Manifest Branch (e.g. twrp-14.1)") },
                    modifier = Modifier.fillMaxWidth(),
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(
                        "preflight_only" to "Run Tree Preflight",
                        "github_actions" to "GitHub Actions",
                        "local_8gb" to "Local 8GB Build",
                    ).forEach { (id, lbl) ->
                        FilterChip(selected = recMode == id, onClick = { recMode = id }, label = { Text(lbl) })
                    }
                }
                val recPayload = {
                    JSONObject()
                        .put("device_tree_path", recTreePath)
                        .put("flavor", recFlavor)
                        .put("mode", recMode)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = { vm.previewOrStartBuild("/api/builds/recovery/plan", recPayload(), startJob = false) },
                        enabled = state.health.online && !state.busyAction,
                    ) {
                        Text("Inspect Plan")
                    }
                    Button(
                        onClick = { vm.previewOrStartBuild("/api/builds/recovery/start", recPayload(), startJob = true) },
                        enabled = state.health.online && !state.busyAction,
                    ) {
                        Text("Run")
                    }
                }
            }

            3 -> ForgeCard {
                Text("From-Scratch Device Tree & Manifest Wizard", style = MaterialTheme.typography.titleMedium)
                Text(
                    "Auto-fills from your phone's hardware props to generate BoardConfig.mk, device.mk, AndroidProducts.mk, and roomservice.xml.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = ForgeColors.TextMuted,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = tCodename, onValueChange = { tCodename = it }, label = { Text("Codename") }, modifier = Modifier.weight(1f))
                    OutlinedTextField(value = tBrand, onValueChange = { tBrand = it }, label = { Text("Brand") }, modifier = Modifier.weight(1f))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = tModel, onValueChange = { tModel = it }, label = { Text("Model") }, modifier = Modifier.weight(1.3f))
                    OutlinedTextField(value = tPlatform, onValueChange = { tPlatform = it }, label = { Text("SoC Platform") }, modifier = Modifier.weight(1f))
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("Write files to workspace directory", style = MaterialTheme.typography.bodyMedium)
                    Switch(checked = tWriteWorkspace, onCheckedChange = { tWriteWorkspace = it })
                }
                Button(
                    onClick = {
                        vm.generateDeviceTree(
                            JSONObject()
                                .put("codename", tCodename)
                                .put("brand", tBrand)
                                .put("model", tModel)
                                .put("platform", tPlatform)
                                .put("write_to_workspace", tWriteWorkspace)
                        )
                    },
                    enabled = state.health.online && !state.busyAction,
                ) {
                    Text("Generate Starter Device Tree")
                }
                state.generatedTreeBundle?.let { bundle ->
                    Text("Lunch target: ${bundle.lunchTarget}", color = ForgeColors.EmeraldOk, style = MaterialTheme.typography.labelMedium)
                    bundle.files.forEach { (name, content) ->
                        CodeBlockBox(title = name, code = content, onCopied = { vm.showBanner(it) })
                    }
                }
            }
        }

        // Feasibility & Plan Preview Output Card
        state.lastPlanPreview?.let { plan ->
            val feas = plan.feasibility
            val pillColor = when (feas.status) {
                "READY", "READY_CLOUD" -> ForgeColors.EmeraldOk
                "READY_WITH_WARNINGS" -> ForgeColors.AmberWarn
                else -> ForgeColors.CrimsonErr
            }
            ForgeCard(borderColor = pillColor.copy(alpha = 0.5f)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("Plan & Feasibility (${plan.pipeline})", style = MaterialTheme.typography.titleMedium)
                    StatusPill(label = feas.status, color = pillColor)
                }
                Text(feas.summary, style = MaterialTheme.typography.bodyMedium)
                feas.blockers.forEach { b ->
                    Text("• BLOCKER: $b", style = MaterialTheme.typography.bodySmall, color = ForgeColors.CrimsonErr)
                }
                feas.warnings.forEach { w ->
                    Text("• WARN: $w", style = MaterialTheme.typography.bodySmall, color = ForgeColors.AmberWarn)
                }
                plan.notes.forEach { n ->
                    Text("✓ $n", style = MaterialTheme.typography.bodySmall, color = ForgeColors.TextMuted)
                }
                if (plan.aptCommand.isNotBlank()) {
                    CodeBlockBox(title = "Missing Packages (apt)", code = plan.aptCommand, onCopied = { vm.showBanner(it) })
                }
                CodeBlockBox(title = "Generated Build Script (-j${plan.jobs})", code = plan.script, onCopied = { vm.showBanner(it) })
            }
        }
    }
}
