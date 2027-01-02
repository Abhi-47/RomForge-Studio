package com.romforge.studio.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import java.util.Locale
import com.romforge.studio.data.PresetCatalog
import com.romforge.studio.ui.components.CodeBlockBox
import com.romforge.studio.ui.components.ForgeCard
import com.romforge.studio.ui.components.ForgeDropdown
import com.romforge.studio.ui.components.StatusPill
import com.romforge.studio.ui.theme.ForgeColors
import com.romforge.studio.vm.StudioUiState
import com.romforge.studio.vm.StudioViewModel

@Composable
fun CloudScreen(
    state: StudioUiState,
    vm: StudioViewModel,
) {
    val context = LocalContext.current
    var ghUser by rememberSaveable(state.settings.githubUsername) { mutableStateOf(state.settings.githubUsername) }
    var repo by rememberSaveable(state.settings.githubOwnerRepo) { mutableStateOf(state.settings.githubOwnerRepo) }
    var ref by rememberSaveable(state.settings.githubRef) { mutableStateOf(state.settings.githubRef) }
    var token by rememberSaveable(state.settings.githubToken) { mutableStateOf(state.settings.githubToken) }
    var selectedPresetId by rememberSaveable { mutableStateOf("none") }
    var workflowInputsText by rememberSaveable(state.cloudDispatchInputs) { mutableStateOf(state.cloudDispatchInputs) }

    var sshHost by rememberSaveable(state.settings.sshHost) { mutableStateOf(state.settings.sshHost) }
    var sshUser by rememberSaveable(state.settings.sshUser) { mutableStateOf(state.settings.sshUser) }
    var sshPort by rememberSaveable(state.settings.sshPort) { mutableStateOf(state.settings.sshPort.toString()) }
    var sshDir by rememberSaveable(state.settings.sshRemoteDir) { mutableStateOf(state.settings.sshRemoteDir) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("Cloud & Remote Offload", style = MaterialTheme.typography.headlineSmall)

        // GitHub Actions Section
        ForgeCard {
            Text("GitHub Actions Builder", style = MaterialTheme.typography.titleMedium)
            Text(
                "Pick a repository or enter your own to list workflows, dispatch builds with preset inputs, and inspect artifacts.",
                style = MaterialTheme.typography.bodyMedium,
                color = ForgeColors.TextMuted,
            )

            if (state.myRepos.isNotEmpty()) {
                val sortedRepos = state.myRepos.sortedByDescending {
                    it.name.contains("device", true) ||
                        it.name.contains("kernel", true) ||
                        it.name.contains("vendor", true) ||
                        it.name.contains("twrp", true) ||
                        it.name.contains("rom", true)
                }
                ForgeDropdown(
                    label = "My GitHub Repositories (${sortedRepos.size})",
                    items = sortedRepos,
                    selectedLabel = sortedRepos.firstOrNull { it.fullName == repo }?.let { "${it.name} (${it.defaultBranch})" } ?: repo,
                    itemLabel = { "${it.name} (${it.defaultBranch})${if (it.isPrivate) " [private]" else ""}" },
                    onSelect = { selected ->
                        repo = selected.fullName
                        ref = selected.defaultBranch
                        vm.selectCloudRepo(selected.fullName, selected.defaultBranch)
                    },
                )
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(value = ghUser, onValueChange = { ghUser = it }, label = { Text("GitHub User") }, singleLine = true, modifier = Modifier.weight(1f))
                OutlinedTextField(value = ref, onValueChange = { ref = it }, label = { Text("Branch / Ref") }, singleLine = true, modifier = Modifier.weight(1f))
            }
            OutlinedTextField(value = repo, onValueChange = { repo = it }, label = { Text("Repository (owner/repo)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(
                value = token,
                onValueChange = { token = it },
                label = { Text("GitHub PAT (actions:write, contents:read)") },
                visualTransformation = PasswordVisualTransformation(),
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = {
                        vm.updateSettings(
                            state.settings.copy(
                                githubUsername = ghUser,
                                githubOwnerRepo = repo,
                                githubRef = ref,
                                githubToken = token,
                            )
                        )
                    }
                ) { Text("Save") }
                Button(
                    onClick = {
                        vm.updateSettings(
                            state.settings.copy(
                                githubUsername = ghUser,
                                githubOwnerRepo = repo,
                                githubRef = ref,
                                githubToken = token,
                            )
                        )
                        vm.refreshGitHubActions()
                    },
                    enabled = !state.busyAction,
                ) {
                    Icon(Icons.Rounded.Refresh, contentDescription = null)
                    Text(" Sync Workflows & Runs")
                }
            }

            if (state.workflows.isNotEmpty()) {
                ForgeDropdown(
                    label = "Dispatch Inputs Preset",
                    items = PresetCatalog.workflowInputPresets,
                    selectedLabel = PresetCatalog.workflowInputPresets.firstOrNull { it.id == selectedPresetId }?.label ?: "Select preset",
                    itemLabel = { it.label },
                    onSelect = { opt ->
                        selectedPresetId = opt.id
                        workflowInputsText = opt.subtitle
                    },
                )
                OutlinedTextField(
                    value = workflowInputsText,
                    onValueChange = { workflowInputsText = it },
                    label = { Text("Workflow Inputs (key=value per line)") },
                    minLines = 2,
                    modifier = Modifier.fillMaxWidth(),
                )
                if (workflowInputsText.isNotBlank()) {
                    TextButton(onClick = {
                        selectedPresetId = "none"
                        workflowInputsText = ""
                    }) { Text("Clear Inputs (for workflows without inputs)") }
                }
                val parsedInputs = workflowInputsText
                    .lineSequence()
                    .mapNotNull { line ->
                        val idx = line.indexOf('=')
                        if (idx > 0) line.substring(0, idx).trim() to line.substring(idx + 1).trim() else null
                    }
                    .toMap()
                Text("Available Workflows", style = MaterialTheme.typography.labelMedium, color = ForgeColors.CyanAccent)
                state.workflows.forEach { wf ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(wf.name, style = MaterialTheme.typography.bodyMedium)
                            Text(wf.path, style = MaterialTheme.typography.bodySmall, color = ForgeColors.TextMuted)
                        }
                        Button(
                            onClick = { vm.dispatchGitHubWorkflow(wf.id.toString(), parsedInputs) },
                            enabled = !state.busyAction && token.isNotBlank(),
                        ) {
                            Icon(Icons.Rounded.PlayArrow, contentDescription = null)
                            Text(" Dispatch")
                        }
                    }
                }
            }

            if (state.runs.isNotEmpty()) {
                Text("Recent Runs", style = MaterialTheme.typography.labelMedium, color = ForgeColors.CyanAccent)
                state.runs.take(5).forEach { run ->
                    val statusColor = when {
                        run.conclusion == "success" -> ForgeColors.EmeraldOk
                        run.conclusion == "failure" || run.conclusion == "cancelled" -> ForgeColors.CrimsonErr
                        run.status == "in_progress" || run.status == "queued" -> ForgeColors.CyanAccent
                        else -> ForgeColors.AmberWarn
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("${run.name} (${run.headBranch})", style = MaterialTheme.typography.bodyMedium)
                                Text(run.createdAt, style = MaterialTheme.typography.bodySmall, color = ForgeColors.TextMuted)
                            }
                            StatusPill(label = run.conclusion.ifBlank { run.status }.uppercase(), color = statusColor)
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(
                                onClick = {
                                    runCatching {
                                        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(run.htmlUrl)))
                                    }
                                }
                            ) { Text("Open Run") }
                            if (run.conclusion == "success") {
                                OutlinedButton(onClick = { vm.loadRunArtifacts(run.id) }) {
                                    Text("Artifacts")
                                }
                            }
                        }
                        state.runArtifacts[run.id]?.forEach { art ->
                            val sizeMb = String.format(Locale.US, "%.1f MB", art.sizeBytes / (1024.0 * 1024.0))
                            Text(
                                "• ${art.name} ($sizeMb) — download via Open Run",
                                style = MaterialTheme.typography.bodySmall,
                                color = ForgeColors.EmeraldOk,
                            )
                        }
                    }
                }
            }
        }

        if (state.workflowYamlPreview.isNotBlank()) {
            ForgeCard {
                Text("Exportable Custom ROM Workflow YAML", style = MaterialTheme.typography.titleMedium)
                CodeBlockBox(
                    title = ".github/workflows/build-rom.yml",
                    code = state.workflowYamlPreview,
                    onCopied = { vm.showBanner(it) },
                )
            }
        }

        // Remote SSH x86_64 Node
        ForgeCard {
            Text("Remote x86_64 SSH Build Server", style = MaterialTheme.typography.titleMedium)
            Text(
                "Connect to a home PC or cloud VM (e.g. 32 GB+ x86_64 Linux) via SSH key auth in Ubuntu chroot.",
                style = MaterialTheme.typography.bodyMedium,
                color = ForgeColors.TextMuted,
            )
            OutlinedTextField(value = sshHost, onValueChange = { sshHost = it }, label = { Text("SSH Host / IP") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(value = sshUser, onValueChange = { sshUser = it }, label = { Text("User") }, singleLine = true, modifier = Modifier.weight(1.2f))
                OutlinedTextField(value = sshPort, onValueChange = { sshPort = it }, label = { Text("Port") }, singleLine = true, modifier = Modifier.weight(0.8f))
            }
            OutlinedTextField(value = sshDir, onValueChange = { sshDir = it }, label = { Text("Remote Workspace") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = {
                        vm.updateSettings(
                            state.settings.copy(
                                sshHost = sshHost,
                                sshUser = sshUser,
                                sshPort = sshPort.toIntOrNull() ?: 22,
                                sshRemoteDir = sshDir,
                            )
                        )
                    }
                ) { Text("Save") }
                Button(
                    onClick = {
                        vm.updateSettings(
                            state.settings.copy(
                                sshHost = sshHost,
                                sshUser = sshUser,
                                sshPort = sshPort.toIntOrNull() ?: 22,
                                sshRemoteDir = sshDir,
                            )
                        )
                        vm.testRemoteSsh()
                    },
                    enabled = state.health.online && sshHost.isNotBlank() && !state.busyAction,
                ) { Text("Test SSH Node") }
            }
            if (state.sshTestResult.isNotBlank()) {
                CodeBlockBox(title = "SSH Probe Output", code = state.sshTestResult, onCopied = { vm.showBanner(it) })
            }
        }

        Spacer(Modifier.height(24.dp))
    }
}
