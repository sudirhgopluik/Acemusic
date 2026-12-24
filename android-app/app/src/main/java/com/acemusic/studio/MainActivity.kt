package com.acemusic.studio

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CloudQueue
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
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
import com.acemusic.studio.data.JobStatus
import com.acemusic.studio.ui.screens.CreateScreen
import com.acemusic.studio.ui.screens.JobsScreen
import com.acemusic.studio.ui.screens.LibraryScreen
import com.acemusic.studio.ui.screens.SettingsScreen
import com.acemusic.studio.ui.theme.AceMusicStudioTheme
import com.acemusic.studio.viewmodel.StudioTab
import com.acemusic.studio.viewmodel.StudioViewModel

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            AceMusicStudioTheme {
                AceMusicStudioApp()
            }
        }
    }
}

@Composable
private fun AceMusicStudioApp(viewModel: StudioViewModel = viewModel()) {
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val jobs by viewModel.jobs.collectAsStateWithLifecycle()
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val playerState by viewModel.playerState.collectAsStateWithLifecycle()

    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(Unit) {
        viewModel.snackbarEvents.collect { msg ->
            snackbarHostState.showSnackbar(msg)
        }
    }

    val activeJobCount = jobs.count { it.status == JobStatus.QUEUED || it.status == JobStatus.RUNNING }

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        snackbarHost = { SnackbarHost(snackbarHostState) },
        bottomBar = {
            NavigationBar {
                NavigationBarItem(
                    selected = uiState.selectedTab == StudioTab.CREATE,
                    onClick = { viewModel.selectTab(StudioTab.CREATE) },
                    icon = { Icon(Icons.Rounded.AutoAwesome, contentDescription = "Studio") },
                    label = { Text("Studio") }
                )
                NavigationBarItem(
                    selected = uiState.selectedTab == StudioTab.JOBS,
                    onClick = { viewModel.selectTab(StudioTab.JOBS) },
                    icon = {
                        BadgedBox(
                            badge = {
                                if (activeJobCount > 0) {
                                    Badge { Text(activeJobCount.toString()) }
                                }
                            }
                        ) {
                            Icon(Icons.Rounded.CloudQueue, contentDescription = "Monitor")
                        }
                    },
                    label = { Text("Monitor") }
                )
                NavigationBarItem(
                    selected = uiState.selectedTab == StudioTab.LIBRARY,
                    onClick = { viewModel.selectTab(StudioTab.LIBRARY) },
                    icon = { Icon(Icons.Rounded.LibraryMusic, contentDescription = "Library") },
                    label = { Text("Library") }
                )
                NavigationBarItem(
                    selected = uiState.selectedTab == StudioTab.SETTINGS,
                    onClick = { viewModel.selectTab(StudioTab.SETTINGS) },
                    icon = { Icon(Icons.Rounded.Settings, contentDescription = "Settings") },
                    label = { Text("Settings") }
                )
            }
        }
    ) { innerPadding ->
        Box(modifier = Modifier.padding(innerPadding)) {
            when (uiState.selectedTab) {
                StudioTab.CREATE -> CreateScreen(
                    settings = settings,
                    liveServerStatus = uiState.liveServerStatus,
                    isLiveServerBusy = uiState.isLiveServerActionBusy,
                    isSubmitting = uiState.isSubmitting,
                    previewScriptText = uiState.previewScriptText,
                    onSelectExecutionMode = viewModel::setExecutionMode,
                    onStartLiveServer = viewModel::startLiveServer,
                    onStopLiveServer = viewModel::stopLiveServer,
                    onRefreshLiveServer = { viewModel.refreshLiveServerStatus() },
                    onShowScriptPreview = viewModel::showScriptPreview,
                    onDismissScriptPreview = viewModel::dismissScriptPreview,
                    onSubmit = viewModel::submitSong,
                    onOpenSettings = { viewModel.selectTab(StudioTab.SETTINGS) }
                )

                StudioTab.JOBS -> JobsScreen(
                    jobs = jobs,
                    liveServerStatus = uiState.liveServerStatus,
                    isLiveServerBusy = uiState.isLiveServerActionBusy,
                    idleTimeoutMinutes = settings.liveIdleTimeoutMinutes,
                    refreshingIds = uiState.refreshingJobIds,
                    downloadingIds = uiState.downloadingJobIds,
                    autoPollingEnabled = uiState.autoPollingEnabled,
                    onToggleAutoPolling = viewModel::toggleAutoPolling,
                    onStartLiveServer = {
                        viewModel.startLiveServer(
                            com.acemusic.studio.data.LiveServerStartConfig(
                                accelerator = settings.defaultAccelerator,
                                idleTimeoutMinutes = settings.liveIdleTimeoutMinutes
                            )
                        )
                    },
                    onStopLiveServer = viewModel::stopLiveServer,
                    onRefreshLiveServer = { viewModel.refreshLiveServerStatus() },
                    onRefreshStatus = { viewModel.refreshJobStatus(it) },
                    onDownloadOutput = viewModel::downloadJobOutput,
                    onPlaySong = { job ->
                        viewModel.playOrToggle(job)
                        viewModel.selectTab(StudioTab.LIBRARY)
                    },
                    onDeleteJob = viewModel::deleteJob
                )

                StudioTab.LIBRARY -> LibraryScreen(
                    jobs = jobs,
                    playerState = playerState,
                    onPlayOrToggle = viewModel::playOrToggle,
                    onSeekTo = viewModel::seekTo,
                    onToggleLoop = viewModel::toggleLoop
                )

                StudioTab.SETTINGS -> SettingsScreen(
                    settings = settings,
                    isTestingConnection = uiState.isTestingConnection,
                    lastConnectionCheck = uiState.lastConnectionCheck,
                    onSaveSettings = viewModel::updateSettings,
                    onTestConnection = viewModel::testConnection
                )
            }
        }
    }
}
