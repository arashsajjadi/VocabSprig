package com.arashsajjadi.vocabsprig.speech

import kotlinx.coroutines.runBlocking
import org.apache.commons.compress.archivers.tar.TarArchiveEntry
import org.apache.commons.compress.archivers.tar.TarArchiveOutputStream
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorOutputStream
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.File
import java.security.MessageDigest

class SpeechPacksTest {
    @get:Rule val folder = TemporaryFolder()

    private fun sha(bytes: ByteArray) = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    private fun archive(vararg entries: Pair<String, String>): ByteArray {
        val out = ByteArrayOutputStream()
        TarArchiveOutputStream(BZip2CompressorOutputStream(out)).use { tar ->
            entries.forEach { (name, content) ->
                val bytes = content.toByteArray()
                tar.putArchiveEntry(TarArchiveEntry(name).apply { size = bytes.size.toLong() })
                tar.write(bytes)
                tar.closeArchiveEntry()
            }
        }
        return out.toByteArray()
    }

    private val voice = archive("v/model.onnx" to "weights", "v/tokens.txt" to "a 1", "v/extra/espeak" to "unused",
        "../evil" to "no", "v/../../evil" to "no")
    private val lexicon = "the || ð ə\n".toByteArray()

    private fun catalog() = SpeechCatalog(
        """
        {"version": 1, "runtime": "test", "packs": [{
          "id": "voice-test", "kind": "VOICE", "engine": "vits", "name": "Test", "summary": "", "licence": "x",
          "installedBytes": 100,
          "files": [
            {"name": "voice.tar.bz2", "bytes": ${voice.size}, "sha256": "${sha(voice)}", "source": "x",
             "extract": ["model.onnx", "tokens.txt"]},
            {"name": "lexicon.txt", "bytes": ${lexicon.size}, "sha256": "${sha(lexicon)}", "source": "x"}
          ],
          "parts": {"model": "model.onnx", "tokens": "tokens.txt", "lexicon": "lexicon.txt"}
        }]}
        """,
    )

    private fun store(catalog: SpeechCatalog = catalog()) = SpeechPackStore(File(folder.root, "speech"), catalog, freeBytes = { 1L shl 40 })

    private fun SpeechPackStore.add(bytes: ByteArray) = runBlocking { install(bytes.inputStream(), bytes.size.toLong()) }

    @Test
    fun aPackIsReadyOnlyWhenEveryFileIsInstalled() {
        val store = store()
        val pack = store.catalog.packs.single()

        val first = store.add(voice) as PackInstall.Accepted
        assertEquals(listOf("lexicon.txt"), first.waiting.getValue(pack))
        assertNull(store.installed(pack))

        val second = store.add(lexicon) as PackInstall.Accepted
        assertEquals(listOf(pack), second.completed)
        val installed = store.installed(pack)!!
        assertEquals("weights", installed.file("model").readText())
        assertArrayEquals(lexicon, installed.file("lexicon").readBytes())
    }

    @Test
    fun onlyListedEntriesAreExtracted() {
        val store = store()
        store.add(voice)
        val extracted = File(folder.root, "speech").walk().filter { it.isFile }.map { it.name }.toSet()
        assertTrue("model.onnx" in extracted)
        assertFalse("espeak" in extracted)
        assertFalse(folder.root.walk().any { it.name == "evil" })
    }

    @Test
    fun aChangedOrUnknownFileIsRefused() {
        val store = store()
        val altered = voice.copyOf().also { it[it.size - 1] = (it.last() + 1).toByte() }
        assertEquals(PackInstall.UnknownFile, store.add(altered))
        assertEquals(PackInstall.UnknownFile, store.add("something else".toByteArray()))
        assertFalse(File(folder.root, "speech/incoming.part").exists())
    }

    @Test
    fun removingAPackDeletesItsFiles() {
        val store = store()
        store.add(voice)
        store.add(lexicon)
        store.remove(store.catalog.packs.single())
        assertEquals(emptyList<InstalledPack>(), store.installed())
        assertTrue(File(folder.root, "speech/shared").listFiles().orEmpty().isEmpty())
    }

    @Test
    fun theVoiceLexiconIsCopiedOnceAndReplacedWhenItChanges() {
        val directory = File(folder.root, "speech")
        val first = SherpaEngines.lexicon("a || ɐ\n".toByteArray(), directory)
        assertEquals("a || ɐ\n", first.readText())
        first.setLastModified(1_000)
        assertEquals(first, SherpaEngines.lexicon("a || ɐ\n".toByteArray(), directory))
        assertEquals(1_000, first.lastModified())

        val newer = SherpaEngines.lexicon("a || ə\n".toByteArray(), directory)
        assertFalse(first.exists())
        assertEquals("a || ə\n", newer.readText())
    }

    @Test
    fun theShippedCatalogueIsReadable() {
        val catalog = SpeechCatalog(File("src/main/assets/speech/packs.json").readText())
        assertNotNull(catalog.pack("voice-kristin"))
        catalog.packs.forEach { pack ->
            pack.files.forEach { assertEquals(64, it.sha256.length) }
            val names = pack.files.flatMap { it.extract.ifEmpty { listOf(it.name) } }
            pack.parts.values.forEach { assertTrue("$it in ${pack.id}", it in names) }
            assertTrue(pack.kind == PackKind.RECOGNISER || pack.speakers.isNotEmpty())
        }
    }

    @Test
    fun partialFilesLeftByAClosedAppAreRemoved() {
        val directory = File(folder.root, "speech")
        File(directory, "voice-test.part").apply { mkdirs() }.resolve("model.onnx").writeText("half")
        File(directory, "incoming.part").writeText("half")
        store()
        assertTrue(directory.list().orEmpty().isEmpty())
    }
}
