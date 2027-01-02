package com.romforge.studio.vm

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.romforge.studio.data.AppSettings
import com.romforge.studio.data.BuildJobInfo
import com.romforge.studio.data.BuildPlanPreview
import com.romforge.studio.data.CatalogData
import com.romforge.studio.data.DevicePreset
import com.romforge.studio.data.DeviceTreeInfo
import com.romforge.studio.data.EngineClient
import com.romforge.studio.data.EngineHealth
import com.romforge.studio.data.GitHubArtifactItem
import com.romforge.studio.data.GitHubDirectClient
import com.romforge.studio.data.GitHubRepoItem
import com.romforge.studio.data.GitHubRunItem
import com.romforge.studio.data.GitHubWorkflowItem
import com.romforge.studio.data.LocalDeviceProbe
import com.romforge.studio.data.LocalPhoneHardware
import com.romforge.studio.data.LocalPlanGenerator
import com.romforge.studio.data.PreflightReport
import com.romforge.studio.data.PresetCatalog
import com.romforge.studio.data.SettingsStore
import com.romforge.studio.data.SwapPlanResult
import com.romforge.studio.data.SystemTelemetry
import com.romforge.studio.data.TreeBundleResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

enum class ForgeTab(val title: String) {
    DASHBOARD("Forge"),
    PIPELINES("Pipelines"),
    CONSOLE("Console"),
    CLOUD("Cloud"),
    LAB("Lab"),
}

data class StudioUiState(
    val activeTab: ForgeTab = ForgeTab.DASHBOARD,
    val settings: AppSettings = AppSettings(),
    val hardware: LocalPhoneHardware? = null,
    val telemetry: SystemTelemetry = SystemTelemetry(),
    val health: EngineHealth = EngineHealth(),
    val preflight: PreflightReport? = null,
    val swapPlan: SwapPlanResult? = null,
    val catalog: CatalogData = PresetCatalog.defaults(),
    val selectedDevice: DevicePreset = PresetCatalog.defaultDevices.first(),
    val requestedPipelineIndex: Int = 0,
    val scannedDefconfigs: List<String> = emptyList(),
    val adbDetectedProps: Map<String, String> = emptyMap(),
    val discoveredTrees: List<DeviceTreeInfo> = emptyList(),
    val inspectedTreeJson: String = "",
    val lastPlanPreview: BuildPlanPreview? = null,
    val generatedTreeBundle: TreeBundleResult? = null,
    val jobs: List<BuildJobInfo> = emptyList(),
    val selectedJobId: String? = null,
    val consoleLines: List<String> = emptyList(),
    val workflows: List<GitHubWorkflowItem> = emptyList(),
    val runs: List<GitHubRunItem> = emptyList(),
    val myRepos: List<GitHubRepoItem> = PresetCatalog.defaultUserRepos,
    val runArtifacts: Map<Long, List<GitHubArtifactItem>> = emptyMap(),
    val cloudDispatchInputs: String = "",
    val workflowYamlPreview: String = "",
    val sshTestResult: String = "",
    val busyAction: Boolean = false,
    val bannerMessage: String = "",
)

class StudioViewModel(application: Application) : AndroidViewModel(application) {
    private val store = SettingsStore(application)
    private val probe = LocalDeviceProbe(application)
    private val engine = EngineClient()
    private val github = GitHubDirectClient()

    private val _state = MutableStateFlow(
        StudioUiState(
            settings = store.load(),
            hardware = probe.inspectHardware(),
            telemetry = probe.readAndroidTelemetry(),
        )
    )
    val state: StateFlow<StudioUiState> = _state.asStateFlow()

    private var logStreamJob: Job? = null

    init {
        startTelemetryLoop()
        refreshAll()
        refreshMyRepos()
    }

    fun selectTab(tab: ForgeTab) {
        _state.update { it.copy(activeTab = tab) }
    }

