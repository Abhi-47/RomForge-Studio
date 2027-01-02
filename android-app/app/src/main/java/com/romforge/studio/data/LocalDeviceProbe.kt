package com.romforge.studio.data

import android.app.ActivityManager
import android.content.Context
import android.os.Build
import android.os.Environment
import android.os.StatFs
import java.io.File

class LocalDeviceProbe(private val context: Context) {

    fun inspectHardware(): LocalPhoneHardware {
        val suPaths = listOf("/system/bin/su", "/system/xbin/su", "/sbin/su", "/su/bin/su")
        val hasSu = suPaths.any { File(it).exists() }
        return LocalPhoneHardware(
            device = Build.DEVICE,
            brand = Build.BRAND,
            model = Build.MODEL,
            board = Build.BOARD,
            hardware = Build.HARDWARE,
            abis = Build.SUPPORTED_ABIS.joinToString(", "),
            androidVersion = Build.VERSION.RELEASE,
            sdkInt = Build.VERSION.SDK_INT,
            rootAvailable = hasSu,
        )
    }

    fun readAndroidTelemetry(): SystemTelemetry {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val mi = ActivityManager.MemoryInfo()
        am.getMemoryInfo(mi)

        val memInfoMap = readProcMeminfo()
        val totalMb = memInfoMap["MemTotal"] ?: (mi.totalMem / (1024 * 1024)).toInt()
        val availMb = memInfoMap["MemAvailable"] ?: (mi.availMem / (1024 * 1024)).toInt()
        val swapTotalMb = memInfoMap["SwapTotal"] ?: 0
        val swapFreeMb = memInfoMap["SwapFree"] ?: 0

        val stat = StatFs(Environment.getDataDirectory().path)
        val gb = 1024.0 * 1024.0 * 1024.0
        val totalGb = stat.totalBytes / gb
        val freeGb = stat.availableBytes / gb
        val usedPct = if (totalGb > 0) ((totalGb - freeGb) / totalGb) * 100.0 else 0.0

        return SystemTelemetry(
            source = "android-local",
            arch = Build.SUPPORTED_ABIS.firstOrNull() ?: "arm64-v8a",
            kernelRelease = System.getProperty("os.version") ?: "",
            cpuCores = Runtime.getRuntime().availableProcessors(),
            loadAvg1 = 0.0,
            memory = MemoryTelemetry(
                memTotalMb = totalMb,
                memAvailableMb = availMb,
                memUsedMb = (totalMb - availMb).coerceAtLeast(0),
                swapTotalMb = swapTotalMb,
                swapFreeMb = swapFreeMb,
                swapUsedMb = (swapTotalMb - swapFreeMb).coerceAtLeast(0),
                cachedMb = memInfoMap["Cached"] ?: 0,
            ),
            socTempC = readBatteryOrThermalFallback(),
            diskFreeGb = (freeGb * 10).toInt() / 10.0,
            diskTotalGb = (totalGb * 10).toInt() / 10.0,
            diskUsedPct = (usedPct * 10).toInt() / 10.0,
        )
    }

    private fun readProcMeminfo(): Map<String, Int> {
        val file = File("/proc/meminfo")
        if (!file.canRead()) return emptyMap()
        return runCatching {
            val out = mutableMapOf<String, Int>()
            file.forEachLine { line ->
                val idx = line.indexOf(':')
                if (idx > 0) {
                    val key = line.substring(0, idx).trim()
                    val num = line.substring(idx + 1).trim().split(Regex("\\s+")).firstOrNull()?.toIntOrNull()
                    if (num != null) out[key] = num / 1024
                }
            }
            out
        }.getOrDefault(emptyMap())
    }

    private fun readBatteryOrThermalFallback(): Double {
        return runCatching {
            val dir = File("/sys/class/thermal")
            val temps = dir.listFiles()
                ?.filter { it.name.startsWith("thermal_zone") }
                ?.mapNotNull { z ->
                    val t = File(z, "temp").takeIf { it.canRead() }?.readText()?.trim()?.toDoubleOrNull()
                    if (t != null) {
                        val c = if (kotlin.math.abs(t) > 200) t / 1000.0 else t
                        c.takeIf { it in 5.0..125.0 }
                    } else null
                } ?: emptyList()
            temps.maxOrNull() ?: 0.0
        }.getOrDefault(0.0)
    }

    /** Executes an explicit user-confirmed shell command (e.g. launching Ubuntu daemon via su). */
    fun runShellCommand(command: String): Pair<Int, String> {
        return runCatching {
            val proc = ProcessBuilder("sh", "-c", command)
                .redirectErrorStream(true)
                .start()
            val out = proc.inputStream.bufferedReader().readText()
            val code = proc.waitFor()
            code to out.trim()
        }.getOrElse { exc ->
            -1 to (exc.message ?: "Failed to execute shell command")
        }
    }

