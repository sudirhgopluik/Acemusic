package com.acemusic.studio.data

import kotlinx.serialization.Serializable

@Serializable
enum class BackendMode {
    DIRECT_KAGGLE_API,
    KAGGLE_CLI_BRIDGE
}

@Serializable
enum class KaggleAuthType {
    API_TOKEN,
    LEGACY_KEY
}

@Serializable
enum class AudioFormat(val extension: String, val mimeType: String, val label: String) {
    MP3("mp3", "audio/mpeg", "MP3"),
    FLAC("flac", "audio/flac", "FLAC"),
    WAV("wav", "audio/wav", "WAV")
}

@Serializable
enum class KaggleAccelerator(val apiName: String, val displayName: String) {
    TESLA_T4("NvidiaTeslaT4", "GPU T4 x2 (Gratis Kaggle)"),
    L4("NvidiaL4", "NVIDIA L4"),
    A100("NvidiaTeslaA100", "NVIDIA A100")
}

@Serializable
enum class PrecisionMode(val cliValue: String, val displayName: String) {
    AUTO("auto", "Auto (GPU)"),
    INT4("int4", "INT4 (Hemat VRAM)"),
    INT8("int8", "INT8"),
    BF16("bf16", "BF16")
}

@Serializable
enum class JobStatus {
    QUEUED,
    RUNNING,
    COMPLETE,
    ERROR,
    CANCELLED,
    UNKNOWN;

    companion object {
        fun fromRaw(raw: String?): JobStatus {
            val normalized = raw?.substringAfterLast('.')?.trim()?.uppercase() ?: return UNKNOWN
            return when {
                normalized.contains("COMPLETE") -> COMPLETE
                normalized.contains("RUNNING") -> RUNNING
                normalized.contains("QUEUED") || normalized.contains("NEW_SCRIPT") -> QUEUED
                normalized.contains("CANCEL") -> CANCELLED
                normalized.contains("ERROR") || normalized.contains("FAIL") -> ERROR
                else -> UNKNOWN
            }
        }
    }
}

@Serializable
enum class ExecutionMode {
    LIVE_SERVER,
    BATCH_KERNEL
}

@Serializable
enum class LiveServerState {
    OFFLINE,
    STARTING,
    READY,
    GENERATING,
    STOPPED,
    ERROR;

    companion object {
        fun fromRaw(raw: String?): LiveServerState {
            val s = raw?.trim()?.uppercase() ?: return OFFLINE
            return when {
                s == "READY" -> READY
                s == "GENERATING" -> GENERATING
                s == "STARTING" || s == "QUEUED" || s == "RUNNING" -> STARTING
                s == "STOPPED" -> STOPPED
                s == "ERROR" -> ERROR
                else -> OFFLINE
            }
        }
    }
}

@Serializable
data class LiveCompletedJobInfo(
    val jobId: String,
    val status: JobStatus,
    val title: String = "",
    val audioFile: String? = null,
    val scoreFile: String? = null,
    val bpm: Int? = null,
    val keyScale: String? = null,
    val durationSeconds: Int? = null,
    val elapsedSeconds: Double? = null,
    val error: String? = null
)

@Serializable
data class LiveServerStatus(
    val kernelRef: String = "",
    val kernelStatus: JobStatus = JobStatus.UNKNOWN,
    val serverState: LiveServerState = LiveServerState.OFFLINE,
    val gpu: String? = null,
    val activeJobId: String? = null,
    val activeJobTitle: String? = null,
    val heartbeatAtEpochSec: Long? = null,
    val message: String = "Server GPU belum dinyalakan.",
    val completedJobs: Map<String, LiveCompletedJobInfo> = emptyMap()
)

@Serializable
data class LiveServerStartConfig(
    val accelerator: KaggleAccelerator = KaggleAccelerator.TESLA_T4,
    val precision: PrecisionMode = PrecisionMode.AUTO,
    val stagedLowVram: Boolean = false,
    val loopDepth: Int = 2,
    val idleTimeoutMinutes: Int = 30,
    val pollIntervalSeconds: Int = 6
)

@Serializable
data class AppSettings(
    val backendMode: BackendMode = BackendMode.DIRECT_KAGGLE_API,
    val bridgeBaseUrl: String = "http://10.0.2.2:8000",
    val authType: KaggleAuthType = KaggleAuthType.API_TOKEN,
    val kaggleUsername: String = "",
    val kaggleApiToken: String = "",
    val kaggleLegacyKey: String = "",
    val isPrivateKernel: Boolean = true,
    val defaultAccelerator: KaggleAccelerator = KaggleAccelerator.TESLA_T4,
    val cachedModelDatasetSlug: String = "",
    val executionMode: ExecutionMode = ExecutionMode.LIVE_SERVER,
    val liveIdleTimeoutMinutes: Int = 30
)

