package com.romforge.studio.data

import org.json.JSONArray
import org.json.JSONObject

data class MemoryTelemetry(
    val memTotalMb: Int = 0,
    val memAvailableMb: Int = 0,
    val memUsedMb: Int = 0,
    val swapTotalMb: Int = 0,
    val swapFreeMb: Int = 0,
    val swapUsedMb: Int = 0,
    val cachedMb: Int = 0,
)

data class BuildProcessInfo(
    val pid: Int,
    val name: String,
    val rssMb: Int,
    val isBuildTool: Boolean,
    val cmd: String,
)

data class SystemTelemetry(
    val source: String = "android",
    val arch: String = "",
    val kernelRelease: String = "",
    val cpuCores: Int = 0,
    val loadAvg1: Double = 0.0,
    val memory: MemoryTelemetry = MemoryTelemetry(),
    val socTempC: Double = 0.0,
    val psiMemFullAvg10: Double = 0.0,
    val diskFreeGb: Double = 0.0,
    val diskTotalGb: Double = 0.0,
    val diskUsedPct: Double = 0.0,
    val topProcesses: List<BuildProcessInfo> = emptyList(),
)

data class EngineHealth(
    val online: Boolean = false,
    val version: String = "",
    val arch: String = "",
    val memTotalMb: Int = 0,
    val swapTotalMb: Int = 0,
    val authRequired: Boolean = true,
    val error: String = "",
)

data class PreflightReport(
    val arch: String = "",
    val tools: Map<String, Boolean> = emptyMap(),
    val missingKernelPackages: List<String> = emptyList(),
    val missingRomPackages: List<String> = emptyList(),
    val kernelAptCommand: String = "",
    val romAptCommand: String = "",
    val repoHint: String = "",
)

data class SwapPlanResult(
    val recommendedTotalGb: Int = 16,
    val additionalGb: Int = 16,
    val needsSwap: Boolean = true,
    val setupScript: String = "",
    val teardownScript: String = "",
    val notes: List<String> = emptyList(),
)

data class FeasibilityInfo(
    val status: String = "UNKNOWN",
    val canProceedLocal: Boolean = false,
    val recommendedMode: String = "cloud_github",
    val warnings: List<String> = emptyList(),
    val blockers: List<String> = emptyList(),
    val summary: String = "",
)

data class BuildPlanPreview(
    val pipeline: String = "",
    val workDir: String = "",
    val jobs: Int = 1,
    val notes: List<String> = emptyList(),
    val env: Map<String, String> = emptyMap(),
    val feasibility: FeasibilityInfo = FeasibilityInfo(),
    val aptCommand: String = "",
    val script: String = "",
)

data class BuildJobInfo(
    val jobId: String,
    val kind: String,
    val title: String,
    val cwd: String,
    val status: String,
    val statusReason: String,
    val exitCode: Int?,
    val createdAt: Long,
    val artifacts: List<String>,
    val lineCount: Int,
)

data class DeviceTreeInfo(
    val path: String,
    val name: String,
    val arch: String,
    val platform: String,
    val abUpdater: Boolean,
    val hasTestScript: Boolean,
    val workflows: List<String>,
)

data class TreeBundleResult(
    val codename: String,
    val brand: String,
    val lunchTarget: String,
    val files: Map<String, String>,
    val writtenPaths: List<String>,
)

data class GitHubWorkflowItem(
    val id: Long,
    val name: String,
    val path: String,
    val state: String,
)

data class GitHubRunItem(
    val id: Long,
    val name: String,
    val status: String,
    val conclusion: String,
    val htmlUrl: String,
    val createdAt: String,
    val headBranch: String,
)

data class GitHubArtifactItem(
    val id: Long,
    val name: String,
    val sizeBytes: Long,
    val expired: Boolean,
)

data class GitHubRepoItem(
    val fullName: String,
    val name: String,
    val defaultBranch: String,
    val cloneUrl: String,
    val htmlUrl: String,
    val isPrivate: Boolean,
    val description: String,
)

data class LocalPhoneHardware(
    val device: String,
    val brand: String,
    val model: String,
    val board: String,
    val hardware: String,
    val abis: String,
    val androidVersion: String,
    val sdkInt: Int,
    val rootAvailable: Boolean,
)