    fun openPipeline(index: Int) {
        _state.update { it.copy(activeTab = ForgeTab.PIPELINES, requestedPipelineIndex = index) }
    }

    fun selectDevicePreset(preset: DevicePreset) {
        _state.update { it.copy(selectedDevice = preset, bannerMessage = "Selected device: ${preset.label}") }
    }

    fun showBanner(message: String) {
        _state.update { it.copy(bannerMessage = message) }
    }

    fun clearBanner() {
        _state.update { it.copy(bannerMessage = "") }
    }

    fun updateSettings(newSettings: AppSettings) {
        val inferredUser = newSettings.githubUsername.ifBlank {
            newSettings.githubOwnerRepo.substringBefore("/", "Abhi-47")
        }
        val clean = newSettings.copy(githubUsername = inferredUser)
        store.save(clean)
        _state.update { it.copy(settings = clean, bannerMessage = "Settings saved") }
        refreshAll()
        refreshMyRepos()
    }

    fun refreshMyRepos() {
        val cfg = _state.value.settings
        val user = cfg.githubUsername.ifBlank { cfg.githubOwnerRepo.substringBefore("/", "Abhi-47") }
        if (user.isBlank() && cfg.githubToken.isBlank()) return
        viewModelScope.launch {
            val res = withContext(Dispatchers.IO) { github.listUserRepos(user, cfg.githubToken) }
            res.onSuccess { repos ->
                if (repos.isNotEmpty()) {
                    _state.update { it.copy(myRepos = repos) }
                }
            }
        }
    }

    fun selectCloudRepo(fullName: String, branch: String = "main") {
        val updated = _state.value.settings.copy(
            githubOwnerRepo = fullName,
            githubRef = branch.ifBlank { "main" },
            githubUsername = fullName.substringBefore("/", _state.value.settings.githubUsername),
        )
        store.save(updated)
        _state.update { it.copy(settings = updated) }
    }

    private fun startTelemetryLoop() {
        viewModelScope.launch {
            while (isActive) {
                refreshTelemetryOnce()
                delay(3000)
            }
        }
    }

    fun refreshAll() {
        viewModelScope.launch {
            refreshTelemetryOnce()
            val cfg = _state.value.settings
            if (!_state.value.health.online) return@launch
            withContext(Dispatchers.IO) {
                engine.fetchPreflight(cfg).onSuccess { pf ->
                    _state.update { it.copy(preflight = pf) }
                }
                engine.fetchCatalog(cfg).onSuccess { cat ->
                    _state.update { it.copy(catalog = cat) }
                }
                engine.discoverTrees(cfg).onSuccess { trees ->
                    _state.update { it.copy(discoveredTrees = trees) }
                }
                engine.listJobs(cfg).onSuccess { jobList ->
                    _state.update { s ->
                        val selected = s.selectedJobId ?: jobList.firstOrNull()?.jobId
                        s.copy(jobs = jobList, selectedJobId = selected)
                    }
                    _state.value.selectedJobId?.let { jid -> loadJobLogs(jid) }
                }
            }
        }
    }

    private suspend fun refreshTelemetryOnce() {
        val cfg = _state.value.settings
        val localTele = withContext(Dispatchers.IO) { probe.readAndroidTelemetry() }
        val health = withContext(Dispatchers.IO) { engine.checkHealth(cfg) }
        val remoteTele = if (health.online && cfg.daemonToken.isNotBlank()) {
            withContext(Dispatchers.IO) { engine.fetchTelemetry(cfg).getOrNull() }
        } else null

        val jobs = if (health.online && cfg.daemonToken.isNotBlank()) {
            withContext(Dispatchers.IO) { engine.listJobs(cfg).getOrNull() }
        } else null

        _state.update { s ->
            s.copy(
                health = health,
                telemetry = remoteTele ?: localTele,
                jobs = jobs ?: s.jobs,
            )
        }
    }

