package com.arashsajjadi.vocabsprig.data.sources

import com.arashsajjadi.vocabsprig.exercises.ExerciseType
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.security.MessageDigest
import java.util.zip.ZipFile

/** The fixtures are written by dataset-builder/tests/make_lexpack_fixtures.py. */
class LexpackValidatorTest {
    private val root = File("../../dataset-builder/tests/fixtures/lexpack")
    private val catalogue = mapOf(
        "vs.s.000001" to CatalogueWord("mitigate", "verb"),
        "vs.s.001341" to CatalogueWord("compost", "verb"),
    )

    private fun expected(): Map<String, Pair<String, FormatPolicy>> {
        val json = Json.parseToJsonElement(File(root, "expected.json").readText()).jsonObject
        return json.mapValues { (_, value) ->
            val spec = value.jsonObject
            var policy = FormatPolicy()
            spec["policy"]?.jsonObject?.forEach { (name, limit) ->
                val number = limit.jsonPrimitive.long
                policy = when (name) {
                    "maxArchiveBytes" -> policy.copy(maxArchiveBytes = number)
                    "maxExpandedBytes" -> policy.copy(maxExpandedBytes = number)
                    "maxMembers" -> policy.copy(maxMembers = number.toInt())
                    "maxRecordBytes" -> policy.copy(maxRecordBytes = number.toInt())
                    else -> error("unknown limit $name")
                }
            }
            spec.getValue("error").jsonPrimitive.content to policy
        }
    }

    @Test
    fun acceptsTheExportedPackageAndCountsWhatCanBePractised() {
        val summary = LexpackValidator(catalogue = catalogue).validate(File(root, "valid/garden.lexpack"))
        assertEquals("Community garden", summary.manifest.title)
        assertEquals(10, summary.entries)
        assertEquals(summary.manifest.exercises, summary.exercises)
        assertEquals(10, summary.practisableSenses.size)
        assertEquals(10, summary.collections.single().items.size)
        assertFalse("a checksum does not make a package official", summary.official)

        val minimal = LexpackValidator().validate(File(root, "valid/minimal.lexpack"))
        assertEquals(setOf("fx.trellis"), minimal.practisableSenses)
        assertTrue(minimal.linkedSenses.isEmpty())
    }

    @Test
    fun linksCatalogueWordsInsteadOfCopyingThem() {
        val summary = LexpackValidator(catalogue = catalogue).validate(File(root, "update/linked.lexpack"))
        assertEquals(setOf("vs.s.001341"), summary.linkedSenses)
        assertFalse("vs.s.001341" in summary.practisableSenses)
    }

    @Test
    fun marksOnlyBundledManifestsAsOfficial() {
        val file = File(root, "valid/minimal.lexpack")
        val manifest = ZipFile(file).use { zip -> zip.getInputStream(zip.getEntry("manifest.json")).readBytes() }
        val sha = MessageDigest.getInstance("SHA-256").digest(manifest).joinToString("") { "%02x".format(it) }
        val trust = TrustList.parse(
            """{"schema":1,"packs":[{"package_id":"c0a4c5e2-9d1f-4a37-8b21-6f0e2d9a7b15","revision":"1","manifest_sha256":"$sha"}]}""",
        )
        assertTrue(LexpackValidator(trust = trust).validate(file).official)
        assertFalse(LexpackValidator(trust = trust).validate(File(root, "update/next_revision.lexpack")).official)
    }

    @Test
    fun refusesEveryInvalidFixtureForItsOwnReason() {
        val cases = expected()
        assertEquals(cases.keys, File(root, "invalid").list()!!.map { "invalid/$it" }.toSet())
        for ((path, spec) in cases) {
            val (code, policy) = spec
            val rejected = assertThrows(path, PackRejected::class.java) {
                LexpackValidator(policy, catalogue).validate(File(root, path))
            }
            assertEquals("$path: ${rejected.message}", code, rejected.error.code)
        }
    }

    @Test
    fun hasAFixtureForEveryReasonAPackageCanBeRefused() {
        val atInstallTime = setOf(PackError.REVISION_CONFLICT, PackError.NO_SPACE)
        val covered = expected().values.map { it.first }.toSet()
        val missing = PackError.entries.filter { it !in atInstallTime && it.code !in covered }
        assertEquals(emptyList<PackError>(), missing)
    }

    @Test
    fun parsesEveryExerciseTheExporterWrites() {
        val types = mutableSetOf<ExerciseType>()
        LexpackArchive.open(File(root, "valid/garden.lexpack"), FormatPolicy()).use { archive ->
            archive.lines(LexpackArchive.EXERCISES).use { lines ->
                while (true) {
                    val line = lines.next() ?: break
                    types += PackRecords.exercise(LexpackArchive.parse(line, "exercises.jsonl", lines.number)).type
                }
            }
        }
        assertTrue(types.containsAll(listOf(ExerciseType.MEANING_IN_CONTEXT, ExerciseType.SENTENCE_BUILDING, ExerciseType.DELAYED_RECALL)))
    }
}
