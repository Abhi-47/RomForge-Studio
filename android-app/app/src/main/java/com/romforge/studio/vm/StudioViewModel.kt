package com.romforge.studio.vm

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.romforge.studio.data.AppSettings
import com.romforge.studio.data.BuildJobInfo
import com.romforge.studio.data.BuildPlanPreview
import com.romforge.studio.data.DeviceTreeInfo
import com.romforge.studio.data.EngineClient
import com.romforge.studio.data.EngineHealth
import com.romforge.studio.data.GitHubDirectClient
import com.romforge.studio.data.GitHubRunItem
import com.romforge.studio.data.GitHubWorkflowItem
import com.romforge.studio.data.LocalDeviceProbe
import com.romforge.studio.data.LocalPhoneHardware
import com.romforge.studio.data.PreflightReport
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
    val discoveredTrees: List<DeviceTreeInfo> = emptyList(),
    val inspectedTreeJson: String = "",
    val lastPlanPreview: BuildPlanPreview? = null,
    val generatedTreeBundle: TreeBundleResult? = null,
    val jobs: List<BuildJobInfo> = emptyList(),
    val selectedJobId: String? = null,
    val consoleLines: List<String> = emptyList(),
    val workflows: List<GitHubWorkflowItem> = emptyList(),
    val runs: List<GitHubRunItem> = emptyList(),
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
    }

    fun selectTab(tab: ForgeTab) {
        _state.update { it.copy(activeTab = tab) }
    }

    fun showBanner(message: String) {
        _state.update { it.copy(bannerMessage = message) }
    }

    fun clearBanner() {
        _state.update { it.copy(bannerMessage = "") }
    }

    fun updateSettings(newSettings: AppSettings) {
        store.save(newSettings)
        _state.update { it.copy(settings = newSettings, bannerMessage = "Settings saved") }
        refreshAll()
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
        viewModelScope.launch {
            _state.update { it.copy(busyAction = true) }
            val resultMsg = withContext(Dispatchers.IO) {
                val (code, out) = probe.runShellCommand(cfg.chrootStartCmd)
                if (code != 0) {
                    "Start command exited $code: $out"
                } else {
                    val (tCode, tokenOut) = probe.runShellCommand(cfg.tokenReadCmd)
                    val cleanToken = tokenOut.lineSequence().firstOrNull()?.trim().orEmpty()
                    if (tCode == 0 && cleanToken.length >= 20) {
                        val updated = cfg.copy(daemonToken = cleanToken)
                        store.save(updated)
                        _state.update { it.copy(settings = updated) }
                        "Engine started & paired automatically"
                    } else {
                        "Engine started ($out). Paste daemon token in Lab to pair."
                    }
                }
            }
            _state.update { it.copy(busyAction = false, bannerMessage = resultMsg) }
            refreshAll()
        }
    }

    fun pairTokenViaRoot() {
        val cfg = _state.value.settings
        viewModelScope.launch {
            _state.update { it.copy(busyAction = true) }
            val msg = withContext(Dispatchers.IO) {
                val (code, out) = probe.runShellCommand(cfg.tokenReadCmd)
                val token = out.lineSequence().firstOrNull()?.trim().orEmpty()
                if (code == 0 && token.length >= 20) {
                    val updated = cfg.copy(daemonToken = token)
                    store.save(updated)
                    _state.update { it.copy(settings = updated) }
                    "Token paired from Ubuntu chroot"
                } else {
                    "Could not read token (exit $code): $out"
                }
            }
            _state.update { it.copy(busyAction = false, bannerMessage = msg) }
            refreshAll()
        }
    }

    fun loadSwapPlan(targetKind: String, sizeGb: Int? = null) {
        val cfg = _state.value.settings
        viewModelScope.launch {
            _state.update { it.copy(busyAction = true) }
            val res = withContext(Dispatchers.IO) { engine.fetchSwapPlan(cfg, targetKind, sizeGb) }
            res.onSuccess { plan ->
                _state.update { it.copy(busyAction = false, swapPlan = plan) }
            }.onFailure { err ->
                _state.update { it.copy(busyAction = false, bannerMessage = err.message ?: "Swap plan error") }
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

    fun generateWorkflowYaml(codename: String, manifestUrl: String, branch: String, lunch: String) {
        val cfg = _state.value.settings
        viewModelScope.launch {
            val payload = JSONObject()
                .put("codename", codename)
                .put("manifest_url", manifestUrl)
                .put("branch", branch)
                .put("lunch_target", lunch)
            val res = withContext(Dispatchers.IO) { engine.renderWorkflowYaml(cfg, payload) }
            res.onSuccess { yaml ->
                _state.update {
                    it.copy(
                        workflowYamlPreview = yaml,
                        activeTab = ForgeTab.CLOUD,
                        bannerMessage = "Generated workflow YAML",
                    )
                }
            }.onFailure { err ->
                _state.update { it.copy(bannerMessage = err.message ?: "Connect Ubuntu engine to render YAML") }
            }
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
