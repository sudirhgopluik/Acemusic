package com.acemusic.studio.viewmodel

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.acemusic.studio.data.AppSettings
import com.acemusic.studio.data.BackendMode
import com.acemusic.studio.data.JobStatus
import com.acemusic.studio.data.KaggleScriptGenerator
import com.acemusic.studio.data.MusicJob
import com.acemusic.studio.data.SongRequest
import com.acemusic.studio.data.StudioStorage
import com.acemusic.studio.network.ConnectionCheckResult
import com.acemusic.studio.network.DirectKaggleApiClient
import com.acemusic.studio.network.KaggleBackendClient
import com.acemusic.studio.network.KaggleCliBridgeClient
import com.acemusic.studio.player.AudioPlayerController
import com.acemusic.studio.player.AudioPlayerState
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.File
import java.util.UUID

enum class StudioTab {
    CREATE, JOBS, LIBRARY, SETTINGS
}

data class StudioUiState(
    val selectedTab: StudioTab = StudioTab.CREATE,
    val isSubmitting: Boolean = false,
    val isTestingConnection: Boolean = false,
    val lastConnectionCheck: ConnectionCheckResult? = null,
    val refreshingJobIds: Set<String> = emptySet(),
    val downloadingJobIds: Set<String> = emptySet(),
    val autoPollingEnabled: Boolean = true,
    val previewScriptText: String? = null
)

class StudioViewModel(application: Application) : AndroidViewModel(application) {

    private val storage = StudioStorage(application)
    private val directClient = DirectKaggleApiClient()
    private val bridgeClient = KaggleCliBridgeClient()
    private val playerController = AudioPlayerController(application, viewModelScope)