@Serializable
data class SongRequest(
    val title: String,
    val description: String,
    val lyrics: String = "",
    val durationSeconds: Int? = null,
    val seed: Int? = null,
    val audioFormat: AudioFormat = AudioFormat.MP3,
    val generateAbcScore: Boolean = false,
    val bpm: Int? = null,
    val keyScale: String? = null,
    val timeSignature: Int? = null,
    val language: String? = null,
    val accelerator: KaggleAccelerator = KaggleAccelerator.TESLA_T4,
    val precision: PrecisionMode = PrecisionMode.AUTO,
    val stagedLowVram: Boolean = false,
    val loopDepth: Int = 2,
    val wholeSong: Boolean = false,
    val customKernelSlug: String = ""
)

@Serializable
data class MusicJob(
    val id: String,
    val title: String,
    val description: String,
    val lyrics: String = "",
    val kernelRef: String,
    val kernelUrl: String,
    val status: JobStatus = JobStatus.QUEUED,
    val accelerator: String = "NvidiaTeslaT4",
    val audioFormat: AudioFormat = AudioFormat.MP3,
    val createdAtMillis: Long = System.currentTimeMillis(),
    val updatedAtMillis: Long = System.currentTimeMillis(),
    val failureMessage: String? = null,
    val lastLogPreview: String? = null,
    val localAudioPath: String? = null,
    val localAbcScorePath: String? = null,
    val bpm: Int? = null,
    val keyScale: String? = null,
    val durationSeconds: Int? = null,
    val backendUsed: BackendMode = BackendMode.DIRECT_KAGGLE_API,
    val isLiveServerJob: Boolean = false,
    val outboxAudioFile: String? = null,
    val outboxScoreFile: String? = null
)

@Serializable
data class StylePreset(
    val name: String,
    val description: String,
    val sampleLyrics: String = ""
)

object MusicPresets {
    val all: List<StylePreset> = listOf(
        StylePreset(
            name = "Lo-Fi Chill",
            description = "Warm lo-fi hip hop instrumental, dusty Rhodes electric piano, mellow boom-bap drums, soft vinyl crackle, deep mellow bass, 82 BPM, cozy late night study vibe"
        ),
        StylePreset(
            name = "Synthwave 80s",
            description = "Retrowave synthwave, analog Juno pads, punchy gated reverb drums, driving arpeggiated bassline, bright lead synth melody, 118 BPM, nostalgic neon night drive"
        ),
        StylePreset(
            name = "Indo Pop Ballad",
            description = "Indonesian pop ballad, warm acoustic piano, emotional string section, gentle clean electric guitar, expressive heartfelt female vocal, 76 BPM, builds to soaring final chorus",
            sampleLyrics = """
                [Verse 1 - Soft Piano, Intimate Vocal]
                Senja turun di ujung jalan
                Menyimpan sisa kenangan kita
                Langkah pelan di bawah hujan
                Menunggu pagi datang menyapa

                [Chorus - Full Band, Expressive Vocal]
                Biar waktu yang menjawab semua
                Rindu ini takkan pernah sirna
                Di setiap nada yang mengalun pelan
                Namamu tetap jadi tujuan
            """.trimIndent()
        ),
        StylePreset(
            name = "Indie Folk",
            description = "Warm indie folk, fingerpicked acoustic guitar, upright bass, brushed snare, gentle male vocal with soft harmonies, organic room reverb, 98 BPM",
            sampleLyrics = """
                [Verse 1 - Fingerpicked Guitar]
                Morning light on the kitchen floor
                Coffee steam and an open door
                Maps spread wide across the table
                Chasing highways while we're able

                [Chorus - Warm Harmonies]
                Stay a little longer in the golden sun
                We don't have to hurry till the day is done
            """.trimIndent()
        ),
        StylePreset(
            name = "Jazz Piano Trio",
            description = "Intimate acoustic jazz trio instrumental, warm grand piano improvisation, walking double bass, delicate brushed ride cymbal, classic club acoustics, 112 BPM"
        ),
        StylePreset(
            name = "Epic Orchestral",
            description = "Cinematic orchestral instrumental, sweeping legato strings, bold French horns, deep taiko percussion, emotional harp arpeggios, wide concert hall mix, heroic climax"
        ),
        StylePreset(
            name = "City Pop",
            description = "Japanese 1980s city pop, funky slap bass, shimmering FM electric piano, crisp brass stabs, smooth bright female vocal, 114 BPM, sparkling summer twilight vibe"
        )
    )

    val lyricSectionTags = listOf(
        "[Intro]",
        "[Verse 1]",
        "[Pre-Chorus]",
        "[Chorus]",
        "[Verse 2]",
        "[Bridge]",
        "[Guitar Solo]",
        "[Instrumental Break]",
        "[Final Chorus]",
        "[Outro]"
    )
}
