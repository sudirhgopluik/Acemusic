package com.acemusic.studio.network

import com.acemusic.studio.data.AppSettings
import com.acemusic.studio.data.JobStatus
import com.acemusic.studio.data.KaggleAuthType
import com.acemusic.studio.data.KaggleScriptGenerator
import com.acemusic.studio.data.LiveCompletedJobInfo
import com.acemusic.studio.data.LiveServerStartConfig
import com.acemusic.studio.data.LiveServerState
import com.acemusic.studio.data.LiveServerStatus
import com.acemusic.studio.data.SongRequest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import okhttp3.Credentials
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.File
import java.io.IOException
import java.util.UUID
import java.util.concurrent.TimeUnit

/**
 * Direct Kaggle RPC client mirroring the official Kaggle CLI (`kagglesdk`) protocol:
 * - Kernels: POST https://api.kaggle.com/v1/kernels.KernelsApiService/{Method}
 * - Datasets (Zero-Tunnel Live Server queue/outbox):
 *   POST https://api.kaggle.com/v1/blobs.BlobApiService/StartBlobUpload
 *   POST https://api.kaggle.com/v1/datasets.DatasetApiService/{CreateDataset,CreateDatasetVersion,DownloadDataset}
 */
class DirectKaggleApiClient(
    private val baseUrl: String = "https://api.kaggle.com",
    private val httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(120, TimeUnit.SECONDS)
        .writeTimeout(60, TimeUnit.SECONDS)
        .build()
) : KaggleBackendClient {

    private val json = Json { ignoreUnknownKeys = true }
    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()
    private val binaryMediaType = "application/octet-stream".toMediaType()
    private val audioExts = setOf("mp3", "flac", "wav", "m4a", "opus", "ogg")

    private fun buildAuthHeader(settings: AppSettings): String {
        return when (settings.authType) {
            KaggleAuthType.API_TOKEN -> {
                val token = settings.kaggleApiToken.trim()
                if (token.isEmpty()) {
                    throw IOException("Kaggle API Token belum diisi. Buka tab Settings untuk mengisi token KGAT_...")
                }
                "Bearer $token"
            }
            KaggleAuthType.LEGACY_KEY -> {
                val user = settings.kaggleUsername.trim()
                val key = settings.kaggleLegacyKey.trim()
                if (user.isEmpty() || key.isEmpty()) {
                    throw IOException("Username dan Legacy API Key Kaggle wajib diisi di Settings.")
                }
                Credentials.basic(user, key)
            }
        }
    }

    private fun requireUsername(settings: AppSettings): String {
        val username = settings.kaggleUsername.trim()
        if (username.isEmpty()) {
            throw IOException("Kaggle Username wajib diisi di Settings.")
        }
        return username
    }

    private fun postServiceRpc(service: String, method: String, body: JsonObject, settings: AppSettings): JsonObject {
        val url = "${baseUrl.trimEnd('/')}/v1/$service/$method"
        val authHeader = buildAuthHeader(settings)
        val request = Request.Builder()
            .url(url)
            .header("Authorization", authHeader)
            .header("Content-Type", "application/json")
            .header("User-Agent", "kaggle-api/v1.7.0 (AceMusicStudioAndroid/1.1)")
            .post(body.toString().toRequestBody(jsonMediaType))
            .build()

        httpClient.newCall(request).execute().use { response ->
            val rawBody = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                throw IOException("Kaggle API HTTP ${response.code}: ${extractErrorMessage(rawBody)}")
            }
            if (rawBody.isBlank()) return JsonObject(emptyMap())
            val parsed = json.parseToJsonElement(rawBody).jsonObject
            val rpcCode = parsed["code"]?.jsonPrimitive?.intOrNull
            if (rpcCode != null && rpcCode >= 400) {
                val msg = parsed["message"]?.jsonPrimitive?.contentOrNull ?: rawBody
                throw IOException("Kaggle API Error ($rpcCode): $msg")
            }
            return parsed
        }
    }

    private fun postRpc(method: String, body: JsonObject, settings: AppSettings): JsonObject =
        postServiceRpc("kernels.KernelsApiService", method, body, settings)

    private fun extractErrorMessage(raw: String): String {
        return runCatching {
            val obj = json.parseToJsonElement(raw).jsonObject
            obj["message"]?.jsonPrimitive?.contentOrNull
                ?: obj["error"]?.jsonObject?.get("message")?.jsonPrimitive?.contentOrNull
                ?: obj["error"]?.jsonPrimitive?.contentOrNull
                ?: raw.take(300)
        }.getOrElse { raw.take(300) }
    }

    override suspend fun testConnection(settings: AppSettings): ConnectionCheckResult =
        withContext(Dispatchers.IO) {
            runCatching {
                val payload = buildJsonObject {
                    put("group", JsonPrimitive("PROFILE"))
                    put("pageSize", JsonPrimitive(3))
                }
                val resp = postRpc("ListKernels", payload, settings)
                val kernels = resp["kernels"] as? JsonArray
                val detectedOwner = kernels?.firstOrNull()?.jsonObject
                    ?.get("ref")?.jsonPrimitive?.contentOrNull
                    ?.substringBefore('/', missingDelimiterValue = "")
                    ?.takeIf { it.isNotBlank() }
                val count = kernels?.size ?: 0
                ConnectionCheckResult(
                    ok = true,
                    message = "Terhubung ke Kaggle API! ($count kernel terbaru terbaca)",
                    detectedUsername = detectedOwner ?: settings.kaggleUsername.takeIf { it.isNotBlank() }
                )
            }.getOrElse { err ->
                ConnectionCheckResult(
                    ok = false,
                    message = err.message ?: "Gagal menghubungi Kaggle API"
                )
            }
        }

    override suspend fun submitSongJob(
        request: SongRequest,
        settings: AppSettings
    ): JobSubmissionResult = withContext(Dispatchers.IO) {
        val username = requireUsername(settings)
        val slug = if (request.customKernelSlug.isNotBlank()) {
            KaggleScriptGenerator.slugify(request.customKernelSlug)
        } else {
            KaggleScriptGenerator.slugify(request.title)
        }
        val fullSlug = "$username/$slug"
        val scriptSource = KaggleScriptGenerator.generateRunnerScript(request)

        val datasetSources = buildJsonArray {
            val ds = settings.cachedModelDatasetSlug.trim()
            if (ds.isNotEmpty()) {
                add(JsonPrimitive(ds))
            }
        }

        val payload = buildJsonObject {
            put("slug", JsonPrimitive(fullSlug))
            put("newTitle", JsonPrimitive(request.title.trim()))
            put("text", JsonPrimitive(scriptSource))
            put("language", JsonPrimitive("python"))
            put("kernelType", JsonPrimitive("script"))
            put("isPrivate", JsonPrimitive(settings.isPrivateKernel))
            put("enableGpu", JsonPrimitive(true))
            put("enableTpu", JsonPrimitive(false))
            put("enableInternet", JsonPrimitive(true))
            put("machineShape", JsonPrimitive(request.accelerator.apiName))
            if (datasetSources.isNotEmpty()) {
                put("datasetDataSources", datasetSources)
            }
        }

        val resp = postRpc("SaveKernel", payload, settings)
        val errorText = resp["error"]?.jsonPrimitive?.contentOrNull
        if (!errorText.isNullOrBlank()) {
            throw IOException("Kaggle menolak kernel: $errorText")
        }

        val rawRef = resp["ref"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() } ?: fullSlug
        val ref = normalizeKernelRef(rawRef)
        val url = resp["url"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
            ?: "https://www.kaggle.com/code/$ref"
        val version = resp["versionNumber"]?.jsonPrimitive?.intOrNull

        JobSubmissionResult(
            kernelRef = ref,
            kernelUrl = url,
            status = JobStatus.QUEUED,
            detailMessage = if (version != null) {
                "Kernel versi $version berhasil dikirim ke Kaggle (${request.accelerator.apiName})"
            } else {
                "Kernel berhasil dikirim ke Kaggle (${request.accelerator.apiName})"
            }
        )
    }

    override suspend fun getJobStatus(
        kernelRef: String,
        settings: AppSettings
    ): JobStatusResult = withContext(Dispatchers.IO) {
        val (owner, slug) = parseKernelRef(kernelRef)
        val payload = buildJsonObject {
            put("userName", JsonPrimitive(owner))
            put("kernelSlug", JsonPrimitive(slug))
        }
        val resp = postRpc("GetKernelSessionStatus", payload, settings)
        val statusStr = resp["status"]?.jsonPrimitive?.contentOrNull
        val failureMsg = resp["failureMessage"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }

        JobStatusResult(
            status = JobStatus.fromRaw(statusStr),
            failureMessage = failureMsg,
            rawDetail = resp.toString()
        )
    }

    override suspend fun downloadJobOutputs(
        kernelRef: String,
        targetDir: File,
        settings: AppSettings
    ): DownloadedOutputResult = withContext(Dispatchers.IO) {
        val (owner, slug) = parseKernelRef(kernelRef)
        targetDir.mkdirs()

        val payload = buildJsonObject {
            put("userName", JsonPrimitive(owner))
            put("kernelSlug", JsonPrimitive(slug))
            put("pageSize", JsonPrimitive(50))
        }
        val resp = postRpc("ListKernelSessionOutput", payload, settings)
        val logText = formatKaggleLog(resp["log"]?.jsonPrimitive?.contentOrNull)
        val filesJson = resp["files"]?.jsonArray ?: JsonArray(emptyList())

        var audioFile: File? = null
        var abcScoreFile: File? = null
        var bpm: Int? = null
        var keyScale: String? = null
        var durationSec: Int? = null
        val downloadedNames = mutableListOf<String>()

        for (element in filesJson) {
            val obj = element.jsonObject
            val fileName = obj["fileName"]?.jsonPrimitive?.contentOrNull ?: continue
            val url = obj["url"]?.jsonPrimitive?.contentOrNull ?: continue
            val safeName = File(fileName).name
            val destFile = File(targetDir, safeName)

            downloadSignedUrl(url, destFile)
            downloadedNames.add(safeName)

            val ext = destFile.extension.lowercase()
            if (ext in audioExts && audioFile == null) {
                audioFile = destFile
            } else if (ext == "abc" && abcScoreFile == null) {
                abcScoreFile = destFile
            } else if (safeName == "song_metadata.json") {
                runCatching {
                    val meta = json.parseToJsonElement(destFile.readText()).jsonObject
                    val aceRes = meta["acemusic_result"]?.jsonObject
                    val plan = aceRes?.get("plan") as? JsonObject
                    val cfg = meta["config"]?.jsonObject
                    bpm = plan?.get("bpm")?.jsonPrimitive?.intOrNull
                        ?: aceRes?.get("bpm")?.jsonPrimitive?.intOrNull
                        ?: cfg?.get("bpm")?.jsonPrimitive?.intOrNull
                    keyScale = plan?.get("keyscale")?.jsonPrimitive?.contentOrNull
                        ?: aceRes?.get("keyscale")?.jsonPrimitive?.contentOrNull
                        ?: cfg?.get("keyscale")?.jsonPrimitive?.contentOrNull
                    durationSec = plan?.get("duration")?.jsonPrimitive?.intOrNull
                        ?: aceRes?.get("duration")?.jsonPrimitive?.intOrNull
                        ?: cfg?.get("duration")?.jsonPrimitive?.intOrNull
                }
            }
        }

        DownloadedOutputResult(
            audioFile = audioFile,
            abcScoreFile = abcScoreFile,
            logPreview = logText?.takeLast(12_000),
            bpm = bpm,
            keyScale = keyScale,
            durationSeconds = durationSec,
            allFileNames = downloadedNames
        )
    }

    // ---- Zero-Tunnel Live Server (Kaggle Datasets Queue + Outbox) ----

    private fun uploadDatasetSingleFile(
        owner: String,
        datasetSlug: String,
        datasetTitle: String,
        fileName: String,
        bytes: ByteArray,
        versionNote: String,
        settings: AppSettings
    ) {
        val startBody = buildJsonObject {
            put("type", JsonPrimitive("DATASET"))
            put("name", JsonPrimitive(fileName))
            put("contentLength", JsonPrimitive(bytes.size))
            put("lastModifiedEpochSeconds", JsonPrimitive(System.currentTimeMillis() / 1000L))
        }
        val blobResp = postServiceRpc("blobs.BlobApiService", "StartBlobUpload", startBody, settings)
        val blobToken = blobResp["token"]?.jsonPrimitive?.contentOrNull
            ?: throw IOException("StartBlobUpload tidak mengembalikan token")
        val createUrl = blobResp["createUrl"]?.jsonPrimitive?.contentOrNull
            ?: throw IOException("StartBlobUpload tidak mengembalikan createUrl")

        val putReq = Request.Builder()
            .url(createUrl)
            .put(bytes.toRequestBody(binaryMediaType))
            .build()
        httpClient.newCall(putReq).execute().use { putResp ->
            if (!putResp.isSuccessful) {
                throw IOException("Gagal upload blob $fileName: HTTP ${putResp.code}")
            }
        }

        val filesArr = buildJsonArray {
            add(buildJsonObject { put("token", JsonPrimitive(blobToken)) })
        }

        val versionBody = buildJsonObject {
            put("ownerSlug", JsonPrimitive(owner))
            put("datasetSlug", JsonPrimitive(datasetSlug))
            put(
                "body",
                buildJsonObject {
                    put("versionNotes", JsonPrimitive(versionNote.take(180)))
                    put("deleteOldVersions", JsonPrimitive(true))
                    put("files", filesArr)
                }
            )
        }
        val verResult = runCatching {
            postServiceRpc("datasets.DatasetApiService", "CreateDatasetVersion", versionBody, settings)
        }
        val verErr = verResult.getOrNull()?.get("error")?.jsonPrimitive?.contentOrNull
        if (verResult.isFailure || !verErr.isNullOrBlank()) {
            val createBody = buildJsonObject {
                put("ownerSlug", JsonPrimitive(owner))
                put("slug", JsonPrimitive(datasetSlug))
                put("title", JsonPrimitive(datasetTitle))
                put("licenseName", JsonPrimitive("CC0-1.0"))
                put("isPrivate", JsonPrimitive(true))
                put("files", filesArr)
            }
            val created = postServiceRpc("datasets.DatasetApiService", "CreateDataset", createBody, settings)
            val createErr = created["error"]?.jsonPrimitive?.contentOrNull
            if (!createErr.isNullOrBlank()) {
                throw IOException("Gagal membuat dataset $owner/$datasetSlug: $createErr")
            }
        }
    }

    private fun downloadDatasetFileRaw(
        owner: String,
        datasetSlug: String,
        fileName: String,
        settings: AppSettings
    ): ByteArray? {
        val url = "${baseUrl.trimEnd('/')}/v1/datasets.DatasetApiService/DownloadDataset"
        val body = buildJsonObject {
            put("ownerSlug", JsonPrimitive(owner))
            put("datasetSlug", JsonPrimitive(datasetSlug))
            put("fileName", JsonPrimitive(fileName))
            put("raw", JsonPrimitive(true))
        }
        val req = Request.Builder()
            .url(url)
            .header("Authorization", buildAuthHeader(settings))
            .header("Content-Type", "application/json")
            .header("User-Agent", "kaggle-api/v1.7.0 (AceMusicStudioAndroid/1.1)")
            .post(body.toString().toRequestBody(jsonMediaType))
            .build()

        httpClient.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return null
            return resp.body?.bytes()
        }
    }

    override suspend fun startLiveServer(
        config: LiveServerStartConfig,
        settings: AppSettings
    ): JobSubmissionResult = withContext(Dispatchers.IO) {
        val owner = requireUsername(settings)

        // Reset queue dataset to command="run" with empty queue before booting GPU server
        val initQueue = buildJsonObject {
            put("updatedAt", JsonPrimitive(System.currentTimeMillis() / 1000L))
            put("command", JsonPrimitive("run"))
            put("jobs", JsonArray(emptyList()))
        }
        uploadDatasetSingleFile(
            owner = owner,
            datasetSlug = KaggleScriptGenerator.LIVE_QUEUE_SLUG,
            datasetTitle = "ACE Music Live Queue",
            fileName = "queue.json",
            bytes = initQueue.toString().toByteArray(Charsets.UTF_8),
            versionNote = "start live server",
            settings = settings
        )

        val script = KaggleScriptGenerator.generateLiveServerScript(owner, config)
        val fullSlug = "$owner/${KaggleScriptGenerator.LIVE_SERVER_SLUG}"
        val datasetSources = buildJsonArray {
            val ds = settings.cachedModelDatasetSlug.trim()
            if (ds.isNotEmpty()) add(JsonPrimitive(ds))
        }

        val payload = buildJsonObject {
            put("slug", JsonPrimitive(fullSlug))
            put("newTitle", JsonPrimitive("ACE Music Live Server"))
            put("text", JsonPrimitive(script))
            put("language", JsonPrimitive("python"))
            put("kernelType", JsonPrimitive("script"))
            put("isPrivate", JsonPrimitive(settings.isPrivateKernel))
            put("enableGpu", JsonPrimitive(true))
            put("enableTpu", JsonPrimitive(false))
            put("enableInternet", JsonPrimitive(true))
            put("machineShape", JsonPrimitive(config.accelerator.apiName))
            if (datasetSources.isNotEmpty()) {
                put("datasetDataSources", datasetSources)
            }
        }

        val resp = postRpc("SaveKernel", payload, settings)
        val err = resp["error"]?.jsonPrimitive?.contentOrNull
        if (!err.isNullOrBlank()) throw IOException("Kaggle menolak Live Server: $err")

        val ref = normalizeKernelRef(resp["ref"]?.jsonPrimitive?.contentOrNull ?: fullSlug)
        val url = resp["url"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
            ?: "https://www.kaggle.com/code/$ref"

        JobSubmissionResult(
            kernelRef = ref,
            kernelUrl = url,
            status = JobStatus.QUEUED,
            detailMessage = "Live Server GPU dimulai (${config.accelerator.apiName}). Tunggu 1x warmup, setelah itu ~45 dtk/lagu!"
        )
    }

    override suspend fun getLiveServerStatus(settings: AppSettings): LiveServerStatus =
        withContext(Dispatchers.IO) {
            val owner = requireUsername(settings)
            val kernelRef = "$owner/${KaggleScriptGenerator.LIVE_SERVER_SLUG}"

            val kernelStatus = runCatching {
                getJobStatus(kernelRef, settings).status
            }.getOrDefault(JobStatus.UNKNOWN)

            val rawStateBytes = runCatching {
                downloadDatasetFileRaw(owner, KaggleScriptGenerator.LIVE_OUTBOX_SLUG, "server_state.json", settings)
            }.getOrNull()

            val stateObj = rawStateBytes?.let { bytes ->
                runCatching { json.parseToJsonElement(bytes.decodeToString()).jsonObject }.getOrNull()
            }

            val parsedCompleted = mutableMapOf<String, LiveCompletedJobInfo>()
            (stateObj?.get("completedJobs") as? JsonObject)?.forEach { (jobId, element) ->
                val obj = element as? JsonObject ?: return@forEach
                parsedCompleted[jobId] = LiveCompletedJobInfo(
                    jobId = jobId,
                    status = JobStatus.fromRaw(obj["status"]?.jsonPrimitive?.contentOrNull),
                    title = obj["title"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                    audioFile = obj["audioFile"]?.jsonPrimitive?.contentOrNull,
                    scoreFile = obj["scoreFile"]?.jsonPrimitive?.contentOrNull,
                    bpm = obj["bpm"]?.jsonPrimitive?.intOrNull,
                    keyScale = obj["keyscale"]?.jsonPrimitive?.contentOrNull,
                    durationSeconds = obj["duration"]?.jsonPrimitive?.intOrNull,
                    elapsedSeconds = obj["elapsedSeconds"]?.jsonPrimitive?.doubleOrNull,
                    error = obj["error"]?.jsonPrimitive?.contentOrNull
                )
            }

            var serverState = LiveServerState.fromRaw(stateObj?.get("state")?.jsonPrimitive?.contentOrNull)
            if (stateObj == null) {
                serverState = when (kernelStatus) {
                    JobStatus.QUEUED, JobStatus.RUNNING -> LiveServerState.STARTING
                    JobStatus.ERROR -> LiveServerState.ERROR
                    JobStatus.COMPLETE, JobStatus.CANCELLED -> LiveServerState.STOPPED
                    else -> LiveServerState.OFFLINE
                }
            } else if (kernelStatus in setOf(JobStatus.COMPLETE, JobStatus.ERROR, JobStatus.CANCELLED) &&
                serverState in setOf(LiveServerState.STARTING, LiveServerState.READY, LiveServerState.GENERATING)
            ) {
                serverState = if (kernelStatus == JobStatus.ERROR) LiveServerState.ERROR else LiveServerState.STOPPED
            }

            val defaultMsg = when (serverState) {
                LiveServerState.STARTING -> "Warmup model ACE-Music V1 Flash di Kaggle GPU..."
                LiveServerState.READY -> "GPU siap & hangat! Kirim lagu untuk render cepat."
                LiveServerState.GENERATING -> "Sedang merender lagu di GPU..."
                LiveServerState.STOPPED -> "Server GPU sedang mati (kuota aman)."
                LiveServerState.ERROR -> "Server GPU mengalami error. Cek log kernel."
                LiveServerState.OFFLINE -> "Live Server belum pernah dinyalakan."
            }

            LiveServerStatus(
                kernelRef = kernelRef,
                kernelStatus = kernelStatus,
                serverState = serverState,
                gpu = stateObj?.get("gpu")?.jsonPrimitive?.contentOrNull,
                activeJobId = stateObj?.get("activeJobId")?.jsonPrimitive?.contentOrNull,
                activeJobTitle = stateObj?.get("activeJobTitle")?.jsonPrimitive?.contentOrNull,
                heartbeatAtEpochSec = stateObj?.get("heartbeatAt")?.jsonPrimitive?.longOrNull,
                message = stateObj?.get("message")?.jsonPrimitive?.contentOrNull ?: defaultMsg,
                completedJobs = parsedCompleted
            )
        }

    override suspend fun enqueueLiveSong(
        request: SongRequest,
        settings: AppSettings
    ): LiveEnqueueResult = withContext(Dispatchers.IO) {
        val owner = requireUsername(settings)
        val existingBytes = runCatching {
            downloadDatasetFileRaw(owner, KaggleScriptGenerator.LIVE_QUEUE_SLUG, "queue.json", settings)
        }.getOrNull()

        val existingJobs = existingBytes?.let { bytes ->
            runCatching {
                json.parseToJsonElement(bytes.decodeToString()).jsonObject["jobs"]?.jsonArray?.toList()
            }.getOrNull()
        }.orEmpty().takeLast(20)

        val jobId = "live_${UUID.randomUUID().toString().replace("-", "").take(8)}"
        val newJobObj = buildJsonObject {
            put("id", JsonPrimitive(jobId))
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
            put("whole_song", JsonPrimitive(request.wholeSong))
        }

        val updatedQueue = buildJsonObject {
            put("updatedAt", JsonPrimitive(System.currentTimeMillis() / 1000L))
            put("command", JsonPrimitive("run"))
            put("jobs", JsonArray(existingJobs + newJobObj))
        }

        uploadDatasetSingleFile(
            owner = owner,
            datasetSlug = KaggleScriptGenerator.LIVE_QUEUE_SLUG,
            datasetTitle = "ACE Music Live Queue",
            fileName = "queue.json",
            bytes = updatedQueue.toString().toByteArray(Charsets.UTF_8),
            versionNote = "enqueue $jobId",
            settings = settings
        )

        LiveEnqueueResult(
            jobId = jobId,
            message = "Lagu '${request.title}' masuk antrean Live Server! GPU akan langsung merender."
        )
    }

    override suspend fun stopLiveServer(settings: AppSettings): String = withContext(Dispatchers.IO) {
        val owner = requireUsername(settings)
        val shutdownQueue = buildJsonObject {
            put("updatedAt", JsonPrimitive(System.currentTimeMillis() / 1000L))
            put("command", JsonPrimitive("shutdown"))
            put("jobs", JsonArray(emptyList()))
        }
        uploadDatasetSingleFile(
            owner = owner,
            datasetSlug = KaggleScriptGenerator.LIVE_QUEUE_SLUG,
            datasetTitle = "ACE Music Live Queue",
            fileName = "queue.json",
            bytes = shutdownQueue.toString().toByteArray(Charsets.UTF_8),
            versionNote = "shutdown live server",
            settings = settings
        )
        "Perintah matikan GPU dikirim ke $owner/${KaggleScriptGenerator.LIVE_QUEUE_SLUG}. Server berhenti dalam ~10 detik."
    }

    override suspend fun downloadLiveOutboxFile(
        fileName: String,
        targetDir: File,
        settings: AppSettings
    ): File = withContext(Dispatchers.IO) {
        val owner = requireUsername(settings)
        val safeName = File(fileName).name
        val bytes = downloadDatasetFileRaw(owner, KaggleScriptGenerator.LIVE_OUTBOX_SLUG, safeName, settings)
            ?: throw IOException("File '$safeName' belum tersedia di $owner/${KaggleScriptGenerator.LIVE_OUTBOX_SLUG}")
        targetDir.mkdirs()
        val dest = File(targetDir, safeName)
        dest.writeBytes(bytes)
        dest
    }

    private fun formatKaggleLog(rawLog: String?): String? {
        if (rawLog.isNullOrBlank()) return null
        return runCatching {
            val arr = json.parseToJsonElement(rawLog).jsonArray
            buildString {
                for (item in arr) {
                    val data = item.jsonObject["data"]?.jsonPrimitive?.contentOrNull
                    if (data != null) append(data)
                }
            }.ifBlank { rawLog }
        }.getOrDefault(rawLog)
    }

    private fun downloadSignedUrl(url: String, destFile: File) {
        val req = Request.Builder().url(url).get().build()
        httpClient.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) {
                throw IOException("Gagal mengunduh file ${destFile.name}: HTTP ${resp.code}")
            }
            val body = resp.body ?: throw IOException("Body kosong untuk ${destFile.name}")
            body.byteStream().use { input ->
                destFile.outputStream().use { output ->
                    input.copyTo(output)
                }
            }
        }
    }

    private fun normalizeKernelRef(raw: String): String {
        val cleaned = raw.trim()
            .removePrefix("https://www.kaggle.com/")
            .removePrefix("https://kaggle.com/")
            .trim('/')
            .removePrefix("code/")
            .trim('/')
        val parts = cleaned.split("/").filter { it.isNotBlank() }
        return if (parts.size >= 2) "${parts[0]}/${parts[1]}" else cleaned
    }

    private fun parseKernelRef(ref: String): Pair<String, String> {
        val normalized = normalizeKernelRef(ref)
        val parts = normalized.split("/")
        if (parts.size < 2 || parts[0].isBlank() || parts[1].isBlank()) {
            throw IOException("Format kernelRef tidak valid: '$ref' (harus username/kernel-slug)")
        }
        return parts[0] to parts[1]
    }
}
