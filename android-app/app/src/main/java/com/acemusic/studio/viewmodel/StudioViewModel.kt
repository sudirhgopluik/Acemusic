package com.acemusic.studio.viewmodel

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.acemusic.studio.data.AppSettings
import com.acemusic.studio.data.BackendMode
import com.acemusic.studio.data.ExecutionMode
import com.acemusic.studio.data.JobStatus
import com.acemusic.studio.data.KaggleScriptGenerator
import com.acemusic.studio.data.LiveServerStartConfig
import com.acemusic.studio.data.LiveServerState
import com.acemusic.studio.data.LiveServerStatus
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
    val previewScriptText: String? = null,
    val liveServerStatus: LiveServerStatus = LiveServerStatus(),
    val isLiveServerActionBusy: Boolean = false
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

    fun setExecutionMode(mode: ExecutionMode) {
        viewModelScope.launch {
            val current = storage.getSettings()
            storage.saveSettings(current.copy(executionMode = mode))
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
        val currentSettings = settings.value
        val script = if (currentSettings.executionMode == ExecutionMode.LIVE_SERVER) {
            KaggleScriptGenerator.generateLiveServerScript(
                owner = currentSettings.kaggleUsername.ifBlank { "<username>" },
                config = LiveServerStartConfig(
                    accelerator = request.accelerator,
                    precision = request.precision,
                    stagedLowVram = request.stagedLowVram,
                    loopDepth = request.loopDepth,
                    idleTimeoutMinutes = currentSettings.liveIdleTimeoutMinutes
                )
            )
        } else {
            KaggleScriptGenerator.generateRunnerScript(request)
        }
        _uiState.value = _uiState.value.copy(previewScriptText = script)
    }

    fun dismissScriptPreview() {
        _uiState.value = _uiState.value.copy(previewScriptText = null)
    }

    // ---- Zero-Tunnel Live Server Actions ----

    fun startLiveServer(config: LiveServerStartConfig) {
        viewModelScope.launch {
            val currentSettings = storage.getSettings()
            _uiState.value = _uiState.value.copy(isLiveServerActionBusy = true)
            runCatching {
                clientFor(currentSettings.backendMode).startLiveServer(config, currentSettings)
            }.onSuccess { res ->
                _uiState.value = _uiState.value.copy(
                    isLiveServerActionBusy = false,
                    liveServerStatus = _uiState.value.liveServerStatus.copy(
                        kernelRef = res.kernelRef,
                        kernelStatus = JobStatus.QUEUED,
                        serverState = LiveServerState.STARTING,
                        message = res.detailMessage
                    )
                )
                _snackbarEvents.tryEmit(res.detailMessage)
            }.onFailure { err ->
                _uiState.value = _uiState.value.copy(isLiveServerActionBusy = false)
                _snackbarEvents.tryEmit("Gagal menyalakan Live Server: ${err.message}")
            }
        }
    }

    fun stopLiveServer() {
        viewModelScope.launch {
            val currentSettings = storage.getSettings()
            _uiState.value = _uiState.value.copy(isLiveServerActionBusy = true)
            runCatching {
                clientFor(currentSettings.backendMode).stopLiveServer(currentSettings)
            }.onSuccess { msg ->
                _uiState.value = _uiState.value.copy(
                    isLiveServerActionBusy = false,
                    liveServerStatus = _uiState.value.liveServerStatus.copy(
                        serverState = LiveServerState.STOPPED,
                        message = msg
                    )
                )
                _snackbarEvents.tryEmit(msg)
            }.onFailure { err ->
                _uiState.value = _uiState.value.copy(isLiveServerActionBusy = false)
                _snackbarEvents.tryEmit("Gagal mematikan Live Server: ${err.message}")
            }
        }
    }

    fun refreshLiveServerStatus(silent: Boolean = false) {
        viewModelScope.launch {
            val currentSettings = storage.getSettings()
            if (currentSettings.kaggleUsername.isBlank() &&
                currentSettings.backendMode == BackendMode.DIRECT_KAGGLE_API
            ) {
                return@launch
            }
            if (!silent) {
                _uiState.value = _uiState.value.copy(isLiveServerActionBusy = true)
            }
            runCatching {
                clientFor(currentSettings.backendMode).getLiveServerStatus(currentSettings)
            }.onSuccess { liveStatus ->
                _uiState.value = _uiState.value.copy(
                    isLiveServerActionBusy = false,
                    liveServerStatus = liveStatus
                )
                syncLiveJobsFromServerState(liveStatus)
                if (!silent) {
                    _snackbarEvents.tryEmit("Live Server: ${liveStatus.serverState.name} — ${liveStatus.message}")
                }
            }.onFailure { err ->
                if (!silent) {
                    _uiState.value = _uiState.value.copy(isLiveServerActionBusy = false)
                    _snackbarEvents.tryEmit("Gagal cek Live Server: ${err.message}")
                }
            }
        }
    }

    private suspend fun syncLiveJobsFromServerState(liveStatus: LiveServerStatus) {
        val currentJobs = storage.getJobs()
        var changed = false
        val updatedList = currentJobs.map { job ->
            if (!job.isLiveServerJob) return@map job
            val done = liveStatus.completedJobs[job.id]
            when {
                done != null -> {
                    val next = job.copy(
                        status = done.status,
                        outboxAudioFile = done.audioFile ?: job.outboxAudioFile,
                        outboxScoreFile = done.scoreFile ?: job.outboxScoreFile,
                        bpm = done.bpm ?: job.bpm,
                        keyScale = done.keyScale ?: job.keyScale,
                        durationSeconds = done.durationSeconds ?: job.durationSeconds,
                        failureMessage = done.error ?: job.failureMessage,
                        updatedAtMillis = System.currentTimeMillis()
                    )
                    if (next != job) changed = true
                    next
                }
                liveStatus.activeJobId == job.id && job.status != JobStatus.RUNNING -> {
                    changed = true
                    job.copy(status = JobStatus.RUNNING, updatedAtMillis = System.currentTimeMillis())
                }
                else -> job
            }
        }
        if (changed) {
            storage.saveJobs(updatedList)
        }
    }

    // ---- Song Submission (Auto-routes to Live Queue or Batch Kernel) ----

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
            val client = clientFor(currentSettings.backendMode)

            if (currentSettings.executionMode == ExecutionMode.LIVE_SERVER) {
                runCatching {
                    val enqueued = client.enqueueLiveSong(request, currentSettings)
                    val owner = currentSettings.kaggleUsername.trim()
                    val kernelRef = "$owner/${KaggleScriptGenerator.LIVE_SERVER_SLUG}"
                    val job = MusicJob(
                        id = enqueued.jobId,
                        title = cleanTitle,
                        description = cleanDesc,
                        lyrics = request.lyrics,
                        kernelRef = kernelRef,
                        kernelUrl = "https://www.kaggle.com/code/$kernelRef",
                        status = JobStatus.QUEUED,
                        accelerator = request.accelerator.apiName,
                        audioFormat = request.audioFormat,
                        bpm = request.bpm,
                        keyScale = request.keyScale,
                        durationSeconds = request.durationSeconds,
                        backendUsed = currentSettings.backendMode,
                        isLiveServerJob = true
                    )
                    storage.upsertJob(job)
                    enqueued.message
                }.onSuccess { msg ->
                    _uiState.value = _uiState.value.copy(
                        isSubmitting = false,
                        selectedTab = StudioTab.JOBS
                    )
                    _snackbarEvents.tryEmit(msg)
                    refreshLiveServerStatus(silent = true)
                }.onFailure { err ->
                    _uiState.value = _uiState.value.copy(isSubmitting = false)
                    _snackbarEvents.tryEmit("Gagal kirim ke Live Queue: ${err.message}")
                }
            } else {
                runCatching {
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
                        backendUsed = currentSettings.backendMode,
                        isLiveServerJob = false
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
    }

    fun refreshJobStatus(job: MusicJob, silent: Boolean = false) {
        if (job.isLiveServerJob) {
            refreshLiveServerStatus(silent = silent)
            return
        }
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

            if (job.isLiveServerJob) {
                runCatching {
                    val client = clientFor(job.backendUsed)
                    // Ensure we have the latest outbox filename
                    var audioName = job.outboxAudioFile
                    var scoreName = job.outboxScoreFile
                    if (audioName.isNullOrBlank()) {
                        val liveStatus = client.getLiveServerStatus(currentSettings)
                        _uiState.value = _uiState.value.copy(liveServerStatus = liveStatus)
                        syncLiveJobsFromServerState(liveStatus)
                        val info = liveStatus.completedJobs[job.id]
                        audioName = info?.audioFile
                        scoreName = info?.scoreFile
                    }
                    if (audioName.isNullOrBlank()) {
                        throw IllegalStateException("Lagu belum selesai dirender di Live Server Outbox.")
                    }
                    val audioFile = client.downloadLiveOutboxFile(audioName, songsDir, currentSettings)
                    val scoreFile = scoreName?.let {
                        runCatching { client.downloadLiveOutboxFile(it, songsDir, currentSettings) }.getOrNull()
                    }
                    val latestJob = storage.getJobs().firstOrNull { it.id == job.id } ?: job
                    val updated = latestJob.copy(
                        status = JobStatus.COMPLETE,
                        localAudioPath = audioFile.absolutePath,
                        localAbcScorePath = scoreFile?.absolutePath ?: latestJob.localAbcScorePath,
                        outboxAudioFile = audioName,
                        outboxScoreFile = scoreName,
                        updatedAtMillis = System.currentTimeMillis()
                    )
                    storage.upsertJob(updated)
                    audioFile
                }.onSuccess { file ->
                    _snackbarEvents.tryEmit("Audio Live diunduh: ${file.name} — siap diputar di Library!")
                }.onFailure { err ->
                    _snackbarEvents.tryEmit("Gagal unduh dari Outbox: ${err.message}")
                }
            } else {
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
                delay(12_000L)
                if (!_uiState.value.autoPollingEnabled) continue

                val liveState = _uiState.value.liveServerStatus.serverState
                val hasActiveLiveJobs = jobs.value.any {
                    it.isLiveServerJob && (it.status == JobStatus.QUEUED || it.status == JobStatus.RUNNING)
                }
                if (hasActiveLiveJobs || liveState in setOf(LiveServerState.STARTING, LiveServerState.READY, LiveServerState.GENERATING)) {
                    refreshLiveServerStatus(silent = true)
                }

                val activeBatchJobs = jobs.value.filter {
                    !it.isLiveServerJob && (it.status == JobStatus.QUEUED || it.status == JobStatus.RUNNING)
                }
                for (job in activeBatchJobs) {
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
