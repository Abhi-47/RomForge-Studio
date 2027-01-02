package com.romforge.studio.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.isActive
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL

class EngineClient {

    private fun request(
        baseUrl: String,
        path: String,
        method: String,
        token: String,
        body: JSONObject? = null,
        timeoutMs: Int = 15000,
    ): Pair<Int, String> {
        val url = URL("$baseUrl$path")
        val conn = (url.openConnection() as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = 5000
            readTimeout = timeoutMs
            setRequestProperty("Accept", "application/json")
            if (token.isNotBlank()) {
                setRequestProperty("Authorization", "Bearer $token")
            }
            if (body != null) {
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
            }
        }
        return try {
            if (body != null) {
                conn.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val text = stream?.bufferedReader()?.readText().orEmpty()
            code to text
        } finally {
            conn.disconnect()
        }
    }

    fun checkHealth(settings: AppSettings): EngineHealth {
        return runCatching {
            val (code, text) = request(settings.baseUrl, "/api/health", "GET", "", timeoutMs = 4000)
            if (code !in 200..299) {
                EngineHealth(online = false, error = "HTTP $code")
            } else {
                val obj = JSONObject(text)
                EngineHealth(
                    online = obj.optString("status") == "ok",
                    version = obj.optString("version"),
                    arch = obj.optString("arch"),
                    memTotalMb = obj.optInt("mem_total_mb"),
                    swapTotalMb = obj.optInt("swap_total_mb"),
                    authRequired = obj.optBoolean("auth_required", true),
                )
            }
        }.getOrElse { exc ->
            EngineHealth(online = false, error = exc.message ?: "Daemon unreachable")
        }
    }

    fun fetchTelemetry(settings: AppSettings): Result<SystemTelemetry> = runCatching {
        val (code, text) = request(settings.baseUrl, "/api/telemetry", "GET", settings.daemonToken)
        requireOk(code, text)
        JsonParsers.parseTelemetry(JSONObject(text), source = "ubuntu-chroot")
    }

    fun fetchPreflight(settings: AppSettings): Result<PreflightReport> = runCatching {
        val (code, text) = request(settings.baseUrl, "/api/preflight", "GET", settings.daemonToken)
        requireOk(code, text)
        val obj = JSONObject(text)
        val toolsObj = obj.optJSONObject("tools") ?: JSONObject()
        val toolsMap = buildMap {
            val keys = toolsObj.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                put(k, toolsObj.optBoolean(k))
            }
        }
        PreflightReport(
            arch = obj.optString("arch"),
            tools = toolsMap,
            missingKernelPackages = JsonParsers.jsonStringList(obj.optJSONArray("missing_kernel_packages")),
            missingRomPackages = JsonParsers.jsonStringList(obj.optJSONArray("missing_rom_packages")),
            kernelAptCommand = obj.optString("kernel_apt_command"),
            romAptCommand = obj.optString("rom_apt_command"),
            repoHint = obj.optString("repo_tool_install_hint"),
        )
    }

    fun fetchSwapPlan(settings: AppSettings, targetKind: String, sizeGb: Int? = null): Result<SwapPlanResult> = runCatching {
        val payload = JSONObject().put("target_kind", targetKind)
        if (sizeGb != null) payload.put("size_gb", sizeGb)
        val (code, text) = request(settings.baseUrl, "/api/swap/plan", "POST", settings.daemonToken, payload)
        requireOk(code, text)
        val obj = JSONObject(text)
        val analysis = obj.optJSONObject("analysis") ?: JSONObject()
        val scripts = obj.optJSONObject("scripts") ?: JSONObject()
        SwapPlanResult(
            recommendedTotalGb = analysis.optInt("recommended_total_swap_gb", 16),
            additionalGb = analysis.optInt("additional_swap_gb", 0),
            needsSwap = analysis.optBoolean("needs_swap", true),
            setupScript = scripts.optString("setup_script"),
            teardownScript = scripts.optString("teardown_script"),
            notes = JsonParsers.jsonStringList(analysis.optJSONArray("notes")),
        )
    }

