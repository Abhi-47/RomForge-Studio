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
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.romforge.studio.data.DevicePreset
import com.romforge.studio.data.LocalPlanGenerator
import com.romforge.studio.data.SelectOption
import com.romforge.studio.ui.components.CodeBlockBox
import com.romforge.studio.ui.components.ForgeCard
import com.romforge.studio.ui.components.ForgeDropdown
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
    val catalog = state.catalog
    val engineReady = state.health.online && state.settings.daemonToken.isNotBlank()
    var modeIdx by rememberSaveable { mutableIntStateOf(state.requestedPipelineIndex) }
    LaunchedEffect(state.requestedPipelineIndex) {
        modeIdx = state.requestedPipelineIndex
    }

    val pipelineLabels = listOf("Kernel + KSU", "Custom ROM", "TWRP / Fox", "Tree Wizard")

    val thisPhonePreset = state.hardware?.let { hw ->
        DevicePreset(
            id = "this_phone",
            label = "This Phone: ${hw.model} (${hw.device})",
            codename = hw.device.ifBlank { "eqe" },
            brand = hw.brand.ifBlank { "motorola" },
            manufacturer = hw.brand.ifBlank { "motorola" },
            model = hw.model.ifBlank { "Android Device" },
            platform = hw.board.ifBlank { "generic" },
            abPartitions = true,
            virtualAb = true,
            dynamicPartitions = true,
            bootHeaderVersion = 4,
            shippingApiLevel = 34,
            defaultDefconfig = "gki_defconfig",
        )
    }
    val allDevices = buildList {
        addAll(catalog.devices)
        if (thisPhonePreset != null && catalog.devices.none { it.codename == thisPhonePreset.codename }) {
            add(thisPhonePreset)
        }
    }

    // Kernel inputs
    var kCodename by rememberSaveable { mutableStateOf(state.selectedDevice.codename) }
    var kSourceId by rememberSaveable { mutableStateOf(catalog.kernelSources.first().id) }
    var kRepo by rememberSaveable { mutableStateOf(catalog.kernelSources.first().repoUrl) }
    var kBranch by rememberSaveable { mutableStateOf(catalog.kernelSources.first().branch) }
    var kDefconfig by rememberSaveable { mutableStateOf(catalog.kernelSources.first().defconfig) }
    var ksuMode by rememberSaveable { mutableStateOf("kernelsu_next") }
    var compilerMode by rememberSaveable { mutableStateOf("llvm") }
    var kExecMode by rememberSaveable { mutableStateOf(if (engineReady) "local_8gb" else "cloud_github") }
    var kAnyKernel by rememberSaveable { mutableStateOf(true) }
    var kThinLtoDisable by rememberSaveable { mutableStateOf(true) }
    var kAdvanced by rememberSaveable { mutableStateOf(false) }
    var kLocalDir by rememberSaveable { mutableStateOf("") }

    // Custom ROM inputs
    var rCodename by rememberSaveable { mutableStateOf(state.selectedDevice.codename) }
    var rFlavorId by rememberSaveable { mutableStateOf(catalog.roms.first().id) }
    var rTarget by rememberSaveable { mutableStateOf("bacon") }
    var rVariant by rememberSaveable { mutableStateOf("userdebug") }
    var rExecMode by rememberSaveable { mutableStateOf("cloud_github") }
    var rAdvanced by rememberSaveable { mutableStateOf(false) }
    var rCustomManifest by rememberSaveable { mutableStateOf("") }
    var rCustomBranch by rememberSaveable { mutableStateOf("") }
    var rRoomservice by rememberSaveable { mutableStateOf("") }
    var rForceLocal by rememberSaveable { mutableStateOf(false) }

    // Recovery inputs
    var recTreePath by rememberSaveable {
        mutableStateOf(state.discoveredTrees.firstOrNull()?.path ?: "/home/ubuntu/logs/twrp_device_motorola_eqe")
    }
    var recFlavorId by rememberSaveable { mutableStateOf(catalog.recoveries.first().id) }
    var recMode by rememberSaveable { mutableStateOf(if (engineReady) "preflight_only" else "github_actions") }

    // Device Tree Scaffolder inputs
    var tCodename by rememberSaveable { mutableStateOf(state.selectedDevice.codename) }
    var tBrand by rememberSaveable { mutableStateOf(state.selectedDevice.brand) }
    var tModel by rememberSaveable { mutableStateOf(state.selectedDevice.model) }
    var tPlatform by rememberSaveable { mutableStateOf(state.selectedDevice.platform) }
    var tHeaderVersion by rememberSaveable { mutableIntStateOf(state.selectedDevice.bootHeaderVersion) }
    var tRomPrefix by rememberSaveable { mutableStateOf("lineage") }
    var tWriteWorkspace by rememberSaveable { mutableStateOf(true) }

    fun applyDevicePreset(dev: DevicePreset) {
        vm.selectDevicePreset(dev)
        kCodename = dev.codename
        if (kSourceId == "custom_kernel") {
            kDefconfig = dev.defaultDefconfig
        }
        rCodename = dev.codename
        tCodename = dev.codename
        tBrand = dev.brand
        tModel = dev.model
        tPlatform = dev.platform
        tHeaderVersion = dev.bootHeaderVersion
    }

    val selectedRom = catalog.roms.firstOrNull { it.id == rFlavorId } ?: catalog.roms.first()
    val selectedRecovery = catalog.recoveries.firstOrNull { it.id == recFlavorId } ?: catalog.recoveries.first()
    val selectedKernelSource = catalog.kernelSources.firstOrNull { it.id == kSourceId } ?: catalog.kernelSources.first()

    val defconfigOptions = buildList {
        state.scannedDefconfigs.forEach { d -> add(SelectOption(d, "Scanned: $d")) }
        catalog.defconfigs.forEach { preset ->
            if (none { it.id == preset.id }) add(preset)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("Build Pipelines", style = MaterialTheme.typography.headlineSmall)

        if (!engineReady) {
            ForgeCard(borderColor = ForgeColors.AmberWarn.copy(alpha = 0.5f)) {
                Text(
                    if (state.health.online) "Engine online — bearer token not paired yet. Dry-run plans & GitHub Actions work now; pair to run local builds."
                    else "Ubuntu chroot daemon is offline — Dry-Run Plan, Tree Wizard, and GitHub Actions Cloud builds still work! Start daemon for local builds.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = ForgeColors.AmberWarn,
                )
                if (state.hardware?.rootAvailable == true) {
                    Button(
                        onClick = { vm.launchEngineAndPairViaRoot() },
                        enabled = !state.busyAction,
                    ) {
                        Text(if (state.health.online) "Pair Token (Root)" else "Start & Pair Engine (Root)")
                    }
                }
            }
        }

        // Top 1-Tap Device Picker
        ForgeCard {
            ForgeDropdown(
                label = "Target Device Preset",
                items = allDevices,
                selectedLabel = state.selectedDevice.label,
                itemLabel = { it.label },
                onSelect = { applyDevicePreset(it) },
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (engineReady) {
                    OutlinedButton(
                        onClick = { vm.probeAdbDeviceProps() },
                        enabled = !state.busyAction,
                    ) {
                        Text("Auto-Fill from ADB")
                    }
                }
                Text(
                    "Codename: ${state.selectedDevice.codename} · SoC: ${state.selectedDevice.platform}",
                    style = MaterialTheme.typography.bodySmall,
                    color = ForgeColors.TextMuted,
                    modifier = Modifier.align(Alignment.CenterVertically),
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

                ForgeDropdown(
                    label = "Kernel Source Preset",
                    items = catalog.kernelSources,
                    selectedLabel = selectedKernelSource.label,
                    itemLabel = { it.label },
                    onSelect = { ks ->
                        kSourceId = ks.id
                        if (ks.repoUrl.isNotBlank()) {
                            kRepo = ks.repoUrl
                            kBranch = ks.branch
                            kDefconfig = ks.defconfig
                        } else {
                            kAdvanced = true
                        }
                    },
                )

                ForgeDropdown(
                    label = "Defconfig Preset",
                    items = defconfigOptions,
                    selectedLabel = defconfigOptions.firstOrNull { it.id == kDefconfig }?.label ?: kDefconfig,
                    itemLabel = { it.label },
                    onSelect = { kDefconfig = it.id },
                )

                ForgeDropdown(
                    label = "Root Integration",
                    items = catalog.ksuOptions,
                    selectedLabel = catalog.ksuOptions.firstOrNull { it.id == ksuMode }?.label ?: ksuMode,
                    itemLabel = { it.label },
                    onSelect = { ksuMode = it.id },
                )

                ForgeDropdown(
                    label = "Compiler Toolchain",
                    items = catalog.compilers,
                    selectedLabel = catalog.compilers.firstOrNull { it.id == compilerMode }?.label ?: compilerMode,
                    itemLabel = { it.label },
                    onSelect = { compilerMode = it.id },
                )

                Text("Where to Build", style = MaterialTheme.typography.labelMedium, color = ForgeColors.TextMuted)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("cloud_github" to "GitHub Actions", "local_8gb" to "Local 8GB").forEach { (id, lbl) ->
                        FilterChip(selected = kExecMode == id, onClick = { kExecMode = id }, label = { Text(lbl) })
                    }
                }

                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("Package AnyKernel3 flashable ZIP", style = MaterialTheme.typography.bodyMedium)
                    Switch(checked = kAnyKernel, onCheckedChange = { kAnyKernel = it })
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("Disable ThinLTO (8 GB RAM safe)", style = MaterialTheme.typography.bodyMedium)
                    Switch(checked = kThinLtoDisable, onCheckedChange = { kThinLtoDisable = it })
                }

                TextButton(onClick = { kAdvanced = !kAdvanced }) {
                    Text(if (kAdvanced) "Hide Source & Advanced ▲" else "Source URL / Local Path & Custom Defconfig ▼")
                }

                if (kAdvanced) {
                    OutlinedTextField(value = kCodename, onValueChange = { kCodename = it }, label = { Text("Device Codename") }, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = kDefconfig, onValueChange = { kDefconfig = it }, label = { Text("Custom Defconfig") }, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = kRepo, onValueChange = { kRepo = it }, label = { Text("Kernel Git Repo URL") }, modifier = Modifier.fillMaxWidth())
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(value = kBranch, onValueChange = { kBranch = it }, label = { Text("Branch") }, modifier = Modifier.weight(1f))
                        OutlinedTextField(value = kLocalDir, onValueChange = { kLocalDir = it }, label = { Text("Local Source Dir") }, modifier = Modifier.weight(1.5f))
                    }
                    if (kLocalDir.isNotBlank() && engineReady) {
                        OutlinedButton(onClick = { vm.scanKernelDefconfigs(kLocalDir) }) {
                            Text("Scan Defconfigs in Local Dir")
                        }
                    }
                }

                val kPayload = {
                    JSONObject()
                        .put("codename", kCodename)
                        .put("defconfig", kDefconfig)
                        .put("repo_url", kRepo)
                        .put("branch", kBranch)
                        .put("local_source_dir", kLocalDir)
                        .put("compiler_mode", compilerMode)
                        .put("enable_ksu", ksuMode)
                        .put("package_anykernel3", kAnyKernel)
                        .put("disable_thinlto", kThinLtoDisable)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = {
                            if (engineReady) {
                                vm.previewOrStartBuild("/api/builds/kernel/plan", kPayload(), startJob = false)
                            } else {
                                vm.showOfflinePlan(
                                    LocalPlanGenerator.buildKernelPlanOffline(
                                        codename = kCodename,
                                        defconfig = kDefconfig,
                                        repoUrl = kRepo,
                                        branch = kBranch,
                                        localDir = kLocalDir,
                                        compilerMode = compilerMode,
                                        enableKsu = ksuMode,
                                        packageAk3 = kAnyKernel,
                                        disableThinLto = kThinLtoDisable,
                                        tele = state.telemetry,
                                    )
                                )
                            }
                        },
                        enabled = !state.busyAction,
                    ) {
                        Text("Dry-Run Plan")
                    }
                    if (kExecMode == "cloud_github") {
                        Button(
                            onClick = {
                                if (kRepo.isBlank()) {
                                    kAdvanced = true
                                    vm.showBanner("Select a Kernel Source preset or enter Kernel Git Repo URL")
                                } else {
                                    vm.generateKernelWorkflowYaml(
                                        codename = kCodename,
                                        repoUrl = kRepo,
                                        branch = kBranch,
                                        defconfig = kDefconfig,
                                        enableKsu = ksuMode,
                                    )
                                }
                            },
                            enabled = !state.busyAction,
                        ) {
                            Text("Build on GitHub")
                        }
                    } else {
                        Button(
                            onClick = {
                                if (!engineReady) {
                                    vm.showBanner("Start & pair Ubuntu engine first, or switch to GitHub Actions")
                                } else if (kRepo.isBlank() && kLocalDir.isBlank()) {
                                    kAdvanced = true
                                    vm.showBanner("Select a Kernel Source preset or enter a repo/local path")
                                } else {
                                    vm.previewOrStartBuild("/api/builds/kernel/start", kPayload(), startJob = true)
                                }
                            },
                            enabled = !state.busyAction,
                        ) {
                            Text("Build Kernel")
                        }
                    }
                }
            }

            1 -> ForgeCard {
                Text("Custom ROM Builder (10 ROM Bases)", style = MaterialTheme.typography.titleMedium)

                ForgeDropdown(
                    label = "Select ROM Base",
                    items = catalog.roms,
                    selectedLabel = selectedRom.label,
                    itemLabel = { it.label },
                    onSelect = { rom ->
                        rFlavorId = rom.id
                        rTarget = rom.defaultTarget
                    },
                )

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ForgeDropdown(
                        label = "Build Target",
                        items = catalog.romTargets,
                        selectedLabel = catalog.romTargets.firstOrNull { it.id == rTarget }?.label ?: rTarget,
                        itemLabel = { it.label },
                        onSelect = { rTarget = it.id },
                        modifier = Modifier.weight(1.2f),
                    )
                    ForgeDropdown(
                        label = "Variant",
                        items = catalog.buildVariants,
                        selectedLabel = rVariant,
                        itemLabel = { it.label },
                        onSelect = { rVariant = it.id },
                        modifier = Modifier.weight(0.9f),
                    )
                }

                Text("Where to Build", style = MaterialTheme.typography.labelMedium, color = ForgeColors.TextMuted)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(
                        "cloud_github" to "GitHub Actions",
                        "remote_ssh" to "Remote SSH",
                        "local_8gb_extreme" to "Local 8GB Extreme",
                    ).forEach { (id, lbl) ->
                        FilterChip(selected = rExecMode == id, onClick = { rExecMode = id }, label = { Text(lbl) })
                    }
                }

                TextButton(onClick = { rAdvanced = !rAdvanced }) {
                    Text(if (rAdvanced) "Hide Custom Manifest & Options ▲" else "Custom Manifest / roomservice.xml / Override ▼")
                }

                if (rAdvanced) {
                    OutlinedTextField(value = rCodename, onValueChange = { rCodename = it }, label = { Text("Device Codename") }, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = rCustomManifest, onValueChange = { rCustomManifest = it }, label = { Text("Override Manifest URL (optional)") }, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = rCustomBranch, onValueChange = { rCustomBranch = it }, label = { Text("Override Branch (optional)") }, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(
                        value = rRoomservice,
                        onValueChange = { rRoomservice = it },
                        label = { Text("roomservice.xml local manifest (optional)") },
                        minLines = 3,
                        modifier = Modifier.fillMaxWidth(),
                    )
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
                }

                val rPayload = {
                    JSONObject()
                        .put("codename", rCodename)
                        .put("rom_flavor", rFlavorId)
                        .put("manifest_url", rCustomManifest)
                        .put("branch", rCustomBranch)
                        .put("target", rTarget)
                        .put("build_variant", rVariant)
                        .put("execution_mode", rExecMode)
                        .put("roomservice_xml", rRoomservice)
                        .put("force_local", rForceLocal)
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = {
                            if (engineReady) {
                                vm.previewOrStartBuild("/api/builds/rom/plan", rPayload(), startJob = false)
                            } else {
                                vm.showOfflinePlan(
                                    LocalPlanGenerator.buildRomPlanOffline(
                                        codename = rCodename,
                                        rom = selectedRom,
                                        target = rTarget,
                                        variant = rVariant,
                                        executionMode = rExecMode,
                                        manifestOverride = rCustomManifest,
                                        branchOverride = rCustomBranch,
                                        tele = state.telemetry,
                                    )
                                )
                            }
                        },
                        enabled = !state.busyAction,
                    ) {
                        Text("Feasibility & Plan")
                    }
                    when (rExecMode) {
                        "local_8gb_extreme" -> Button(
                            onClick = {
                                if (!engineReady) vm.showBanner("Start & pair Ubuntu engine first, or switch to GitHub Actions")
                                else vm.previewOrStartBuild("/api/builds/rom/start", rPayload(), startJob = true)
                            },
                            enabled = !state.busyAction,
                        ) {
                            Text("Start Local")
                        }
                        "remote_ssh" -> Button(
                            onClick = {
                                if (!engineReady) vm.showBanner("Start & pair Ubuntu engine for SSH offload")
                                else vm.startRomOnRemoteSsh(rPayload())
                            },
                            enabled = !state.busyAction,
                        ) {
                            Text("Start Remote SSH")
                        }
                        else -> Button(
                            onClick = {
                                vm.generateWorkflowYaml(
                                    codename = rCodename,
                                    manifestUrl = rCustomManifest.ifBlank { selectedRom.manifestUrl },
                                    branch = rCustomBranch.ifBlank { selectedRom.branch },
                                    lunch = "${selectedRom.lunchPrefix}_${rCodename}-$rVariant",
                                    target = rTarget,
                                )
                            },
                            enabled = !state.busyAction,
                        ) {
                            Text("Build on GitHub")
                        }
                    }
                }
            }

            2 -> ForgeCard {
                Text("Recovery Builder (TWRP / OrangeFox / PBRP)", style = MaterialTheme.typography.titleMedium)

                if (state.discoveredTrees.isNotEmpty()) {
                    ForgeDropdown(
                        label = "Select Local Device Tree",
                        items = state.discoveredTrees,
                        selectedLabel = state.discoveredTrees.firstOrNull { it.path == recTreePath }?.name ?: recTreePath,
                        itemLabel = { "${it.name} (${it.arch})" },
                        onSelect = { recTreePath = it.path },
                    )
                }
                OutlinedTextField(
                    value = recTreePath,
                    onValueChange = { recTreePath = it },
                    label = { Text("Device Tree Path") },
                    modifier = Modifier.fillMaxWidth(),
                )

                ForgeDropdown(
                    label = "Recovery Flavor",
                    items = catalog.recoveries,
                    selectedLabel = selectedRecovery.label,
                    itemLabel = { it.label },
                    onSelect = { recFlavorId = it.id },
                )

                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(
                        "github_actions" to "GitHub Actions",
                        "preflight_only" to "Run Tree Preflight",
                        "local_8gb" to "Local 8GB Build",
                    ).forEach { (id, lbl) ->
                        FilterChip(selected = recMode == id, onClick = { recMode = id }, label = { Text(lbl) })
                    }
                }
                val recPayload = {
                    JSONObject()
                        .put("device_tree_path", recTreePath)
                        .put("flavor", recFlavorId)
                        .put("manifest_url", selectedRecovery.manifestUrl)
                        .put("mode", recMode)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (engineReady) {
                        OutlinedButton(
                            onClick = { vm.previewOrStartBuild("/api/builds/recovery/plan", recPayload(), startJob = false) },
                            enabled = !state.busyAction,
                        ) {
                            Text("Inspect Plan")
                        }
                    }
                    Button(
                        onClick = {
                            if (recMode == "github_actions") {
                                vm.openCloudForWorkflow(banner = "Select build-twrp workflow in Cloud tab to dispatch")
                            } else if (!engineReady) {
                                vm.showBanner("Start & pair Ubuntu engine first, or select GitHub Actions")
                            } else {
                                vm.previewOrStartBuild("/api/builds/recovery/start", recPayload(), startJob = true)
                            }
                        },
                        enabled = !state.busyAction,
                    ) {
                        Text(if (recMode == "github_actions") "Open GitHub Cloud" else "Run")
                    }
                }
            }

            3 -> ForgeCard {
                Text("From-Scratch Device Tree & Manifest Wizard", style = MaterialTheme.typography.titleMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = tCodename, onValueChange = { tCodename = it }, label = { Text("Codename") }, modifier = Modifier.weight(1f))
                    OutlinedTextField(value = tBrand, onValueChange = { tBrand = it }, label = { Text("Brand") }, modifier = Modifier.weight(1f))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = tModel, onValueChange = { tModel = it }, label = { Text("Model") }, modifier = Modifier.weight(1.3f))
                    OutlinedTextField(value = tPlatform, onValueChange = { tPlatform = it }, label = { Text("SoC Platform") }, modifier = Modifier.weight(1f))
                }
                val headerOpts = listOf(
                    SelectOption("4", "Boot Header v4 (Android 12+ GKI)"),
                    SelectOption("3", "Boot Header v3 (Android 11)"),
                    SelectOption("2", "Boot Header v2 (Legacy SAR)"),
                )
                ForgeDropdown(
                    label = "Boot Image Header Version",
                    items = headerOpts,
                    selectedLabel = headerOpts.firstOrNull { it.id == tHeaderVersion.toString() }?.label ?: "Header v$tHeaderVersion",
                    itemLabel = { it.label },
                    onSelect = { tHeaderVersion = it.id.toIntOrNull() ?: 4 },
                )
                val prefixOpts = listOf(
                    SelectOption("lineage", "LineageOS / crDroid / EvoX (lineage_)"),
                    SelectOption("aosp", "Pure AOSP / PixelOS (aosp_)"),
                    SelectOption("twrp", "TWRP Recovery (twrp_)"),
                )
                ForgeDropdown(
                    label = "Tree Product Prefix",
                    items = prefixOpts,
                    selectedLabel = prefixOpts.firstOrNull { it.id == tRomPrefix }?.label ?: tRomPrefix,
                    itemLabel = { it.label },
                    onSelect = { tRomPrefix = it.id },
                )
                if (engineReady) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("Write files to workspace directory", style = MaterialTheme.typography.bodyMedium)
                        Switch(checked = tWriteWorkspace, onCheckedChange = { tWriteWorkspace = it })
                    }
                }
                Button(
                    onClick = {
                        vm.generateDeviceTree(
                            JSONObject()
                                .put("codename", tCodename)
                                .put("brand", tBrand)
                                .put("model", tModel)
                                .put("platform", tPlatform)
                                .put("boot_header_version", tHeaderVersion)
                                .put("rom_prefix", tRomPrefix)
                                .put("ab_partitions", state.selectedDevice.abPartitions)
                                .put("virtual_ab", state.selectedDevice.virtualAb)
                                .put("dynamic_partitions", state.selectedDevice.dynamicPartitions)
                                .put("write_to_workspace", tWriteWorkspace && engineReady)
                        )
                    },
                    enabled = !state.busyAction,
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
