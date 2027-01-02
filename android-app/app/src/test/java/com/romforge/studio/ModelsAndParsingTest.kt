package com.romforge.studio

import com.romforge.studio.data.AppSettings
import com.romforge.studio.data.JsonParsers
import com.romforge.studio.data.PresetCatalog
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

    @Test
    fun parsesCatalogPresetsSafely() {
        val defaults = PresetCatalog.defaults()
        assertTrue(defaults.roms.size >= 10)
        assertTrue(defaults.recoveries.size >= 6)
        assertTrue(defaults.devices.any { it.codename == "eqe" })

        val serverJson = JSONObject()
            .put("roms", JSONArray().put(
                JSONObject()
                    .put("id", "lineage-22.1")
                    .put("label", "LineageOS 22.1")
                    .put("manifest_url", "https://github.com/LineageOS/android.git")
                    .put("branch", "lineage-22.1")
                    .put("lunch_prefix", "lineage")
                    .put("target", "bacon"),
            ))
        val parsed = PresetCatalog.parseServerCatalog(serverJson)
        assertEquals(1, parsed.roms.size)
        assertEquals("lineage-22.1", parsed.roms.first().id)
        assertEquals(defaults.recoveries.size, parsed.recoveries.size)
    }

    @Test
    fun autoMatchesUserReposAndBuildsRoomservice() {
        val matched = PresetCatalog.autoMatchRepos("eqe", "motorola", PresetCatalog.defaultUserRepos)
        assertEquals("Abhi-47/android_device_motorola_eqe", matched.deviceRepo?.fullName)
        assertEquals("Abhi-47/proprietary_vendor_motorola_eqe", matched.vendorRepo?.fullName)
        assertEquals("Abhi-47/android_kernel_motorola_sm7550", matched.kernelRepo?.fullName)
        assertEquals("Abhi-47/twrp_device_motorola_eqe", matched.recoveryRepo?.fullName)

        val xml = PresetCatalog.buildAutoRoomserviceXml(
            codename = "eqe",
            brand = "motorola",
            deviceRepo = matched.deviceRepo,
            vendorRepo = matched.vendorRepo,
            kernelRepo = matched.kernelRepo,
            extras = matched.extras,
        )
        assertTrue(xml.contains("Abhi-47/android_device_motorola_eqe"))
        assertTrue(xml.contains("kernel-lts-210-correct"))
        assertTrue(xml.contains("Abhi-47/android_hardware_motorola"))
    }
}