    val settings: StateFlow<AppSettings> = storage.settingsFlow.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5_000),
        AppSettings()
    )

    val jobs: StateFlow<List<MusicJob>> = storage.jobsFlow.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5_000),
        emptyList()
    )

    val playerState: StateFlow<AudioPlayerState> = playerController.state

    private val _uiState = MutableStateFlow(StudioUiState())
    val uiState: StateFlow<StudioUiState> = _uiState.asStateFlow()

    private val _snackbarEvents = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val snackbarEvents = _snackbarEvents.asSharedFlow()

    private var pollLoopJob: Job? = null

    init {
        startAutoPollLoop()
    }

    private fun clientFor(mode: BackendMode): KaggleBackendClient {
        return when (mode) {
            BackendMode.DIRECT_KAGGLE_API -> directClient
            BackendMode.KAGGLE_CLI_BRIDGE -> bridgeClient
        }
    }

    fun selectTab(tab: StudioTab) {
        _uiState.value = _uiState.value.copy(selectedTab = tab)
    }

    fun toggleAutoPolling(enabled: Boolean) {
        _uiState.value = _uiState.value.copy(autoPollingEnabled = enabled)
    }

    fun updateSettings(newSettings: AppSettings) {
        viewModelScope.launch {
            storage.saveSettings(newSettings)
        }
    }

    fun testConnection(candidateSettings: AppSettings) {
        viewModelScope.launch {
            storage.saveSettings(candidateSettings)
            _uiState.value = _uiState.value.copy(isTestingConnection = true, lastConnectionCheck = null)
            val result = clientFor(candidateSettings.backendMode).testConnection(candidateSettings)
            if (result.ok && !result.detectedUsername.isNullOrBlank() && candidateSettings.kaggleUsername.isBlank()) {
                storage.saveSettings(candidateSettings.copy(kaggleUsername = result.detectedUsername))
            }
            _uiState.value = _uiState.value.copy(
                isTestingConnection = false,
                lastConnectionCheck = result
            )
            _snackbarEvents.tryEmit(result.message)
        }
    }

    fun showScriptPreview(request: SongRequest) {
        val script = KaggleScriptGenerator.generateRunnerScript(request)
        _uiState.value = _uiState.value.copy(previewScriptText = script)
    }

    fun dismissScriptPreview() {
        _uiState.value = _uiState.value.copy(previewScriptText = null)
    }

    fun submitSong(request: SongRequest) {
        val cleanTitle = request.title.trim()
        val cleanDesc = request.description.trim()
        if (cleanTitle.length < 5) {
            _snackbarEvents.tryEmit("Judul lagu minimal 5 karakter (syarat judul Kernel Kaggle).")
            return
        }
        if (cleanDesc.length < 3) {
            _snackbarEvents.tryEmit("Deskripsi gaya musik wajib diisi.")
            return
        }
        if (cleanDesc.length + request.lyrics.length > 4096) {
            _snackbarEvents.tryEmit("Gabungan deskripsi + lirik maksimal 4.096 karakter (batas ACE-Music V1 Flash).")
            return
        }

        viewModelScope.launch {
            val currentSettings = storage.getSettings()
            _uiState.value = _uiState.value.copy(isSubmitting = true)
            runCatching {
                val client = clientFor(currentSettings.backendMode)
                val submitted = client.submitSongJob(request, currentSettings)
                val job = MusicJob(
                    id = UUID.randomUUID().toString().take(12),
                    title = cleanTitle,
                    description = cleanDesc,
                    lyrics = request.lyrics,
                    kernelRef = submitted.kernelRef,
                    kernelUrl = submitted.kernelUrl,
                    status = submitted.status,
                    accelerator = request.accelerator.apiName,
                    audioFormat = request.audioFormat,
                    bpm = request.bpm,
                    keyScale = request.keyScale,
                    durationSeconds = request.durationSeconds,
                    backendUsed = currentSettings.backendMode
                )
                storage.upsertJob(job)
                submitted.detailMessage
            }.onSuccess { msg ->
                _uiState.value = _uiState.value.copy(
                    isSubmitting = false,
                    selectedTab = StudioTab.JOBS
                )
                _snackbarEvents.tryEmit(msg)
            }.onFailure { err ->
                _uiState.value = _uiState.value.copy(isSubmitting = false)
                _snackbarEvents.tryEmit("Gagal mengirim ke Kaggle: ${err.message}")
            }
        }
    }

    fun refreshJobStatus(job: MusicJob, silent: Boolean = false) {
        viewModelScope.launch {
            val currentSettings = storage.getSettings()
            _uiState.value = _uiState.value.copy(
                refreshingJobIds = _uiState.value.refreshingJobIds + job.id
            )
            runCatching {
                val res = clientFor(job.backendUsed).getJobStatus(job.kernelRef, currentSettings)
                val updated = job.copy(
                    status = res.status,
                    failureMessage = res.failureMessage,
                    updatedAtMillis = System.currentTimeMillis()
                )
                storage.upsertJob(updated)
                updated
            }.onSuccess { updated ->
                if (!silent) {
                    _snackbarEvents.tryEmit("${updated.title}: ${updated.status.name}")
                }
            }.onFailure { err ->
                if (!silent) {
                    _snackbarEvents.tryEmit("Gagal cek status: ${err.message}")
                }
            }
            _uiState.value = _uiState.value.copy(
                refreshingJobIds = _uiState.value.refreshingJobIds - job.id
            )
        }
    }

    fun downloadJobOutput(job: MusicJob) {
        viewModelScope.launch {
            val currentSettings = storage.getSettings()
            _uiState.value = _uiState.value.copy(
                downloadingJobIds = _uiState.value.downloadingJobIds + job.id
            )
            val songsDir = File(getApplication<Application>().filesDir, "songs/${job.id}")
            runCatching {
                val out = clientFor(job.backendUsed).downloadJobOutputs(
                    kernelRef = job.kernelRef,
                    targetDir = songsDir,
                    settings = currentSettings
                )
                val updated = job.copy(
                    localAudioPath = out.audioFile?.absolutePath ?: job.localAudioPath,
                    localAbcScorePath = out.abcScoreFile?.absolutePath ?: job.localAbcScorePath,
                    lastLogPreview = out.logPreview ?: job.lastLogPreview,
                    bpm = out.bpm ?: job.bpm,
                    keyScale = out.keyScale ?: job.keyScale,
                    durationSeconds = out.durationSeconds ?: job.durationSeconds,
                    updatedAtMillis = System.currentTimeMillis()
                )
                storage.upsertJob(updated)
                out
            }.onSuccess { out ->
                if (out.audioFile != null) {
                    _snackbarEvents.tryEmit("Audio diunduh: ${out.audioFile.name} — siap diputar di Library!")
                } else {
                    _snackbarEvents.tryEmit("Log diambil (${out.allFileNames.size} file). File audio belum tersedia.")
                }
            }.onFailure { err ->
                _snackbarEvents.tryEmit("Gagal unduh output: ${err.message}")
            }
            _uiState.value = _uiState.value.copy(
                downloadingJobIds = _uiState.value.downloadingJobIds - job.id
            )
        }
    }

    fun deleteJob(job: MusicJob) {
        viewModelScope.launch {
            if (playerState.value.activeJobId == job.id) {
                playerController.stop()
            }
            job.localAudioPath?.let { path ->
                runCatching { File(path).parentFile?.deleteRecursively() }
            }
            storage.deleteJob(job.id)
            _snackbarEvents.tryEmit("Job '${job.title}' dihapus.")
        }
    }

    fun playOrToggle(job: MusicJob) {
        val path = job.localAudioPath ?: return
        playerController.playOrToggle(job.id, job.title, path)
    }

    fun seekTo(ms: Long) = playerController.seekTo(ms)

    fun toggleLoop() = playerController.toggleLoop()

    fun stopPlayback() = playerController.stop()

    private fun startAutoPollLoop() {
        pollLoopJob?.cancel()
        pollLoopJob = viewModelScope.launch {
            while (isActive) {
                delay(15_000L)
                if (!_uiState.value.autoPollingEnabled) continue
                val activeJobs = jobs.value.filter {
                    it.status == JobStatus.QUEUED || it.status == JobStatus.RUNNING
                }
                for (job in activeJobs) {
                    refreshJobStatus(job, silent = true)
                }
            }
        }
    }

    override fun onCleared() {
        super.onCleared()
        pollLoopJob?.cancel()
        playerController.release()
    }
}