    fun launchEngineAndPairViaRoot() {
        val cfg = _state.value.settings
        val alreadyOnline = _state.value.health.online
        viewModelScope.launch {
            _state.update { it.copy(busyAction = true) }
            val (ok, detail) = withContext(Dispatchers.IO) {
                probe.smartStartAndPairChroot(cfg.chrootStartCmd, cfg.tokenReadCmd, daemonAlreadyOnline = alreadyOnline)
            }
            val msg = if (ok) {
                val updated = cfg.copy(daemonToken = detail)
                store.save(updated)
                _state.update { it.copy(settings = updated) }
                "Ubuntu engine paired automatically"
            } else {
                detail
            }
            _state.update { it.copy(busyAction = false, bannerMessage = msg) }
            refreshAll()
        }
    }

    fun pairTokenViaRoot() = launchEngineAndPairViaRoot()

    fun loadSwapPlan(targetKind: String, sizeGb: Int? = null) {
        val cfg = _state.value.settings
        val sGb = sizeGb ?: when (targetKind) {
            "kernel" -> 8
            "rom" -> 24
            else -> 16
        }
        if (!_state.value.health.online || cfg.daemonToken.isBlank()) {
            _state.update {
                it.copy(
                    swapPlan = LocalPlanGenerator.buildSwapOffline(sGb),
                    bannerMessage = "Generated ${sGb}G swap script (offline)",
                )
            }
            return
        }
        viewModelScope.launch {
            _state.update { it.copy(busyAction = true) }
            val res = withContext(Dispatchers.IO) { engine.fetchSwapPlan(cfg, targetKind, sGb) }
            res.onSuccess { plan ->
                _state.update { it.copy(busyAction = false, swapPlan = plan) }
            }.onFailure {
                _state.update {
                    it.copy(
                        busyAction = false,
                        swapPlan = LocalPlanGenerator.buildSwapOffline(sGb),
                        bannerMessage = "Generated ${sGb}G swap script (offline fallback)",
                    )
                }
            }
        }
    }

    fun showOfflinePlan(plan: BuildPlanPreview) {
        _state.update {
            it.copy(
                lastPlanPreview = plan,
                bannerMessage = "Offline dry-run plan ready",
            )
        }
    }

    fun showOfflineTree(bundle: TreeBundleResult) {
        _state.update {
            it.copy(
                generatedTreeBundle = bundle,
                bannerMessage = "Generated ${bundle.files.size} device tree files (${bundle.lunchTarget})",
            )
        }
    }

    fun autoInstallMissingModules(targetKind: String) {
        val cfg = _state.value.settings
        if (!_state.value.health.online || cfg.daemonToken.isBlank()) {
            _state.update { it.copy(bannerMessage = "Pair Ubuntu engine first to auto-install modules") }
            return
        }
        viewModelScope.launch {
            _state.update { it.copy(busyAction = true) }
            val res = withContext(Dispatchers.IO) { engine.installMissingModules(cfg, targetKind) }
            res.onSuccess { job ->
                if (job == null) {
                    _state.update { it.copy(busyAction = false, bannerMessage = "All required $targetKind modules are already installed!") }
                    refreshAll()
                } else {
                    _state.update {
                        it.copy(
                            busyAction = false,
                            selectedJobId = job.jobId,
                            activeTab = ForgeTab.CONSOLE,
                            bannerMessage = "Installing $targetKind modules...",
                        )
                    }
                    subscribeToJob(job.jobId)
                }
            }.onFailure { err ->
                _state.update { it.copy(busyAction = false, bannerMessage = err.message ?: "Module install failed") }
            }
        }
    }

