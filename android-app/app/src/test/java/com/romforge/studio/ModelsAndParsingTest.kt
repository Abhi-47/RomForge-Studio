package com.romforge.studio

import com.romforge.studio.data.AppSettings
import com.romforge.studio.data.JsonParsers
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ModelsAndParsingTest {
    @Test
    fun appSettingsBuildsLocalhostBaseUrl() {
        val settings = AppSettings(daemonHost = "", daemonPort = 8790)
        assertEquals("http://127.0.0.1:8790", settings.baseUrl)
    }

    @Test
    fun parsesTelemetryAndPlanPreview() {
        val teleJson = JSONObject()
            .put("arch", "aarch64")
            .put("cpu_cores", 7)
            .put(
                "memory",
                JSONObject()
                    .put("mem_total_mb", 7168)
                    .put("mem_available_mb", 1800)
                    .put("mem_used_mb", 5368)
                    .put("swap_total_mb", 16384)
                    .put("swap_free_mb", 15000)
                    .put("swap_used_mb", 1384),
            )
            .put("thermals", JSONObject().put("soc_temp_c", 54.2))
            .put("disk", JSONObject().put("free_gb", 170.5).put("total_gb", 226.0).put("used_pct", 24.5))
            .put("load_avg", JSONArray().put(1.25))

        val tele = JsonParsers.parseTelemetry(teleJson, source = "test")
        assertEquals("aarch64", tele.arch)
        assertEquals(7168, tele.memory.memTotalMb)
        assertEquals(54.2, tele.socTempC, 0.01)

        val planJson = JSONObject()
            .put("pipeline", "rom")
            .put("jobs", 1)
            .put(
                "feasibility",
                JSONObject()
                    .put("status", "CLOUD_RECOMMENDED")
                    .put("can_proceed_local", false)
                    .put("summary", "Needs swap and x86_64 emulation"),
            )
        val plan = JsonParsers.parsePlanPreview(planJson)
        assertEquals("rom", plan.pipeline)
        assertFalse(plan.feasibility.canProceedLocal)
        assertTrue(plan.feasibility.summary.contains("swap"))
    }
}
