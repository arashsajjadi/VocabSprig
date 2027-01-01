package com.arashsajjadi.vocabsprig.tutor

import com.arashsajjadi.vocabsprig.download.DownloadProblem
import com.arashsajjadi.vocabsprig.download.TransferState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Three choices, one recommendation, and only what this phone can take. */
class TiersTest {
    private val specs = FakeModelFiles.tiers.models.map {
        it.copy(minimumRamMb = mapOf("light" to 5200, "balanced" to 7000, "high" to 10500).getValue(it.id))
    }

    private val none = ModelFacts(
        installed = false, inUse = false, passed = false, failed = false, checking = false, transfer = null,
        done = 0, needed = 100,
    )

    private fun rows(memory: Long, free: Long = 1_000, low: Boolean = false, facts: (String) -> ModelFacts = { none }) =
        tierRows(specs, PhoneFacts(true, memory, low), free) { facts(it.id) }

    private fun List<TierRow>.states() = map { it.tier to it.state }

    private fun List<TierRow>.recommendedTier() = singleOrNull { it.recommended }?.tier

    @Test
    fun aCapablePhoneIsOfferedLightAndBalancedWithBalancedRecommended() {
        val rows = rows(memory = 11_500)
        assertEquals(listOf(Tier.LIGHT, Tier.BALANCED, Tier.HIGH_ACCURACY), rows.map { it.tier })
        assertEquals(TierState.NotDownloaded, rows[1].state)
        // Not tried on a physical phone, so it isn't offered, however much memory there is.
        assertEquals(TierState.Unsupported(installed = false, Unfit.NotReleased), rows[2].state)
        assertEquals(Tier.BALANCED, rows.recommendedTier())
    }

    @Test
    fun aSmallerPhoneIsRecommendedLightAndAVerySmallOneNothing() {
        assertEquals(Tier.LIGHT, rows(memory = 5_600).recommendedTier())
        assertEquals(null, rows(memory = 3_800).recommendedTier())
        assertEquals(null, rows(memory = 11_500, low = true).recommendedTier())
        assertEquals(null, tierRows(specs, PhoneFacts(false, 11_500, false), 1_000) { none }.recommendedTier())
    }

    @Test
    fun aPhoneThatNoSizeFitsIsNotInvitedToSetOneUp() {
        assertTrue(offersAny(specs, PhoneFacts(true, 5_600, false)))
        assertFalse(offersAny(specs, PhoneFacts(true, 3_800, false)))
        assertFalse(offersAny(specs, PhoneFacts(true, 11_500, true)))
        assertFalse(offersAny(specs, PhoneFacts(false, 11_500, false)))
    }

    @Test
    fun eachUnavailableChoiceSaysItsOwnReason() {
        val none = tierRows(specs, PhoneFacts(false, 11_500, false), 1_000) { none }
        assertEquals(List(3) { TierState.Unsupported(false, Unfit.Processor) }, none.map { it.state })
        assertEquals(TierState.Unsupported(false, Unfit.LowMemoryDevice), rows(memory = 11_500, low = true)[0].state)
        assertEquals(TierState.Unsupported(false, Unfit.Memory(7_000, 5_600)), rows(memory = 5_600)[1].state)
    }

    @Test
    fun missingRoomIsSaidSeparatelyFromAnUnsupportedPhone() {
        val rows = rows(memory = 7_500, free = 99)
        assertEquals(TierState.NoSpace(100), rows[0].state)
        assertEquals(TierState.NoSpace(100), rows[1].state)
        // Memory is the reason, not a test nobody ran.
        assertEquals(TierState.Unsupported(installed = false, Unfit.Memory(10_500, 7_500)), rows[2].state)
        assertEquals(null, rows.recommendedTier())
    }

    @Test
    fun filesAndChecksDecideEachRowsState() {
        val rows = rows(memory = 11_500) { id ->
            when (id) {
                "light" -> none.copy(installed = true, passed = true, inUse = true)
                "balanced" -> none.copy(installed = true, failed = true)
                else -> none.copy(installed = true, passed = true)
            }
        }
        assertEquals(
            listOf(Tier.LIGHT to TierState.InUse, Tier.BALANCED to TierState.CheckFailed, Tier.HIGH_ACCURACY to TierState.Ready),
            rows.states(),
        )
        // A model that failed here is no longer recommended; the next one is.
        assertEquals(Tier.LIGHT, rows.recommendedTier())
    }

    @Test
    fun transfersShowTheirProgressAndProblems() {
        val rows = rows(memory = 11_500) { id ->
            when (id) {
                "light" -> none.copy(transfer = TransferState.Running(40), done = 30)
                "balanced" -> none.copy(transfer = TransferState.Failed(DownloadProblem.NETWORK), done = 10)
                else -> none
            }
        }
        assertEquals(TierState.Downloading(40), rows[0].state)
        assertEquals(TierState.Failed(DownloadProblem.NETWORK, 10), rows[1].state)
        assertEquals(TierState.Partial(5), rows(memory = 11_500) { none.copy(done = 5) }[0].state)
        assertEquals(TierState.Waiting(5), rows(memory = 11_500) { none.copy(done = 5, transfer = TransferState.Waiting()) }[0].state)
    }
}