    fun previewOrStartBuild(endpoint: String, payload: JSONObject, startJob: Boolean) {
        val cfg = _state.value.settings
        payload.put("profile_id", cfg.survivalProfile)
        payload.put("thermal_pause_c", cfg.thermalPauseC.toDouble())
        payload.put("min_avail_ram_mb", cfg.minAvailRamMb)
        viewModelScope.launch {
            _state.update { it.copy(busyAction = true) }
            val res = withContext(Dispatchers.IO) { engine.planOrStartBuild(cfg, endpoint, payload) }
            res.onSuccess { (plan, job) ->
                _state.update { s ->
                    s.copy(
                        busyAction = false,
                        lastPlanPreview = plan,
                        selectedJobId = job?.jobId ?: s.selectedJobId,
                        activeTab = if (startJob && job != null) ForgeTab.CONSOLE else s.activeTab,
                        bannerMessage = if (startJob && job != null) "Started: ${job.title}" else "Build plan & feasibility checked",
                    )
                }
                if (startJob && job != null) {
                    subscribeToJob(job.jobId)
                }
            }.onFailure { err ->
                _state.update { it.copy(busyAction = false, bannerMessage = err.message ?: "Build error") }
            }
        }
    }

    fun generateDeviceTree(payload: JSONObject) {
        val cfg = _state.value.settings
        if (!_state.value.health.online || cfg.daemonToken.isBlank()) {
            showOfflineTree(
                LocalPlanGenerator.buildTreeOffline(
                    codename = payload.optString("codename"),
                    brand = payload.optString("brand"),
                    model = payload.optString("model"),
                    platform = payload.optString("platform"),
                    headerVer = payload.optInt("boot_header_version", 4),
                    prefix = payload.optString("rom_prefix", "lineage"),
                )
            )
            return
        }
        viewModelScope.launch {
            _state.update { it.copy(busyAction = true) }
            val res = withContext(Dispatchers.IO) { engine.generateDeviceTree(cfg, payload) }
            res.onSuccess { bundle ->
                _state.update {
                    it.copy(
                        busyAction = false,
                        generatedTreeBundle = bundle,
                        bannerMessage = "Generated ${bundle.files.size} device tree files (${bundle.lunchTarget})",
                    )
                }
            }.onFailure { err ->
                _state.update { it.copy(busyAction = false, bannerMessage = err.message ?: "Tree generation failed") }
            }
        }
    }

    fun selectJob(jobId: String) {
        _state.update { it.copy(selectedJobId = jobId) }
        subscribeToJob(jobId)
    }

    private fun loadJobLogs(jobId: String) {
        val cfg = _state.value.settings
        viewModelScope.launch {
            val res = withContext(Dispatchers.IO) { engine.getJobLogs(cfg, jobId) }
            res.onSuccess { (_, lines) ->
                _state.update { it.copy(consoleLines = lines) }
            }
        }
    }

    fun subscribeToJob(jobId: String) {
        logStreamJob?.cancel()
        val cfg = _state.value.settings
        _state.update { it.copy(consoleLines = emptyList()) }
        logStreamJob = viewModelScope.launch {
            var receivedAny = false
            engine.streamJobLogs(cfg, jobId).collect { line ->
                receivedAny = true
                _state.update { s ->
                    val updated = (s.consoleLines + line).takeLast(1200)
                    s.copy(consoleLines = updated)
                }
            }
            if (!receivedAny) {
                loadJobLogs(jobId)
            }
            refreshAll()
        }
    }

    fun inspectTree(path: String) {
        val cfg = _state.value.settings
        viewModelScope.launch {
            _state.update { it.copy(busyAction = true) }
            val res = withContext(Dispatchers.IO) { engine.inspectTree(cfg, path) }
            res.onSuccess { jsonPretty ->
                _state.update { it.copy(busyAction = false, inspectedTreeJson = jsonPretty) }
            }.onFailure { err ->
                _state.update { it.copy(busyAction = false, bannerMessage = err.message ?: "Inspect failed") }
            }
        }
    }

