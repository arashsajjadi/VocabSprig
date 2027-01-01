package com.arashsajjadi.vocabsprig.download

import com.arashsajjadi.vocabsprig.tutor.FakeModelFiles
import com.arashsajjadi.vocabsprig.tutor.ModelStore
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.net.URL

/** A model download: staged, verified, moved into place, and refused when the phone has no room. */
class DownloadJobTest {
    @get:Rule val folder = TemporaryFolder()

    private val server = LocalServer(LocalServer.file(FakeModelFiles.bytes))
    private val spec = FakeModelFiles.catalog.models.single()
    private val http = HttpDownload(UrlPolicy { it.host == "127.0.0.1" && it.port == URL(server.url()).port })
    private val models by lazy { ModelStore(File(folder.root, "models"), FakeModelFiles.catalog) { Long.MAX_VALUE / 2 } }

    @After
    fun stop() = server.close()

    private fun download() = Download(
        id = "model:fake", name = "test", files = listOf(RemoteFile(server.url(), spec.bytes, spec.sha256)),
        extraBytes = 100,
        present = { models.installed(spec) != null },
        adopt = { _, file -> models.adopt(file, spec, spec.sha256) },
    )

    private fun job(free: Long = 1L shl 30) = DownloadJob(File(folder.root, "downloads"), http) { free }

    @Test
    fun theVerifiedFileIsMovedIntoPlaceAndStagingCleared() {
        val job = job()
        val download = download()
        var last = 0L
        runBlocking { job.run(download) { last = it } }
        assertEquals(listOf("fake"), models.installed().map { it.spec.id })
        assertEquals(spec.bytes, last)
        assertEquals(spec.bytes, job.done(download))
        assertTrue(File(folder.root, "downloads").list().orEmpty().isEmpty())
        // A second run has nothing to fetch.
        server.requests.clear()
        runBlocking { job.run(download) {} }
        assertTrue(server.requests.isEmpty())
    }

    @Test
    fun withoutRoomNothingIsFetched() {
        val job = job(free = spec.bytes)
        try {
            runBlocking { job.run(download()) {} }
            fail("expected no space")
        } catch (noSpace: DownloadFailure.NoSpace) {
            assertEquals(spec.bytes + 100, noSpace.needed)
        }
        assertTrue(server.requests.isEmpty())
    }

    @Test
    fun aWriteThatFailsOnAFullPhoneIsReportedAsNoRoom() {
        val staging = File(folder.root, "downloads").apply { mkdirs() }
        var checks = 0
        val job = DownloadJob(staging, http) { if (checks++ == 0) 1L shl 30 else 0L }
        staging.setWritable(false)
        try {
            runBlocking { job.run(download()) {} }
            fail("expected no space")
        } catch (noSpace: DownloadFailure.NoSpace) {
            assertEquals(spec.bytes + 100, noSpace.needed)
        } finally {
            staging.setWritable(true)
        }
    }

    @Test
    fun aPartlyFetchedFileCountsAndCanBeDiscarded() {
        val job = job()
        val download = download()
        job.part(download.files.single()).apply { parentFile!!.mkdirs() }.writeBytes(FakeModelFiles.bytes.copyOf(5))
        assertEquals(5L, job.done(download))
        assertEquals(spec.bytes - 5 + 100, job.needed(download))
        assertTrue(job.hasPart(download))
        job.discard(download)
        assertEquals(0L, job.done(download))
    }
}
