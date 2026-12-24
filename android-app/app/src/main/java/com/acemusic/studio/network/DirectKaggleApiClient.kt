package com.acemusic.studio.network

import com.acemusic.studio.data.AppSettings
import com.acemusic.studio.data.JobStatus
import com.acemusic.studio.data.KaggleAuthType
import com.acemusic.studio.data.KaggleScriptGenerator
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
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.Credentials
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * Direct Kaggle RPC client mirroring the official Kaggle CLI (`kagglesdk`) protocol:
 * POST https://api.kaggle.com/v1/kernels.KernelsApiService/{MethodName}
 * Supports both Bearer `KAGGLE_API_TOKEN` (KGAT_...) and Legacy Basic Auth (`username:key`).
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

    private fun postRpc(method: String, body: JsonObject, settings: AppSettings): JsonObject {
        val url = "${baseUrl.trimEnd('/')}/v1/kernels.KernelsApiService/$method"
        val authHeader = buildAuthHeader(settings)
        val request = Request.Builder()
            .url(url)
            .header("Authorization", authHeader)
            .header("Content-Type", "application/json")
            .header("User-Agent", "kaggle-api/v1.7.0 (AceMusicStudioAndroid/1.0)")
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

    private fun extractErrorMessage(raw: String): String {
        return runCatching {
            val obj = json.parseToJsonElement(raw).jsonObject
            obj["message"]?.jsonPrimitive?.contentOrNull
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
        val username = settings.kaggleUsername.trim()
        if (username.isEmpty()) {
            throw IOException("Kaggle Username wajib diisi di Settings (dibutuhkan untuk slug kernel: username/slug).")
        }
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