    fun startRomOnRemoteSsh(romPayload: JSONObject) {
        val cfg = _state.value.settings
        if (cfg.sshHost.isBlank()) {
            _state.update { it.copy(activeTab = ForgeTab.CLOUD, bannerMessage = "Configure Remote SSH host in Cloud tab first") }
            return
        }
        viewModelScope.launch {
            _state.update { it.copy(busyAction = true) }
            val planRes = withContext(Dispatchers.IO) { engine.planOrStartBuild(cfg, "/api/builds/rom/plan", romPayload) }
            planRes.onSuccess { (plan, _) ->
                val sshRes = withContext(Dispatchers.IO) { engine.startSshBuild(cfg, plan.script) }
                sshRes.onSuccess { job ->
                    _state.update {
                        it.copy(
                            busyAction = false,
                            lastPlanPreview = plan,
                            selectedJobId = job.jobId,
                            activeTab = ForgeTab.CONSOLE,
                            bannerMessage = "Started Remote SSH build: ${job.title}",
                        )
                    }
                    subscribeToJob(job.jobId)
                }.onFailure { err ->
                    _state.update { it.copy(busyAction = false, bannerMessage = err.message ?: "SSH start failed") }
                }
            }.onFailure { err ->
                _state.update { it.copy(busyAction = false, bannerMessage = err.message ?: "Plan failed") }
            }
        }
    }

    fun controlSelectedJob(action: String) {
        val jobId = _state.value.selectedJobId ?: return
        val cfg = _state.value.settings
        viewModelScope.launch {
            val res = withContext(Dispatchers.IO) { engine.controlJob(cfg, jobId, action) }
            res.onSuccess { msg ->
                _state.update { it.copy(bannerMessage = msg) }
                refreshAll()
            }.onFailure { err ->
                _state.update { it.copy(bannerMessage = err.message ?: "Job action failed") }
            }
        }
    }

    fun refreshGitHubActions() {
        val cfg = _state.value.settings
        if (cfg.githubOwnerRepo.isBlank()) return
        viewModelScope.launch {
            _state.update { it.copy(busyAction = true) }
            val wfRes = withContext(Dispatchers.IO) { github.listWorkflows(cfg.githubOwnerRepo, cfg.githubToken) }
            val runRes = withContext(Dispatchers.IO) { github.listRuns(cfg.githubOwnerRepo, cfg.githubToken) }
            _state.update { s ->
                val errMsg = wfRes.exceptionOrNull()?.message ?: runRes.exceptionOrNull()?.message ?: ""
                s.copy(
                    busyAction = false,
                    workflows = wfRes.getOrDefault(s.workflows),
                    runs = runRes.getOrDefault(s.runs),
                    bannerMessage = if (errMsg.isNotBlank()) errMsg else "GitHub Actions synced (${runRes.getOrNull()?.size ?: 0} runs)",
                )
            }
        }
    }

    fun dispatchGitHubWorkflow(workflowId: String, inputs: Map<String, String>) {
        val cfg = _state.value.settings
        viewModelScope.launch {
            _state.update { it.copy(busyAction = true) }
            val res = withContext(Dispatchers.IO) {
                github.dispatchWorkflow(cfg.githubOwnerRepo, workflowId, cfg.githubRef, inputs, cfg.githubToken)
            }
            _state.update {
                it.copy(
                    busyAction = false,
                    bannerMessage = if (res.isSuccess) "Dispatched workflow $workflowId on ${cfg.githubRef}"
                    else res.exceptionOrNull()?.message ?: "Dispatch failed",
                )
            }
            if (res.isSuccess) {
                delay(1500)
                refreshGitHubActions()
            }
        }
    }

    fun loadRunArtifacts(runId: Long) {
        val cfg = _state.value.settings
        viewModelScope.launch {
            val res = withContext(Dispatchers.IO) { github.listArtifacts(cfg.githubOwnerRepo, runId, cfg.githubToken) }
            res.onSuccess { items ->
                _state.update { s ->
                    s.copy(
                        runArtifacts = s.runArtifacts + (runId to items),
                        bannerMessage = if (items.isEmpty()) "No artifacts uploaded for run #$runId" else "Loaded ${items.size} artifact(s)",
                    )
                }
            }.onFailure { err ->
                _state.update { it.copy(bannerMessage = err.message ?: "Artifact fetch failed") }
            }
        }
    }

