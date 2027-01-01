package com.arashsajjadi.vocabsprig.download

import com.arashsajjadi.vocabsprig.download.LocalServer.Reply
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.net.URL
import java.security.MessageDigest

/** A download resumes, follows only accepted addresses, and keeps nothing that is not the expected file. */
class HttpDownloadTest {
    @get:Rule val folder = TemporaryFolder()

    private val data = ByteArray(700_000) { (it * 31).toByte() }
    private val sha = sha256(data)
    private val server = LocalServer(LocalServer.file(data))
    private val port = URL(server.url()).port

    /** As [UrlPolicy.PUBLISHERS], but for the test server. */
    private val download = HttpDownload(UrlPolicy { it.protocol == "http" && it.host == "127.0.0.1" && it.port == port })

    @After
    fun stop() = server.close()

    private fun part() = File(folder.root, "file.part")

    private fun fetch(part: File = part(), url: String = server.url(), progress: (Long) -> Unit = {}) =
        runBlocking { download.fetch(url, data.size.toLong(), sha, part, progress) }

    private inline fun <reified T : DownloadFailure> failing(block: () -> Unit): T {
        try {
            block()
        } catch (failure: DownloadFailure) {
            assertTrue("$failure", failure is T)
            return failure as T
        }
        fail("expected ${T::class.simpleName}")
        throw AssertionError()
    }

    @Test
    fun aWholeFileIsFetchedAndVerified() {
        var last = 0L
        fetch { last = it }
        assertArrayEquals(data, part().readBytes())
        assertEquals(data.size.toLong(), last)
        assertNull(server.requests.single().headers["range"])
        assertEquals("VocabSprig", server.requests.single().headers["user-agent"])
    }

    @Test
    fun anInterruptedFileContinuesFromTheBytesKept() {
        part().writeBytes(data.copyOf(300_000))
        var first = -1L
        fetch { if (first < 0) first = it }
        assertArrayEquals(data, part().readBytes())
        assertEquals("bytes=300000-", server.requests.single().headers["range"])
        assertEquals(300_000L, first)
    }

    @Test
    fun aServerThatIgnoresTheRangeStartsAgain() {
        server.handler = { Reply(200, data) }
        part().writeBytes(ByteArray(1_000))
        fetch()
        assertArrayEquals(data, part().readBytes())
    }

    @Test
    fun aConnectionCutShortKeepsWhatArrivedAndResumes() {
        server.handler = { Reply(200, data.copyOf(200_000), length = data.size) }
        failing<DownloadFailure.Network> { fetch() }
        val kept = part().length()
        assertTrue("$kept", kept in 1 until data.size)
        server.handler = LocalServer.file(data)
        fetch()
        assertArrayEquals(data, part().readBytes())
        assertEquals("bytes=$kept-", server.requests.last().headers["range"])
    }

    @Test
    fun aDifferentFileIsDeleted() {
        server.handler = { Reply(200, data.copyOf().also { it[10] = 1 }) }
        failing<DownloadFailure.Corrupt> { fetch() }
        assertFalse(part().exists())
        server.handler = { Reply(200, data + 1) }
        failing<DownloadFailure.Corrupt> { fetch() }
        assertFalse(part().exists())
    }

    @Test
    fun redirectsAreFollowedOnlyToAcceptedAddresses() {
        server.handler = { request ->
            if (request.path == "/start") Reply(302, headers = mapOf("Location" to "/file")) else Reply(200, data)
        }
        fetch(url = server.url("/start"))
        assertEquals(listOf("/start", "/file"), server.requests.map { it.path })

        server.requests.clear()
        part().delete()
        server.handler = { Reply(302, headers = mapOf("Location" to "http://localhost:$port/file")) }
        failing<DownloadFailure.Unavailable> { fetch() }
        assertEquals(1, server.requests.size)
        assertFalse(part().exists())
    }

    @Test
    fun theServersAnswerDecidesWhetherToTryAgain() {
        server.handler = { Reply(404) }
        failing<DownloadFailure.Unavailable> { fetch() }
        server.handler = { Reply(503) }
        failing<DownloadFailure.Network> { fetch() }
    }

    @Test
    fun onlyHttpsPublisherAddressesAreAccepted() {
        val allowed = listOf(
            "https://huggingface.co/litert-community/x/resolve/main/x.litertlm",
            "https://us.aws.cdn.hf.co/x", "https://cas-bridge.xethub.hf.co/x",
            "https://github.com/k2-fsa/sherpa-onnx/releases/download/a/b.tar.bz2",
            "https://release-assets.githubusercontent.com/x", "https://objects.githubusercontent.com/x",
        )
        val refused = listOf(
            "http://huggingface.co/x", "https://evilhuggingface.co/x", "https://huggingface.co.example.org/x",
            "https://raw.githubusercontent.com/x", "https://gist.github.com/x", "https://user@github.com/x",
            "https://github.com:8443/x", "https://example.org/x",
        )
        allowed.forEach { assertTrue(it, UrlPolicy.PUBLISHERS.allows(URL(it))) }
        refused.forEach { assertFalse(it, UrlPolicy.PUBLISHERS.allows(URL(it))) }
    }

    companion object {
        fun sha256(bytes: ByteArray) =
            MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
    }
}
