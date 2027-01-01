package com.music.laya.playback

import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okio.Buffer
import okio.ByteString.Companion.encodeUtf8
import okio.Path.Companion.toOkioPath
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull

class ModelDownloadsTest {

    @Test
    fun `a model is kept only when it matches its hash, and delete frees it`() = runBlocking {
        val body = "weights"
        val model = ModelDownloads.Model("fake.onnx", body.length.toLong(), body.encodeUtf8().sha256().hex())
        val dir = kotlin.io.path.createTempDirectory("models").toFile()
        MockWebServer().use { server ->
            // The first source fails outright, the second has the right size but wrong bytes.
            server.enqueue(MockResponse().setResponseCode(503))
            server.enqueue(MockResponse().setBody("wrongs!"))
            // Then the first source serves the real file.
            server.enqueue(MockResponse().setBody(Buffer().writeUtf8(body)))
            ModelDownloads.sources = listOf(server.url("/a/").toString(), server.url("/b/").toString())
            ModelDownloads.install(dir.toOkioPath(), listOf(model), flowOf(false))
            val pack = ModelDownloads.automix

            ModelDownloads.download(pack)
            withTimeout(10_000) { pack.status.first { it == ModelDownloads.State.Failed } }
            pack.job?.join()
            assertNull(ModelDownloads.path(model))
            assertFalse(File(dir, "fake.onnx").exists())

            ModelDownloads.download(pack)
            withTimeout(10_000) { pack.status.first { it == ModelDownloads.State.Ready } }
            assertEquals(body, File(ModelDownloads.path(model)!!).readText())

            // Deterministically cover the interval between publishing Ready and job completion.
            pack.job?.join()
            val finishing = Job()
            pack.job = finishing
            try {
                ModelDownloads.delete(pack)
            } finally {
                finishing.complete()
            }
            assertEquals(ModelDownloads.State.Missing, pack.status.value)
            assertNull(ModelDownloads.path(model))
        }
    }
}
