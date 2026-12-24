package com.acemusic.studio

import com.acemusic.studio.data.AppSettings
import com.acemusic.studio.data.AudioFormat
import com.acemusic.studio.data.BackendMode
import com.acemusic.studio.data.JobStatus
import com.acemusic.studio.data.KaggleAccelerator
import com.acemusic.studio.data.KaggleAuthType
import com.acemusic.studio.data.KaggleScriptGenerator
import com.acemusic.studio.data.SongRequest
import com.acemusic.studio.network.DirectKaggleApiClient
import com.acemusic.studio.network.KaggleCliBridgeClient
import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files

class KaggleBackendClientsTest {

    @Test
    fun slugifyAndScriptGenerationWork() {
        assertEquals("midnight-lo-fi-beat", KaggleScriptGenerator.slugify("Midnight Lo-Fi Beat!"))
        assertEquals("acemusic-hi", KaggleScriptGenerator.slugify("Hi"))

        val script = KaggleScriptGenerator.generateRunnerScript(
            SongRequest(
                title = "Evening Jazz Trio",
                description = "Warm jazz piano, brushed drums, 112 BPM",
                lyrics = "",
                durationSeconds = 60,
                audioFormat = AudioFormat.FLAC,
                generateAbcScore = true
            )
        )
        assertTrue(script.contains("ACE-Music-V1-Flash"))
        assertTrue(script.contains("base64.b64decode"))
        assertTrue(!script.contains("\\\"\\\"\\\""))
        assertTrue(script.contains("ACEMUSIC_UV"))
    }

    @Test
    fun directKaggleApiClientHandlesSaveStatusAndDownload() = runTest {
        val server = MockWebServer()
        server.start()
        try {
            val baseUrl = server.url("/").toString().trimEnd('/')
            val client = DirectKaggleApiClient(baseUrl = baseUrl)
            val settings = AppSettings(
                backendMode = BackendMode.DIRECT_KAGGLE_API,
                authType = KaggleAuthType.API_TOKEN,
                kaggleUsername = "sudirhgopluik",
                kaggleApiToken = "KGAT_demo_token"
            )

            // 1. SaveKernel (Kaggle returns ref with leading /code/ prefix!)
            server.enqueue(
                MockResponse()
                    .setResponseCode(200)
                    .setBody("""{"ref":"/code/sudirhgopluik/sunset-synthwave","url":"https://www.kaggle.com/code/sudirhgopluik/sunset-synthwave","versionNumber":1}""")
            )
            val submitRes = client.submitSongJob(
                SongRequest(
                    title = "Sunset Synthwave",
                    description = "Retrowave analog synth, 118 BPM",
                    accelerator = KaggleAccelerator.TESLA_T4
                ),
                settings
            )
            val saveReq = server.takeRequest()
            assertEquals("/v1/kernels.KernelsApiService/SaveKernel", saveReq.path)
            assertEquals("Bearer KGAT_demo_token", saveReq.getHeader("Authorization"))
            assertEquals("sudirhgopluik/sunset-synthwave", submitRes.kernelRef)
            assertEquals(JobStatus.QUEUED, submitRes.status)

            // 2. GetKernelSessionStatus
            server.enqueue(
                MockResponse()
                    .setResponseCode(200)
                    .setBody("""{"status":"COMPLETE"}""")
            )
            val statusRes = client.getJobStatus(submitRes.kernelRef, settings)
            assertEquals(JobStatus.COMPLETE, statusRes.status)
            assertEquals("/v1/kernels.KernelsApiService/GetKernelSessionStatus", server.takeRequest().path)

            // 3. ListKernelSessionOutput + signed file download + Kaggle JSON array log format
            val audioUrl = server.url("/signed/Sunset_Synthwave.mp3").toString()
            server.enqueue(
                MockResponse()
                    .setResponseCode(200)
                    .setBody("""{"files":[{"fileName":"Sunset_Synthwave.mp3","url":"$audioUrl"}],"log":"[{\"stream_name\":\"stdout\",\"data\":\"SUCCESS!\"}]"}""")
            )
            server.enqueue(
                MockResponse()
                    .setResponseCode(200)
                    .setBody("FAKE_MP3_PAYLOAD")
            )

            val tempDir = Files.createTempDirectory("acemusic_test").toFile()
            val out = client.downloadJobOutputs(submitRes.kernelRef, tempDir, settings)
            assertNotNull(out.audioFile)
            assertEquals("Sunset_Synthwave.mp3", out.audioFile?.name)
            assertEquals("FAKE_MP3_PAYLOAD", out.audioFile?.readText())
            assertEquals("SUCCESS!", out.logPreview)
            tempDir.deleteRecursively()
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun bridgeClientHandlesHealthAndGenerate() = runTest {
        val server = MockWebServer()
        server.start()
        try {
            val baseUrl = server.url("/").toString().trimEnd('/')
            val client = KaggleCliBridgeClient()
            val settings = AppSettings(
                backendMode = BackendMode.KAGGLE_CLI_BRIDGE,
                bridgeBaseUrl = baseUrl,
                authType = KaggleAuthType.API_TOKEN,
                kaggleApiToken = "KGAT_bridge_token",
                kaggleUsername = "sudirhgopluik"
            )

            server.enqueue(
                MockResponse()
                    .setResponseCode(200)
                    .setBody("""{"ok":true,"kaggle_cli_available":true,"kaggle_cli_version":"Kaggle API 1.7.4","authenticated":true,"kaggle_username":"sudirhgopluik","message":"Ready"}""")
            )
            val health = client.testConnection(settings)
            assertTrue(health.ok)
            assertEquals("sudirhgopluik", health.detectedUsername)
            assertEquals("KGAT_bridge_token", server.takeRequest().getHeader("X-Kaggle-Token"))
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun liveServerScriptAndStatusWork() = runTest {
        val liveScript = KaggleScriptGenerator.generateLiveServerScript(
            owner = "rdmstory",
            config = com.acemusic.studio.data.LiveServerStartConfig(idleTimeoutMinutes = 25)
        )
        assertTrue(liveScript.contains("KAGGLE_API_V1_TOKEN"))
        assertTrue(liveScript.contains("DownloadDataset"))
        assertTrue(liveScript.contains("CreateDatasetVersion"))
        assertTrue(!liveScript.contains("\\\"\\\"\\\""))

        val server = MockWebServer()
        server.start()
        try {
            val baseUrl = server.url("/").toString().trimEnd('/')
            val client = DirectKaggleApiClient(baseUrl = baseUrl)
            val settings = AppSettings(
                backendMode = BackendMode.DIRECT_KAGGLE_API,
                authType = KaggleAuthType.API_TOKEN,
                kaggleUsername = "rdmstory",
                kaggleApiToken = "KGAT_demo_token"
            )
            server.enqueue(MockResponse().setResponseCode(200).setBody("""{"status":"RUNNING"}"""))
            server.enqueue(
                MockResponse().setResponseCode(200).setBody(
                    """{"state":"READY","gpu":"Tesla T4","message":"GPU siap!","completedJobs":{"live_123":{"status":"COMPLETE","title":"Test","audioFile":"live_123_Test.mp3","bpm":92}}}"""
                )
            )
            val status = client.getLiveServerStatus(settings)
            assertEquals(com.acemusic.studio.data.LiveServerState.READY, status.serverState)
            assertEquals("Tesla T4", status.gpu)
            assertEquals("live_123_Test.mp3", status.completedJobs["live_123"]?.audioFile)
            assertEquals(92, status.completedJobs["live_123"]?.bpm)
        } finally {
            server.shutdown()
        }
    }
}
