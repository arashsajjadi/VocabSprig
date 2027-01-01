package com.arashsajjadi.vocabsprig.learning

import java.time.LocalDateTime
import java.time.ZoneId

/** Small builder for deterministic event histories in tests. */
class History(
    private val origin: String = "origin-a",
    private val zone: String = "America/Regina",
    private val learner: String = "learner-1",
) {
    private var seq = 0L
    val events = mutableListOf<LearningEvent>()

    fun at(day: Int, hour: Int = 10, minute: Int = 0): Long =
        LocalDateTime.of(2026, 3, 1, hour, minute).plusDays((day - 1).toLong())
            .atZone(ZoneId.of(zone)).toInstant().toEpochMilli()

    private fun nextId(): Pair<String, Long> {
        seq += 1
        return "$origin-$seq" to seq
    }

    fun introduce(sense: String, time: Long): SenseIntroduced {
        val (id, s) = nextId()
        return SenseIntroduced(1, id, learner, origin, s, time, zone, -360, sense).also { events += it }
    }

    fun expose(sense: String, time: Long): SenseExposed {
        val (id, s) = nextId()
        return SenseExposed(1, id, learner, origin, s, time, zone, -360, sense).also { events += it }
    }

    fun claim(sense: String, time: Long): KnowledgeClaimed {
        val (id, s) = nextId()
        return KnowledgeClaimed(1, id, learner, origin, s, time, zone, -360, sense).also { events += it }
    }

    fun answer(
        sense: String,
        time: Long,
        correct: Boolean = true,
        channel: Channel? = Channel.PRODUCTIVE,
        purpose: Purpose = Purpose.SCHEDULED_REVIEW,
        stem: String? = null,
        hint: Boolean = false,
        attempt: Int = 1,
        opportunity: String? = null,
        rating: Rating? = if (correct) Rating.Good else Rating.Again,
        question: String = "q-$sense",
        config: String = SchedulerConfig.BASE,
        result: AnswerResult = if (correct) AnswerResult.CORRECT else AnswerResult.INCORRECT,
        skill: Skill? = null,
        answeredAt: Long? = null,
        cued: Boolean = false,
    ): AnswerRecorded {
        val (id, s) = nextId()
        return AnswerRecorded(
            eventId = id, learnerId = learner, originId = origin, originSeq = s, occurredAtUtcMs = time,
            studyZone = zone, offsetMinutes = -360, senseId = sense, questionId = question,
            opportunityId = opportunity, attemptIndex = attempt, channel = channel, exercise = "E03",
            purpose = purpose, hintUsed = hint, independent = !hint, result = result, rating = rating,
            schedulerConfig = config, stemId = stem ?: "stem-$id", skill = skill, answeredAtUtcMs = answeredAt,
            cued = true.takeIf { cued },
        ).also { events += it }
    }

    fun invalidate(question: String, time: Long): ItemInvalidated {
        val (id, s) = nextId()
        return ItemInvalidated(1, id, learner, origin, s, time, zone, -360, question, 1, "bad key")
            .also { events += it }
    }

    fun project(): Projection = Projector.project(events)
}