    fun scanKernelDefconfigs(localSourceDir: String) {
        val cfg = _state.value.settings
        viewModelScope.launch {
            _state.update { it.copy(busyAction = true) }
            val res = withContext(Dispatchers.IO) { engine.scanDefconfigs(cfg, localSourceDir) }
            res.onSuccess { list ->
                _state.update {
                    it.copy(
                        busyAction = false,
                        scannedDefconfigs = list,
                        bannerMessage = if (list.isEmpty()) "No defconfigs found under arch/arm64/configs" else "Found ${list.size} defconfigs",
                    )
                }
            }.onFailure { err ->
                _state.update { it.copy(busyAction = false, bannerMessage = err.message ?: "Scan failed") }
            }
        }
    }

    fun probeAdbDeviceProps() {
        val cfg = _state.value.settings
        viewModelScope.launch {
            _state.update { it.copy(busyAction = true) }
            val res = withContext(Dispatchers.IO) { engine.probeAdbProps(cfg) }
            res.onSuccess { props ->
                val dev = props["ro.product.device"].orEmpty()
                val brand = props["ro.product.brand"].orEmpty()
                val model = props["ro.product.model"].orEmpty()
                val platform = props["ro.board.platform"].orEmpty()
                val ab = props["ro.boot.slot_suffix"].orEmpty().isNotBlank()
                val vab = props["ro.virtual_ab.enabled"] == "true"
                val dyn = props["ro.boot.dynamic_partitions"] == "true"
                val preset = DevicePreset(
                    id = "adb_${dev.ifBlank { "device" }}",
                    label = "ADB: ${model.ifBlank { dev }} ($dev)",
                    codename = dev.ifBlank { "device" },
                    brand = brand.ifBlank { "generic" },
                    manufacturer = props["ro.product.manufacturer"] ?: brand.ifBlank { "generic" },
                    model = model.ifBlank { dev },
                    platform = platform.ifBlank { "generic" },
                    abPartitions = ab,
                    virtualAb = vab,
                    dynamicPartitions = dyn,
                    bootHeaderVersion = 4,
                    shippingApiLevel = props["ro.product.first_api_level"]?.toIntOrNull() ?: 34,
                    defaultDefconfig = "gki_defconfig",
                )
                _state.update {
                    it.copy(
                        busyAction = false,
                        adbDetectedProps = props,
                        selectedDevice = preset,
                        bannerMessage = "Loaded ADB device: ${preset.label}",
                    )
                }
            }.onFailure { err ->
                _state.update { it.copy(busyAction = false, bannerMessage = err.message ?: "ADB probe failed") }
            }
        }
    }

    fun generateWorkflowYaml(codename: String, manifestUrl: String, branch: String, lunch: String, target: String = "bacon") {
        val inputsText = "codename=$codename\nmanifest_url=$manifestUrl\nmanifest_branch=$branch\nlunch_target=$lunch\nmake_target=$target"
        val cfg = _state.value.settings
        if (!_state.value.health.online || cfg.daemonToken.isBlank()) {
            _state.update {
                it.copy(
                    workflowYamlPreview = LocalPlanGenerator.renderRomWorkflowYaml(codename, manifestUrl, branch, lunch, target),
                    cloudDispatchInputs = inputsText,
                    activeTab = ForgeTab.CLOUD,
                    bannerMessage = "ROM workflow YAML & dispatch inputs ready in Cloud tab",
                )
            }
            return
        }
        viewModelScope.launch {
            val payload = JSONObject()
                .put("kind", "rom")
                .put("codename", codename)
                .put("manifest_url", manifestUrl)
                .put("branch", branch)
                .put("lunch_target", lunch)
                .put("make_target", target)
            val res = withContext(Dispatchers.IO) { engine.renderWorkflowYaml(cfg, payload) }
            res.onSuccess { yaml ->
                _state.update {
                    it.copy(
                        workflowYamlPreview = yaml,
                        cloudDispatchInputs = inputsText,
                        activeTab = ForgeTab.CLOUD,
                        bannerMessage = "ROM workflow YAML & inputs ready in Cloud tab",
                    )
                }
            }.onFailure {
                _state.update {
                    it.copy(
                        workflowYamlPreview = LocalPlanGenerator.renderRomWorkflowYaml(codename, manifestUrl, branch, lunch, target),
                        cloudDispatchInputs = inputsText,
                        activeTab = ForgeTab.CLOUD,
                        bannerMessage = "ROM workflow YAML ready (offline)",
                    )
                }
            }
        }
    }

