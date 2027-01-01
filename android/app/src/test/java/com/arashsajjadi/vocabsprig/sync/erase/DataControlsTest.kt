package com.arashsajjadi.vocabsprig.sync.erase

import android.app.Application
import android.content.pm.ApplicationInfo
import androidx.test.core.app.ApplicationProvider
import com.arashsajjadi.vocabsprig.R
import com.arashsajjadi.vocabsprig.data.learner.ConversationEntity
import com.arashsajjadi.vocabsprig.data.learner.FlagEntity
import com.arashsajjadi.vocabsprig.data.learner.Join
import com.arashsajjadi.vocabsprig.data.learner.MessageEntity
import com.arashsajjadi.vocabsprig.data.learner.merge
import com.arashsajjadi.vocabsprig.learning.MembershipAdded
import com.arashsajjadi.vocabsprig.learning.PersonalEntrySaved
import com.arashsajjadi.vocabsprig.sync.TestDevice
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.xmlpull.v1.XmlPullParser

@RunWith(RobolectricTestRunner::class)
class DataControlsTest {
    private val device = TestDevice("phone", onDisk = true)
    private var outsideWiped = false
    private var appCleared = false
    private val controls = DataControls(
        device.db, device.store, { outsideWiped = true }, { device.backups.discardSafetyCopy() },
    ) { appCleared = true; true }

    @After
    fun close() = device.close()

    private suspend fun seed() {
        device.store.introduce("s1", 1)
        val learner = device.db.dao().learner()!!.id
        device.store.merge(
            listOf(
                PersonalEntrySaved(1, "p1", learner, "lists", 1, device.clock.now, "UTC", 0, "mine", "secretword"),
                MembershipAdded(1, "m1", learner, "lists", 2, device.clock.now, "UTC", 0, "c1", "Road words", "mine", 1),
            ),
            join = { Join.Same },
        )
        device.db.dao().saveConversation(ConversationEntity("chat", null, "Tutor", 1, 2))
        device.db.dao().saveMessage(MessageEntity("m1", "chat", "tutor", "reply", 1, null, null, true, false))
        device.db.dao().insertFlag(FlagEntity("f1", "ai_response", "m1", 1, "other", "a note", 1))
    }

    /** Learner data stays on the device: no cloud backup and nothing in device-to-device transfer. */
    @Test
    fun androidNeverBacksUpOrTransfersTheData() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        assertEquals(0, app.applicationInfo.flags and ApplicationInfo.FLAG_ALLOW_BACKUP)
        val rules = app.resources.getXml(R.xml.data_extraction_rules)
        var section = ""
        val excluded = mutableMapOf<String, MutableSet<String>>()
        var event = rules.next()
        while (event != XmlPullParser.END_DOCUMENT) {
            if (event == XmlPullParser.START_TAG) {
                if (rules.name == "exclude") {
                    excluded.getOrPut(section) { mutableSetOf() } += rules.getAttributeValue(null, "domain")
                } else if (rules.name != "data-extraction-rules") {
                    section = rules.name
                }
            }
            event = rules.next()
        }
        val everything = setOf("root", "file", "database", "sharedpref", "external")
        assertEquals(mapOf("cloud-backup" to everything, "device-transfer" to everything), excluded)
    }

    @Test
    fun selectiveDeletionRemovesOnlyWhatWasChosen() = runBlocking {
        seed()
        assertEquals(listOf(WordList("c1", "Road words", 1)), controls.wordLists())
        assertEquals(listOf(OwnWord("mine", "secretword")), controls.ownWords())

        controls.deleteWordList("c1")
        assertTrue(controls.wordLists().isEmpty())
        assertEquals(1, controls.ownWords().size)

        controls.deleteOwnWords(listOf("mine"))
        assertTrue(controls.ownWords().isEmpty())
        assertFalse("secretword" in device.db.dao().allEventJson().joinToString())

        controls.deleteConversations(listOf("chat"))
        assertTrue(controls.conversations().isEmpty())
        assertTrue(device.db.dao().messages("chat").isEmpty() && device.db.dao().flags().isEmpty())
        assertEquals("study history stays", 1, device.store.allSenseStates().size)
    }

    @Test
    fun erasingEverythingLeavesNothingBehind() = runBlocking {
        seed()
        controls.eraseEverything()

        val dao = device.db.dao()
        assertNull(dao.learner())
        assertNull(dao.currentDevice())
        assertTrue(dao.allEventJson().isEmpty() && dao.conversations().isEmpty() && dao.allAttempts().isEmpty())
        assertTrue(outsideWiped && appCleared)
    }
}
