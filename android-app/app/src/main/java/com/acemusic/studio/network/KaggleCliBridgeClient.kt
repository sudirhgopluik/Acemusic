package com.acemusic.studio.network

import com.acemusic.studio.data.AppSettings
import com.acemusic.studio.data.JobStatus
import com.acemusic.studio.data.KaggleAuthType
import com.acemusic.studio.data.SongRequest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * Connects to the included Python FastAPI server (`backend/`) which drives the official
 * `kaggle` CLI (https://github.com/Kaggle/kaggle-cli.git) directly via subprocess.
 */
class KaggleCliBridgeClient(
    private val httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(180, TimeUnit.SECONDS)
        .writeTimeout(60, TimeUnit.SECONDS)
        .build()
) : KaggleBackendClient {

    private val json = Json { ignoreUnknownKeys = true }
    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

    private fun Request.Builder.applyBridgeAuthHeaders(settings: AppSettings): Request.Builder {
        when (settings.authType) {
            KaggleAuthType.API_TOKEN -> {
                if (settings.kaggleApiToken.isNotBlank()) {
                    header("X-Kaggle-Token", settings.kaggleApiToken.trim())
                }
            }
            KaggleAuthType.LEGACY_KEY -> {
                if (settings.kaggleUsername.isNotBlank() && settings.kaggleLegacyKey.isNotBlank()) {
                    header("X-Kaggle-Username", settings.kaggleUsername.trim())
                    header("X-Kaggle-Key", settings.kaggleLegacyKey.trim())
                }
            }
        }
        return this
    }

    private fun baseUrl(settings: AppSettings): String {
        val url = settings.bridgeBaseUrl.trim().trimEnd('/')
        if (url.isEmpty()) {
            throw IOException("URL Server Kaggle CLI Bridge belum diisi di Settings.")
        }
        return url
    }

    override suspend fun testConnection(settings: AppSettings): ConnectionCheckResult =
        withContext(Dispatchers.IO) {
            runCatching {
                val req = Request.Builder()
                    .url("${baseUrl(settings)}/health")
                    .applyBridgeAuthHeaders(settings)
                    .get()
                    .build()

                httpClient.newCall(req).execute().use { resp ->
                    val raw = resp.body?.string().orEmpty()
                    if (!resp.isSuccessful) {
                        return@runCatching ConnectionCheckResult(
                            ok = false,
                            message = "Bridge HTTP ${resp.code}: ${raw.take(250)}"
                        )
                    }
                    val obj = json.parseToJsonElement(raw).jsonObject
                    val ok = obj["ok"]?.jsonPrimitive?.booleanOrNull ?: false
                    val version = obj["kaggle_cli_version"]?.jsonPrimitive?.contentOrNull
                    val msg = obj["message"]?.jsonPrimitive?.contentOrNull ?: raw
                    val detectedUser = obj["kaggle_username"]?.jsonPrimitive?.contentOrNull
                    ConnectionCheckResult(
                        ok = ok,
                        message = if (version != null) "$msg ($version)" else msg,
                        detectedUsername = detectedUser
                    )
                }
            }.getOrElse { err ->
                ConnectionCheckResult(
                    ok = false,
                    message = "Tidak dapat menjangkau Bridge Server: ${err.message}"
                )
            }
        }

    override suspend fun submitSongJob(
        request: SongRequest,
        settings: AppSettings
    ): JobSubmissionResult = withContext(Dispatchers.IO) {
        val payload = buildJsonObject {
            put("title", JsonPrimitive(request.title.trim()))
            put("description", JsonPrimitive(request.description.trim()))
            put("lyrics", JsonPrimitive(request.lyrics))
            request.durationSeconds?.let { put("duration", JsonPrimitive(it)) }
            request.seed?.let { put("seed", JsonPrimitive(it)) }
            put("audio_format", JsonPrimitive(request.audioFormat.extension))
            put("generate_abc", JsonPrimitive(request.generateAbcScore))
            request.bpm?.let { put("bpm", JsonPrimitive(it)) }
            request.keyScale?.takeIf { it.isNotBlank() }?.let { put("keyscale", JsonPrimitive(it.trim())) }
            request.timeSignature?.let { put("timesignature", JsonPrimitive(it)) }
            request.language?.takeIf { it.isNotBlank() }?.let { put("language", JsonPrimitive(it.trim())) }
            put("accelerator", JsonPrimitive(request.accelerator.apiName))
            put("precision", JsonPrimitive(request.precision.cliValue))
            put("staged_low_vram", JsonPrimitive(request.stagedLowVram))
            put("loop_depth", JsonPrimitive(request.loopDepth.coerceIn(1, 3)))
            put("whole_song", JsonPrimitive(request.wholeSong))
            if (settings.kaggleUsername.isNotBlank()) {
                put("kaggle_username", JsonPrimitive(settings.kaggleUsername.trim()))
            }
            if (request.customKernelSlug.isNotBlank()) {
                put("kernel_slug", JsonPrimitive(request.customKernelSlug.trim()))
            }
            put("is_private", JsonPrimitive(settings.isPrivateKernel))
            if (settings.cachedModelDatasetSlug.isNotBlank()) {
                put("model_dataset_source", JsonPrimitive(settings.cachedModelDatasetSlug.trim()))
            }
        }

        val req = Request.Builder()
            .url("${baseUrl(settings)}/api/jobs/generate")
            .applyBridgeAuthHeaders(settings)
            .post(payload.toString().toRequestBody(jsonMediaType))
            .build()

        httpClient.newCall(req).execute().use { resp ->
            val raw = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
                throw IOException("Bridge error HTTP ${resp.code}: ${extractDetail(raw)}")
            }
            val obj = json.parseToJsonElement(raw).jsonObject
            JobSubmissionResult(
                kernelRef = obj["kernel_ref"]?.jsonPrimitive?.contentOrNull
                    ?: throw IOException("Response missing kernel_ref"),
                kernelUrl = obj["kernel_url"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                status = JobStatus.fromRaw(obj["status"]?.jsonPrimitive?.contentOrNull),
                detailMessage = obj["cli_output"]?.jsonPrimitive?.contentOrNull ?: "Job dikirim via kaggle-cli"
            )
        }
    }

    override suspend fun getJobStatus(
        kernelRef: String,
        settings: AppSettings
    ): JobStatusResult = withContext(Dispatchers.IO) {
        val parts = kernelRef.trim().split("/")
        if (parts.size < 2) throw IOException("Format kernelRef tidak valid: $kernelRef")

        val req = Request.Builder()
            .url("${baseUrl(settings)}/api/jobs/${parts[0]}/${parts[1]}/status")
            .applyBridgeAuthHeaders(settings)
            .get()
            .build()

        httpClient.newCall(req).execute().use { resp ->
            val raw = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
                throw IOException("Status error HTTP ${resp.code}: ${extractDetail(raw)}")
            }
            val obj = json.parseToJsonElement(raw).jsonObject
            JobStatusResult(
                status = JobStatus.fromRaw(obj["status"]?.jsonPrimitive?.contentOrNull),
                failureMessage = obj["failure_message"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() },
                rawDetail = obj["raw_output"]?.jsonPrimitive?.contentOrNull ?: raw
            )
        }
    }

    override suspend fun downloadJobOutputs(
        kernelRef: String,
        targetDir: File,
        settings: AppSettings
    ): DownloadedOutputResult = withContext(Dispatchers.IO) {
        val parts = kernelRef.trim().split("/")
        if (parts.size < 2) throw IOException("Format kernelRef tidak valid: $kernelRef")
        targetDir.mkdirs()

        val req = Request.Builder()
            .url("${baseUrl(settings)}/api/jobs/${parts[0]}/${parts[1]}/output")
            .applyBridgeAuthHeaders(settings)
            .post("{}".toRequestBody(jsonMediaType))
            .build()

        httpClient.newCall(req).execute().use { resp ->
            val raw = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
                throw IOException("Output error HTTP ${resp.code}: ${extractDetail(raw)}")
            }
            val obj = json.parseToJsonElement(raw).jsonObject
            val logPreview = obj["log_preview"]?.jsonPrimitive?.contentOrNull
            val filesArr = obj["files"]?.jsonArray ?: JsonArray(emptyList())
            val meta = obj["metadata"] as? kotlinx.serialization.json.JsonObject

            var audioFile: File? = null
            var abcFile: File? = null
            val names = mutableListOf<String>()

            for (item in filesArr) {
                val fObj = item.jsonObject
                val fileName = fObj["file_name"]?.jsonPrimitive?.contentOrNull ?: continue
                val downloadUrl = fObj["download_url"]?.jsonPrimitive?.contentOrNull ?: continue
                val isAudio = fObj["is_audio"]?.jsonPrimitive?.booleanOrNull ?: false
                val safeName = File(fileName).name
                names.add(safeName)

                if (isAudio || safeName.endsWith(".abc")) {
                    val dest = File(targetDir, safeName)
                    val dlReq = Request.Builder().url(downloadUrl).get().build()
                    httpClient.newCall(dlReq).execute().use { dlResp ->
                        if (dlResp.isSuccessful) {
                            dlResp.body?.byteStream()?.use { input ->
                                dest.outputStream().use { output -> input.copyTo(output) }
                            }
                            if (isAudio && audioFile == null) audioFile = dest
                            if (safeName.endsWith(".abc") && abcFile == null) abcFile = dest
                        }
                    }
                }
            }

            val aceRes = meta?.get("acemusic_result") as? kotlinx.serialization.json.JsonObject
            val cfg = meta?.get("config") as? kotlinx.serialization.json.JsonObject

            DownloadedOutputResult(
                audioFile = audioFile,
                abcScoreFile = abcFile,
                logPreview = logPreview,
                bpm = aceRes?.get("bpm")?.jsonPrimitive?.intOrNull
                    ?: cfg?.get("bpm")?.jsonPrimitive?.intOrNull,
                keyScale = aceRes?.get("keyscale")?.jsonPrimitive?.contentOrNull
                    ?: cfg?.get("keyscale")?.jsonPrimitive?.contentOrNull,
                durationSeconds = aceRes?.get("duration")?.jsonPrimitive?.intOrNull
                    ?: cfg?.get("duration")?.jsonPrimitive?.intOrNull,
                allFileNames = names
            )
        }
    }

    private fun extractDetail(raw: String): String {
        return runCatching {
            json.parseToJsonElement(raw).jsonObject["detail"]?.jsonPrimitive?.contentOrNull ?: raw.take(300)
        }.getOrElse { raw.take(300) }
    }
}