object JsonParsers {
    fun parseTelemetry(json: JSONObject, source: String = "chroot"): SystemTelemetry {
        val memObj = json.optJSONObject("memory") ?: JSONObject()
        val thermObj = json.optJSONObject("thermals") ?: JSONObject()
        val psiMem = json.optJSONObject("psi")?.optJSONObject("memory") ?: JSONObject()
        val diskObj = json.optJSONObject("disk") ?: JSONObject()
        val loadArr = json.optJSONArray("load_avg")
        val procsArr = json.optJSONArray("top_processes") ?: JSONArray()
        val procs = buildList {
            for (i in 0 until procsArr.length()) {
                val p = procsArr.optJSONObject(i) ?: continue
                add(
                    BuildProcessInfo(
                        pid = p.optInt("pid"),
                        name = p.optString("name"),
                        rssMb = p.optInt("rss_mb"),
                        isBuildTool = p.optBoolean("is_build_tool"),
                        cmd = p.optString("cmd"),
                    )
                )
            }
        }
        return SystemTelemetry(
            source = source,
            arch = json.optString("arch"),
            kernelRelease = json.optString("kernel_release"),
            cpuCores = json.optInt("cpu_cores"),
            loadAvg1 = loadArr?.optDouble(0, 0.0) ?: 0.0,
            memory = MemoryTelemetry(
                memTotalMb = memObj.optInt("mem_total_mb"),
                memAvailableMb = memObj.optInt("mem_available_mb"),
                memUsedMb = memObj.optInt("mem_used_mb"),
                swapTotalMb = memObj.optInt("swap_total_mb"),
                swapFreeMb = memObj.optInt("swap_free_mb"),
                swapUsedMb = memObj.optInt("swap_used_mb"),
                cachedMb = memObj.optInt("cached_mb"),
            ),
            socTempC = thermObj.optDouble("soc_temp_c", 0.0),
            psiMemFullAvg10 = psiMem.optDouble("full_avg10", 0.0),
            diskFreeGb = diskObj.optDouble("free_gb", 0.0),
            diskTotalGb = diskObj.optDouble("total_gb", 0.0),
            diskUsedPct = diskObj.optDouble("used_pct", 0.0),
            topProcesses = procs,
        )
    }

    fun parseJob(obj: JSONObject): BuildJobInfo {
        val artArr = obj.optJSONArray("artifacts") ?: JSONArray()
        val artifacts = buildList {
            for (i in 0 until artArr.length()) {
                val v = artArr.optString(i)
                if (v.isNotBlank()) add(v)
            }
        }
        val exitCode = if (obj.isNull("exit_code")) null else obj.optInt("exit_code")
        return BuildJobInfo(
            jobId = obj.optString("job_id"),
            kind = obj.optString("kind"),
            title = obj.optString("title"),
            cwd = obj.optString("cwd"),
            status = obj.optString("status"),
            statusReason = obj.optString("status_reason"),
            exitCode = exitCode,
            createdAt = obj.optLong("created_at"),
            artifacts = artifacts,
            lineCount = obj.optInt("line_count"),
        )
    }

    fun parsePlanPreview(obj: JSONObject): BuildPlanPreview {
        val feasObj = obj.optJSONObject("feasibility") ?: JSONObject()
        val envObj = obj.optJSONObject("env") ?: JSONObject()
        val envMap = buildMap {
            val keys = envObj.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                put(k, envObj.optString(k))
            }
        }
        return BuildPlanPreview(
            pipeline = obj.optString("pipeline"),
            workDir = obj.optString("work_dir"),
            jobs = obj.optInt("jobs", 1),
            notes = jsonStringList(obj.optJSONArray("notes")),
            env = envMap,
            feasibility = FeasibilityInfo(
                status = feasObj.optString("status", "UNKNOWN"),
                canProceedLocal = feasObj.optBoolean("can_proceed_local", false),
                recommendedMode = feasObj.optString("recommended_mode", "cloud_github"),
                warnings = jsonStringList(feasObj.optJSONArray("warnings")),
                blockers = jsonStringList(feasObj.optJSONArray("blockers")),
                summary = feasObj.optString("summary"),
            ),
            aptCommand = obj.optString("apt_command"),
            script = obj.optString("script"),
        )
    }

    fun jsonStringList(arr: JSONArray?): List<String> {
        if (arr == null) return emptyList()
        return buildList {
            for (i in 0 until arr.length()) {
                val item = arr.optString(i)
                if (item.isNotBlank()) add(item)
            }
        }
    }
}
