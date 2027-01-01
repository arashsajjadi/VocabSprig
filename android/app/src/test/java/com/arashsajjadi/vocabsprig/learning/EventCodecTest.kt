package com.arashsajjadi.vocabsprig.learning

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.assertThrows
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

class EventCodecTest {
    /** The committed-review fixture from the data contract. */
    private val fixture = """
        {
          "schema": 1,
          "event_id": "0cba9568-7bcf-4939-abaa-fe92c259d92f",
          "learner_id": "0ffef76e-87cd-40d8-9ef9-c9fc4eb7ee79",
          "origin_id": "0839783a-7a47-4d4e-b1a3-850b66a06644",
          "origin_seq": 1842,
          "type": "review_completed",
          "occurred_at_utc_ms": 1798713000000,
          "study_zone": "America/Regina",
          "offset_minutes": -360,
          "sense_id": "vs.s.000042",
          "sense_revision": 1,
          "question_id": "vs.q.000077",
          "question_revision": 1,
          "opportunity_id": "vs.s.000042.productive.after.e056",
          "attempt_index": 1,
          "channel": "productive",
          "exercise": "E03",
          "purpose": "scheduled_review",
          "hint_used": false,
          "independent": true,
          "active_ms": 4200,
          "result": "correct",
          "rating": "Good",
          "scheduler_config": "rules.fsrs6.1",
          "scoring_version": 1
        }
    """.trimIndent()

    @Test
    fun theContractFixtureDecodesAndRoundTripsCanonically() {
        val event = EventCodec.decode(fixture) as AnswerRecorded
        assertEquals(1842L, event.originSeq)
        assertEquals(Channel.PRODUCTIVE, event.channel)
        assertEquals(Rating.Good, event.rating)
        assertEquals(true, event.countsAsEvidence)
        val encoded = EventCodec.encode(event)
        assertEquals(event, EventCodec.decode(encoded))
        assertEquals("review_completed", EventCodec.typeOf(event))
        assertEquals(EventCodec.digest(event), EventCodec.sha256(EventCodec.encode(EventCodec.decode(encoded))))
    }

    @Test
    fun canonicalFormIgnoresKeyOrder() {
        val reordered = fixture.replace("\"schema\": 1,", "").replace(
            "\"scoring_version\": 1", "\"scoring_version\": 1, \"schema\": 1",
        )
        assertEquals(EventCodec.digest(EventCodec.decode(fixture)), EventCodec.digest(EventCodec.decode(reordered)))
    }

    @Test
    fun aGoalWithoutAPlannedAbsenceIsWrittenAsEarlierVersionsWroteIt() {
        val goal = GoalSpec("g", 0, "celpip-general", GoalMetric.RETAINED, 100, 20, 127, 100)
        assertFalse(EventCodec.json.encodeToString(GoalSpec.serializer(), goal).contains("away"))
        val absent = goal.copy(awayFromDay = 110, awayToDay = 112)
        val text = EventCodec.json.encodeToString(GoalSpec.serializer(), absent)
        assertTrue("away_from_day" in text && "away_to_day" in text)
        assertEquals(absent, EventCodec.json.decodeFromString(GoalSpec.serializer(), text))
    }

    @Test
    fun unknownFieldsAndUnknownTypesAreRejected() {
        assertThrows(Exception::class.java) {
            EventCodec.decode(fixture.replace("\"schema\": 1,", "\"schema\": 1, \"secret_flag\": true,"))
        }
        assertThrows(Exception::class.java) {
            EventCodec.decode(fixture.replace("review_completed", "drop_table"))
        }
    }

    @Test
    fun studyDaysRollOverAtFourAndSurviveDaylightSavingAndLeapDays() {
        val zone = ZoneId.of("America/Toronto")
        fun day(y: Int, m: Int, d: Int, h: Int, min: Int = 0) =
            StudyDay.of(LocalDateTime.of(y, m, d, h, min).atZone(zone).toInstant().toEpochMilli(), zone)

        assertEquals(LocalDate.of(2026, 3, 7).toEpochDay(), day(2026, 3, 8, 3, 59))
        assertEquals(LocalDate.of(2026, 3, 8).toEpochDay(), day(2026, 3, 8, 4))
        // Spring forward happens between these two evenings; they are still one study day apart.
        assertEquals(1, day(2026, 3, 8, 22) - day(2026, 3, 7, 22))
        assertEquals(1, day(2026, 11, 1, 22) - day(2026, 10, 31, 22))
        assertEquals(1, day(2028, 2, 29, 12) - day(2028, 2, 28, 12))
        assertEquals(1, day(2028, 3, 1, 12) - day(2028, 2, 29, 12))
        val start = StudyDay.startMillis(LocalDate.of(2026, 3, 8).toEpochDay(), zone)
        assertEquals(LocalDate.of(2026, 3, 8).toEpochDay(), StudyDay.of(start, zone))
        assertEquals(LocalDate.of(2026, 3, 7).toEpochDay(), StudyDay.of(start - 1, zone))
    }
}
