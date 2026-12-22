package com.acemusic.studio.network

import com.acemusic.studio.data.AppSettings
import com.acemusic.studio.data.JobStatus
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

interface KaggleBackendClient {
    suspend fun testConnection(settings: AppSettings): ConnectionCheckResult
    suspend fun submitSongJob(request: SongRequest, settings: AppSettings): JobSubmissionResult
    suspend fun getJobStatus(kernelRef: String, settings: AppSettings): JobStatusResult
    suspend fun downloadJobOutputs(
        kernelRef: String,
        targetDir: File,
        settings: AppSettings
    ): DownloadedOutputResult
}