    fun generateKernelWorkflowYaml(codename: String, repoUrl: String, branch: String, defconfig: String, enableKsu: String) {
        val inputsText = "codename=$codename\nkernel_repo=$repoUrl\nkernel_branch=$branch\ndefconfig=$defconfig\nenable_ksu=$enableKsu"
        val cfg = _state.value.settings
        if (!_state.value.health.online || cfg.daemonToken.isBlank()) {
            _state.update {
                it.copy(
                    workflowYamlPreview = LocalPlanGenerator.renderKernelWorkflowYaml(codename, repoUrl, branch, defconfig, enableKsu),
                    cloudDispatchInputs = inputsText,
                    activeTab = ForgeTab.CLOUD,
                    bannerMessage = "Kernel workflow YAML & dispatch inputs ready in Cloud tab",
                )
            }
            return
        }
        viewModelScope.launch {
            val payload = JSONObject()
                .put("kind", "kernel")
                .put("codename", codename)
                .put("kernel_repo", repoUrl)
                .put("kernel_branch", branch)
                .put("defconfig", defconfig)
                .put("enable_ksu", enableKsu)
            val res = withContext(Dispatchers.IO) { engine.renderWorkflowYaml(cfg, payload) }
            res.onSuccess { yaml ->
                _state.update {
                    it.copy(
                        workflowYamlPreview = yaml,
                        cloudDispatchInputs = inputsText,
                        activeTab = ForgeTab.CLOUD,
                        bannerMessage = "Kernel workflow YAML & inputs ready in Cloud tab",
                    )
                }
            }.onFailure {
                _state.update {
                    it.copy(
                        workflowYamlPreview = LocalPlanGenerator.renderKernelWorkflowYaml(codename, repoUrl, branch, defconfig, enableKsu),
                        cloudDispatchInputs = inputsText,
                        activeTab = ForgeTab.CLOUD,
                        bannerMessage = "Kernel workflow YAML ready (offline)",
                    )
                }
            }
        }
    }

    fun openCloudForWorkflow(inputsText: String = "", banner: String = "Ready to dispatch in Cloud tab") {
        _state.update {
            it.copy(
                cloudDispatchInputs = inputsText.ifBlank { it.cloudDispatchInputs },
                activeTab = ForgeTab.CLOUD,
                bannerMessage = banner,
            )
        }
    }

    fun testRemoteSsh() {
        val cfg = _state.value.settings
        viewModelScope.launch {
            _state.update { it.copy(busyAction = true) }
            val res = withContext(Dispatchers.IO) { engine.testSsh(cfg) }
            res.onSuccess { (ok, msg) ->
                _state.update {
                    it.copy(
                        busyAction = false,
                        sshTestResult = if (ok) "SSH OK:\n$msg" else "SSH Failed:\n$msg",
                    )
                }
            }.onFailure { err ->
                _state.update { it.copy(busyAction = false, sshTestResult = err.message ?: "Engine offline") }
            }
        }
    }
}
