package com.acemusic.studio.network

import com.acemusic.studio.data.AppSettings
import com.acemusic.studio.data.JobStatus
import com.acemusic.studio.data.LiveServerStartConfig
import com.acemusic.studio.data.LiveServerStatus
import com.acemusic.studio.data.SongRequest
import java.io.File

data class ConnectionCheckResult(
    val ok: Boolean,
    val message: String,
    val detectedUsername: String? = null
)

data class JobSubmissionResult(
    val kernelRef: String,
    val kernelUrl: String,
    val status: JobStatus,
    val detailMessage: String
)

data class JobStatusResult(
    val status: JobStatus,
    val failureMessage: String? = null,
    val rawDetail: String = ""
)

data class DownloadedOutputResult(
    val audioFile: File?,
    val abcScoreFile: File?,
    val logPreview: String?,
    val bpm: Int? = null,
    val keyScale: String? = null,
    val durationSeconds: Int? = null,
    val allFileNames: List<String> = emptyList()
)

data class LiveEnqueueResult(
    val jobId: String,
    val message: String
)

interface KaggleBackendClient {
    suspend fun testConnection(settings: AppSettings): ConnectionCheckResult
    suspend fun submitSongJob(request: SongRequest, settings: AppSettings): JobSubmissionResult
    suspend fun getJobStatus(kernelRef: String, settings: AppSettings): JobStatusResult
    suspend fun downloadJobOutputs(
        kernelRef: String,
        targetDir: File,
        settings: AppSettings
    ): DownloadedOutputResult

    // Zero-Tunnel Live Server (Kaggle Datasets Queue + Outbox)
    suspend fun startLiveServer(
        config: LiveServerStartConfig,
        settings: AppSettings
    ): JobSubmissionResult

    suspend fun getLiveServerStatus(settings: AppSettings): LiveServerStatus

    suspend fun enqueueLiveSong(
        request: SongRequest,
        settings: AppSettings
    ): LiveEnqueueResult

    suspend fun stopLiveServer(settings: AppSettings): String

    suspend fun downloadLiveOutboxFile(
        fileName: String,
        targetDir: File,
        settings: AppSettings
    ): File
}
