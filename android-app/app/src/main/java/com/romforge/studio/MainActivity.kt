package com.romforge.studio

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Build
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.Science
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.romforge.studio.ui.screens.CloudScreen
import com.romforge.studio.ui.screens.ConsoleScreen
import com.romforge.studio.ui.screens.DashboardScreen
import com.romforge.studio.ui.screens.LabScreen
import com.romforge.studio.ui.screens.PipelinesScreen
import com.romforge.studio.ui.theme.ForgeColors
import com.romforge.studio.ui.theme.RomForgeTheme
import com.romforge.studio.vm.ForgeTab
import com.romforge.studio.vm.StudioViewModel

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            RomForgeTheme {
                RomForgeRoot()
            }
        }
    }
}

@Composable
private fun RomForgeRoot(vm: StudioViewModel = viewModel()) {
    val state by vm.state.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(state.bannerMessage) {
        if (state.bannerMessage.isNotBlank()) {
            snackbarHostState.showSnackbar(state.bannerMessage)
            vm.clearBanner()
        }
    }

    Scaffold(
        containerColor = ForgeColors.Obsidian,
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        bottomBar = {
            NavigationBar(containerColor = ForgeColors.Slate900) {
                ForgeTab.entries.forEach { tab ->
                    val icon = when (tab) {
                        ForgeTab.DASHBOARD -> Icons.Rounded.Memory
                        ForgeTab.PIPELINES -> Icons.Rounded.Build
                        ForgeTab.CONSOLE -> Icons.Rounded.Terminal
                        ForgeTab.CLOUD -> Icons.Rounded.Cloud
                        ForgeTab.LAB -> Icons.Rounded.Science
                    }
                    NavigationBarItem(
                        selected = state.activeTab == tab,
                        onClick = { vm.selectTab(tab) },
                        icon = { Icon(icon, contentDescription = tab.title) },
                        label = { Text(tab.title) },
                    )
                }
            }
        },
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .consumeWindowInsets(innerPadding)
                .imePadding(),
        ) {
            when (state.activeTab) {
                ForgeTab.DASHBOARD -> DashboardScreen(state, vm)
                ForgeTab.PIPELINES -> PipelinesScreen(state, vm)
                ForgeTab.CONSOLE -> ConsoleScreen(state, vm)
                ForgeTab.CLOUD -> CloudScreen(state, vm)
                ForgeTab.LAB -> LabScreen(state, vm)
            }
        }
    }
}