    // Auto-discovers the Ubuntu chroot rootfs across proc root symlinks and /data so root pairing
    // works regardless of where the chroot directory is mounted on the phone.
    fun smartStartAndPairChroot(
        customStartCmd: String,
        customTokenCmd: String,
        daemonAlreadyOnline: Boolean = false,
    ): Pair<Boolean, String> {
        val onlineFlag = if (daemonAlreadyOnline) "1" else "0"
        val autoDiscoverScript = """
            su -c '
              CTL="/home/ubuntu/logs/romforge/engine/romforge_ctl.sh"
              TOK="/home/ubuntu/.config/romforge/daemon.token"
              ONLINE="$onlineFlag"
              find_token() {
                if [ -r "${'$'}TOK" ]; then cat "${'$'}TOK"; return 0; fi
                for p in /proc/[0-9]*/root; do
                  if [ -r "${'$'}p${'$'}TOK" ]; then cat "${'$'}p${'$'}TOK"; return 0; fi
                done
                for d in /data/local/ubuntu /data/local/chroot /data/ubuntu /data/local/tmp/ubuntu /data/adb/ubuntu; do
                  if [ -r "${'$'}d${'$'}TOK" ]; then cat "${'$'}d${'$'}TOK"; return 0; fi
                done
                F="${'$'}(find /data -maxdepth 4 -path "*/home/ubuntu/.config/romforge/daemon.token" 2>/dev/null | head -n 1)"
                if [ -n "${'$'}F" ] && [ -r "${'$'}F" ]; then cat "${'$'}F"; return 0; fi
                return 1
              }
              if [ "${'$'}ONLINE" = "1" ]; then
                T="${'$'}(find_token)"
                if [ -n "${'$'}T" ]; then echo "${'$'}T"; exit 0; fi
              fi
              if [ -x "${'$'}CTL" ]; then
                su - ubuntu -c "${'$'}CTL start" >/dev/null 2>&1 || sh "${'$'}CTL" start >/dev/null 2>&1
                T="${'$'}(find_token)"
                if [ -n "${'$'}T" ]; then echo "${'$'}T"; exit 0; fi
              fi
              ROOTFS=""
              for p in /proc/[0-9]*/root; do
                if [ -x "${'$'}p${'$'}CTL" ]; then
                  ROOTFS="${'$'}p"
                  break
                fi
              done
              if [ -z "${'$'}ROOTFS" ]; then
                for d in /data/local/ubuntu /data/local/chroot /data/ubuntu /data/local/tmp/ubuntu /data/adb/ubuntu; do
                  if [ -x "${'$'}d${'$'}CTL" ]; then ROOTFS="${'$'}d"; break; fi
                done
              fi
              if [ -z "${'$'}ROOTFS" ]; then
                FOUND="${'$'}(find /data -maxdepth 4 -path "*/home/ubuntu/logs/romforge/engine/romforge_ctl.sh" 2>/dev/null | head -n 1)"
                if [ -n "${'$'}FOUND" ]; then
                  ROOTFS="${'$'}{FOUND%/home/ubuntu/logs/romforge/engine/romforge_ctl.sh}"
                fi
              fi
              if [ -z "${'$'}ROOTFS" ]; then
                echo "ERR: Could not locate Ubuntu chroot under /proc or /data. Paste token from Lab."
                exit 2
              fi
              if [ ! -e "${'$'}ROOTFS/proc/1" ]; then
                mount -t proc proc "${'$'}ROOTFS/proc" 2>/dev/null || true
                mount -t sysfs sysfs "${'$'}ROOTFS/sys" 2>/dev/null || true
                mount --bind /dev "${'$'}ROOTFS/dev" 2>/dev/null || true
              fi
              chroot "${'$'}ROOTFS" /bin/su - ubuntu -c "${'$'}CTL start" >&2
              T="${'$'}(find_token)"
              if [ -n "${'$'}T" ]; then echo "${'$'}T"; exit 0; fi
              echo "ERR: Daemon started but daemon.token not readable"
              exit 3
            '
        """.trimIndent()

        // Ignore legacy un-chrooted default commands persisted from earlier app versions
        val isLegacyOrEmpty = customStartCmd.isBlank() ||
            (customStartCmd.contains("/home/ubuntu/logs/romforge") && !customStartCmd.contains("chroot"))
        if (!isLegacyOrEmpty) {
            val (c1, o1) = runShellCommand(customStartCmd)
            if (c1 == 0 && customTokenCmd.isNotBlank()) {
                val (c2, o2) = runShellCommand(customTokenCmd)
                val tok = o2.lineSequence().firstOrNull()?.trim().orEmpty()
                if (c2 == 0 && tok.length >= 20) return true to tok
            }
            return false to "Custom start exited $c1: $o1"
        }

        val (code, out) = runShellCommand(autoDiscoverScript)
        val token = out.lineSequence().lastOrNull { it.trim().length >= 20 && !it.contains(" ") }?.trim().orEmpty()
        return if (code == 0 && token.length >= 20) {
            true to token
        } else {
            false to out.ifBlank { "Root shell exited $code (grant root or paste token manually)" }
        }
    }
}
