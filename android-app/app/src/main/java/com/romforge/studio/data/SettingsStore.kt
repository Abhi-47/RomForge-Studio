package com.romforge.studio.data

import android.content.Context

data class AppSettings(
    val daemonHost: String = "127.0.0.1",
    val daemonPort: Int = 8790,
    val daemonToken: String = "",
    val chrootStartCmd: String = "su -c '/home/ubuntu/logs/romforge/engine/romforge_ctl.sh start'",
    val tokenReadCmd: String = "su -c 'cat /home/ubuntu/.config/romforge/daemon.token'",
    val survivalProfile: String = "conservative_8gb",
    val thermalPauseC: Float = 82f,
    val minAvailRamMb: Int = 450,
    val githubOwnerRepo: String = "Abhi-47/twrp_device_motorola_eqe",
    val githubToken: String = "",
    val githubRef: String = "main",
    val sshHost: String = "",
    val sshUser: String = "ubuntu",
    val sshPort: Int = 22,
    val sshRemoteDir: String = "~/romforge-remote",
) {
    val baseUrl: String
        get() = "http://${daemonHost.ifBlank { "127.0.0.1" }}:$daemonPort"
}

class SettingsStore(context: Context) {
    private val prefs = context.getSharedPreferences("romforge_prefs", Context.MODE_PRIVATE)

    fun load(): AppSettings = AppSettings(
        daemonHost = prefs.getString("daemon_host", "127.0.0.1") ?: "127.0.0.1",
        daemonPort = prefs.getInt("daemon_port", 8790),
        daemonToken = prefs.getString("daemon_token", "") ?: "",
        chrootStartCmd = prefs.getString(
            "chroot_start_cmd",
            "su -c '/home/ubuntu/logs/romforge/engine/romforge_ctl.sh start'",
        ) ?: "",
        tokenReadCmd = prefs.getString(
            "token_read_cmd",
            "su -c 'cat /home/ubuntu/.config/romforge/daemon.token'",
        ) ?: "",
        survivalProfile = prefs.getString("survival_profile", "conservative_8gb") ?: "conservative_8gb",
        thermalPauseC = prefs.getFloat("thermal_pause_c", 82f),
        minAvailRamMb = prefs.getInt("min_avail_ram_mb", 450),
        githubOwnerRepo = prefs.getString("gh_owner_repo", "Abhi-47/twrp_device_motorola_eqe") ?: "",
        githubToken = prefs.getString("gh_token", "") ?: "",
        githubRef = prefs.getString("gh_ref", "main") ?: "main",
        sshHost = prefs.getString("ssh_host", "") ?: "",
        sshUser = prefs.getString("ssh_user", "ubuntu") ?: "ubuntu",
        sshPort = prefs.getInt("ssh_port", 22),
        sshRemoteDir = prefs.getString("ssh_remote_dir", "~/romforge-remote") ?: "~/romforge-remote",
    )

    fun save(settings: AppSettings) {
        prefs.edit()
            .putString("daemon_host", settings.daemonHost.trim())
            .putInt("daemon_port", settings.daemonPort)
            .putString("daemon_token", settings.daemonToken.trim())
            .putString("chroot_start_cmd", settings.chrootStartCmd)
            .putString("token_read_cmd", settings.tokenReadCmd)
            .putString("survival_profile", settings.survivalProfile)
            .putFloat("thermal_pause_c", settings.thermalPauseC)
            .putInt("min_avail_ram_mb", settings.minAvailRamMb)
            .putString("gh_owner_repo", settings.githubOwnerRepo.trim())
            .putString("gh_token", settings.githubToken.trim())
            .putString("gh_ref", settings.githubRef.trim())
            .putString("ssh_host", settings.sshHost.trim())
            .putString("ssh_user", settings.sshUser.trim())
            .putInt("ssh_port", settings.sshPort)
            .putString("ssh_remote_dir", settings.sshRemoteDir.trim())
            .apply()
    }
}