    fun discoverTrees(settings: AppSettings): Result<List<DeviceTreeInfo>> = runCatching {
        val (code, text) = request(settings.baseUrl, "/api/trees/discover", "GET", settings.daemonToken)
        requireOk(code, text)
        val arr = JSONObject(text).optJSONArray("trees") ?: JSONArray()
        buildList {
            for (i in 0 until arr.length()) {
                val t = arr.optJSONObject(i) ?: continue
                val board = t.optJSONObject("board") ?: JSONObject()
                val files = t.optJSONObject("files") ?: JSONObject()
                add(
                    DeviceTreeInfo(
                        path = t.optString("path"),
                        name = t.optString("name"),
                        arch = board.optString("TARGET_ARCH", "arm64"),
                        platform = board.optString("TARGET_BOARD_PLATFORM", ""),
                        abUpdater = board.optString("AB_OTA_UPDATER") == "true",
                        hasTestScript = files.optBoolean("test_tree.py", false),
                        workflows = JsonParsers.jsonStringList(t.optJSONArray("workflows")),
                    )
                )
            }
        }
    }

    fun generateDeviceTree(settings: AppSettings, payload: JSONObject): Result<TreeBundleResult> = runCatching {
        val (code, text) = request(settings.baseUrl, "/api/trees/generate", "POST", settings.daemonToken, payload)
        requireOk(code, text)
        val obj = JSONObject(text)
        val filesObj = obj.optJSONObject("files") ?: JSONObject()
        val filesMap = buildMap {
            val keys = filesObj.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                put(k, filesObj.optString(k))
            }
        }
        TreeBundleResult(
            codename = obj.optString("codename"),
            brand = obj.optString("brand"),
            lunchTarget = obj.optString("lunch_target"),
            files = filesMap,
            writtenPaths = JsonParsers.jsonStringList(obj.optJSONArray("written_paths")),
        )
    }

    fun planOrStartBuild(
        settings: AppSettings,
        endpoint: String,
        payload: JSONObject,
    ): Result<Pair<BuildPlanPreview, BuildJobInfo?>> = runCatching {
        val (code, text) = request(settings.baseUrl, endpoint, "POST", settings.daemonToken, payload, timeoutMs = 20000)
        requireOk(code, text)
        val obj = JSONObject(text)
        val planObj = if (obj.has("plan")) obj.getJSONObject("plan") else obj
        val jobObj = obj.optJSONObject("job")
        JsonParsers.parsePlanPreview(planObj) to jobObj?.let { JsonParsers.parseJob(it) }
    }

    fun listJobs(settings: AppSettings): Result<List<BuildJobInfo>> = runCatching {
        val (code, text) = request(settings.baseUrl, "/api/jobs", "GET", settings.daemonToken)
        requireOk(code, text)
        val arr = JSONObject(text).optJSONArray("jobs") ?: JSONArray()
        buildList {
            for (i in 0 until arr.length()) {
                arr.optJSONObject(i)?.let { add(JsonParsers.parseJob(it)) }
            }
        }
    }

    fun getJobLogs(settings: AppSettings, jobId: String, tail: Int = 400): Result<Pair<BuildJobInfo, List<String>>> = runCatching {
        val (code, text) = request(settings.baseUrl, "/api/jobs/$jobId/logs?tail=$tail", "GET", settings.daemonToken)
        requireOk(code, text)
        val obj = JSONObject(text)
        val job = JsonParsers.parseJob(obj.getJSONObject("job"))
        val lines = JsonParsers.jsonStringList(obj.optJSONArray("lines"))
        job to lines
    }

    fun controlJob(settings: AppSettings, jobId: String, action: String): Result<String> = runCatching {
        val (code, text) = request(settings.baseUrl, "/api/jobs/$jobId/$action", "POST", settings.daemonToken, JSONObject())
        requireOk(code, text)
        JSONObject(text).optString("message", "OK")
    }

    fun renderWorkflowYaml(settings: AppSettings, payload: JSONObject): Result<String> = runCatching {
        val (code, text) = request(settings.baseUrl, "/api/cloud/github/template", "POST", settings.daemonToken, payload)
        requireOk(code, text)
        JSONObject(text).optString("yaml")
    }

    fun testSsh(settings: AppSettings): Result<Pair<Boolean, String>> = runCatching {
        val payload = JSONObject()
            .put("host", settings.sshHost)
            .put("user", settings.sshUser)
            .put("port", settings.sshPort)
        val (code, text) = request(settings.baseUrl, "/api/cloud/ssh/test", "POST", settings.daemonToken, payload)
        requireOk(code, text)
        val obj = JSONObject(text)
        val ok = obj.optBoolean("ok")
        val msg = if (ok) obj.optString("stdout") else obj.optString("stderr").ifBlank { obj.optString("error") }
        ok to msg
    }

    fun startSshBuild(settings: AppSettings, script: String): Result<BuildJobInfo> = runCatching {
        val payload = JSONObject()
            .put("host", settings.sshHost)
            .put("user", settings.sshUser)
            .put("port", settings.sshPort)
            .put("remote_dir", settings.sshRemoteDir)
            .put("script", script)
        val (code, text) = request(settings.baseUrl, "/api/cloud/ssh/start", "POST", settings.daemonToken, payload)
        requireOk(code, text)
        JsonParsers.parseJob(JSONObject(text).getJSONObject("job"))
    }

    fun inspectTree(settings: AppSettings, treePath: String): Result<String> = runCatching {
        val payload = JSONObject().put("path", treePath)
        val (code, text) = request(settings.baseUrl, "/api/trees/inspect", "POST", settings.daemonToken, payload)
        requireOk(code, text)
        JSONObject(text).toString(2)
    }

    fun fetchCatalog(settings: AppSettings): Result<CatalogData> = runCatching {
        val (code, text) = request(settings.baseUrl, "/api/catalog", "GET", settings.daemonToken)
        requireOk(code, text)
        PresetCatalog.parseServerCatalog(JSONObject(text))
    }

    fun scanDefconfigs(settings: AppSettings, localSourceDir: String): Result<List<String>> = runCatching {
        val payload = JSONObject().put("local_source_dir", localSourceDir)
        val (code, text) = request(settings.baseUrl, "/api/builds/kernel/defconfigs", "POST", settings.daemonToken, payload)
        requireOk(code, text)
        JsonParsers.jsonStringList(JSONObject(text).optJSONArray("defconfigs"))
    }

    fun probeAdbProps(settings: AppSettings): Result<Map<String, String>> = runCatching {
        val (code, text) = request(settings.baseUrl, "/api/adb/props", "GET", settings.daemonToken)
        requireOk(code, text)
        val obj = JSONObject(text)
        if (!obj.optBoolean("ok", false)) {
            error(obj.optString("error", "No ADB device connected"))
        }
        val propsObj = obj.optJSONObject("props") ?: JSONObject()
        buildMap {
            val keys = propsObj.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                put(k, propsObj.optString(k))
            }
        }
    }

    fun installMissingModules(settings: AppSettings, targetKind: String): Result<BuildJobInfo?> = runCatching {
        val payload = JSONObject().put("target_kind", targetKind)
        val (code, text) = request(settings.baseUrl, "/api/preflight/install", "POST", settings.daemonToken, payload, timeoutMs = 20000)
        requireOk(code, text)
        val obj = JSONObject(text)
        if (obj.optBoolean("already_installed", false)) {
            null
        } else {
            JsonParsers.parseJob(obj.getJSONObject("job"))
        }
    }

    fun streamJobLogs(settings: AppSettings, jobId: String): Flow<String> = flow {
        val url = URL("${settings.baseUrl}/api/jobs/$jobId/stream?tail=400")
        val conn = (url.openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 5000
            readTimeout = 30000
            setRequestProperty("Accept", "text/event-stream")
            if (settings.daemonToken.isNotBlank()) {
                setRequestProperty("Authorization", "Bearer ${settings.daemonToken}")
            }
        }
        try {
            if (conn.responseCode !in 200..299) {
                emit("[STREAM ERROR] HTTP ${conn.responseCode}")
                return@flow
            }
            BufferedReader(InputStreamReader(conn.inputStream, Charsets.UTF_8)).use { reader ->
                while (currentCoroutineContext().isActive) {
                    val line = reader.readLine() ?: break
                    if (line.startsWith("data: ")) {
                        val rawJson = line.removePrefix("data: ").trim()
                        val obj = runCatching { JSONObject(rawJson) }.getOrNull() ?: continue
                        if (obj.optBoolean("done", false)) {
                            break
                        }
                        if (obj.has("line")) {
                            emit(obj.optString("line"))
                        }
                    }
                }
            }
        } finally {
            conn.disconnect()
        }
    }.flowOn(Dispatchers.IO)

    private fun requireOk(code: Int, text: String) {
        if (code in 200..299) return
        val err = runCatching { JSONObject(text).optString("error") }.getOrNull()
        throw IllegalStateException(err?.takeIf { it.isNotBlank() } ?: "HTTP $code: $text")
    }
}
