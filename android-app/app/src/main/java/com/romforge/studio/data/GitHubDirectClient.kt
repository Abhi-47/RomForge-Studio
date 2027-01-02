package com.romforge.studio.data

import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/**
 * Direct HTTPS client to api.github.com so Cloud Offload works even when the local Ubuntu daemon is stopped.
 */
class GitHubDirectClient {

    private fun request(method: String, path: String, token: String, payload: JSONObject? = null): Pair<Int, String> {
        val url = URL("https://api.github.com$path")
        val conn = (url.openConnection() as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = 8000
            readTimeout = 15000
            setRequestProperty("Accept", "application/vnd.github+json")
            setRequestProperty("X-GitHub-Api-Version", "2022-11-28")
            setRequestProperty("User-Agent", "RomForge-Studio-Android/0.1")
            if (token.isNotBlank()) {
                setRequestProperty("Authorization", "Bearer ${token.trim()}")
            }
            if (payload != null) {
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
            }
        }
        return try {
            if (payload != null) {
                conn.outputStream.use { it.write(payload.toString().toByteArray(Charsets.UTF_8)) }
            }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            code to (stream?.bufferedReader()?.readText().orEmpty())
        } finally {
            conn.disconnect()
        }
    }

    fun listWorkflows(ownerRepo: String, token: String): Result<List<GitHubWorkflowItem>> = runCatching {
        val (code, text) = request("GET", "/repos/$ownerRepo/actions/workflows", token)
        if (code !in 200..299) error(parseError(code, text))
        val arr = JSONObject(text).optJSONArray("workflows") ?: JSONArray()
        buildList {
            for (i in 0 until arr.length()) {
                val w = arr.optJSONObject(i) ?: continue
                add(
                    GitHubWorkflowItem(
                        id = w.optLong("id"),
                        name = w.optString("name"),
                        path = w.optString("path"),
                        state = w.optString("state"),
                    )
                )
            }
        }
    }

    fun listRuns(ownerRepo: String, token: String): Result<List<GitHubRunItem>> = runCatching {
        val (code, text) = request("GET", "/repos/$ownerRepo/actions/runs?per_page=10", token)
        if (code !in 200..299) error(parseError(code, text))
        val arr = JSONObject(text).optJSONArray("workflow_runs") ?: JSONArray()
        buildList {
            for (i in 0 until arr.length()) {
                val r = arr.optJSONObject(i) ?: continue
                add(
                    GitHubRunItem(
                        id = r.optLong("id"),
                        name = r.optString("name"),
                        status = r.optString("status"),
                        conclusion = r.optString("conclusion"),
                        htmlUrl = r.optString("html_url"),
                        createdAt = r.optString("created_at"),
                        headBranch = r.optString("head_branch"),
                    )
                )
            }
        }
    }

    fun dispatchWorkflow(
        ownerRepo: String,
        workflowId: String,
        ref: String,
        inputs: Map<String, String>,
        token: String,
    ): Result<Unit> = runCatching {
        val payload = JSONObject().put("ref", ref)
        if (inputs.isNotEmpty()) {
            val inputObj = JSONObject()
            inputs.forEach { (k, v) -> if (v.isNotBlank()) inputObj.put(k, v) }
            if (inputObj.length() > 0) {
                payload.put("inputs", inputObj)
            }
        }
        val (code, text) = request("POST", "/repos/$ownerRepo/actions/workflows/$workflowId/dispatches", token, payload)
        if (code !in 200..299) error(parseError(code, text))
    }

    fun listArtifacts(ownerRepo: String, runId: Long, token: String): Result<List<GitHubArtifactItem>> = runCatching {
        val (code, text) = request("GET", "/repos/$ownerRepo/actions/runs/$runId/artifacts", token)
        if (code !in 200..299) error(parseError(code, text))
        val arr = JSONObject(text).optJSONArray("artifacts") ?: JSONArray()
        buildList {
            for (i in 0 until arr.length()) {
                val a = arr.optJSONObject(i) ?: continue
                add(
                    GitHubArtifactItem(
                        id = a.optLong("id"),
                        name = a.optString("name"),
                        sizeBytes = a.optLong("size_in_bytes"),
                        expired = a.optBoolean("expired", false),
                    )
                )
            }
        }
    }

    fun listUserRepos(username: String, token: String): Result<List<GitHubRepoItem>> = runCatching {
        val path = if (token.isNotBlank()) {
            "/user/repos?per_page=100&sort=updated&affiliation=owner"
        } else {
            "/users/${username.trim()}/repos?per_page=100&sort=updated"
        }
        val (code, text) = request("GET", path, token)
        if (code !in 200..299) error(parseError(code, text))
        val arr = JSONArray(text)
        buildList {
            for (i in 0 until arr.length()) {
                val r = arr.optJSONObject(i) ?: continue
                add(
                    GitHubRepoItem(
                        fullName = r.optString("full_name"),
                        name = r.optString("name"),
                        defaultBranch = r.optString("default_branch", "main"),
                        cloneUrl = r.optString("clone_url"),
                        htmlUrl = r.optString("html_url"),
                        isPrivate = r.optBoolean("private", false),
                        description = r.optString("description"),
                    )
                )
            }
        }
    }

    private fun parseError(code: Int, text: String): String {
        val msg = runCatching { JSONObject(text).optString("message") }.getOrNull()
        return msg?.takeIf { it.isNotBlank() } ?: "GitHub HTTP $code"
    }
}
