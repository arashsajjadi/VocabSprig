package com.arashsajjadi.vocabsprig.ui.learn

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.material3.AssistChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.arashsajjadi.vocabsprig.AppGraph
import com.arashsajjadi.vocabsprig.data.content.CollectionEntity
import com.arashsajjadi.vocabsprig.data.content.TopicEntity
import com.arashsajjadi.vocabsprig.learning.CUSTOM_PROFILE
import com.arashsajjadi.vocabsprig.learning.Practice
import com.arashsajjadi.vocabsprig.learning.Skill
import com.arashsajjadi.vocabsprig.learning.TaskTag
import com.arashsajjadi.vocabsprig.reports.ReportText
import com.arashsajjadi.vocabsprig.session.LessonPreview
import com.arashsajjadi.vocabsprig.session.SessionRequest
import com.arashsajjadi.vocabsprig.speech.PackKind
import com.arashsajjadi.vocabsprig.speech.VoiceStatus
import com.arashsajjadi.vocabsprig.ui.common.LoadingState
import com.arashsajjadi.vocabsprig.ui.common.NavRow
import com.arashsajjadi.vocabsprig.ui.common.Panel
import com.arashsajjadi.vocabsprig.ui.common.PrimaryButton
import com.arashsajjadi.vocabsprig.ui.common.ScreenColumn
import com.arashsajjadi.vocabsprig.ui.common.Secondary
import com.arashsajjadi.vocabsprig.ui.common.SecondaryButton
import com.arashsajjadi.vocabsprig.ui.common.SectionTitle
import com.arashsajjadi.vocabsprig.ui.common.loadOnResume
import com.arashsajjadi.vocabsprig.ui.common.rememberSpeak
import com.arashsajjadi.vocabsprig.ui.speech.SpeechOffer
import com.arashsajjadi.vocabsprig.ui.theme.Spacing
import com.arashsajjadi.vocabsprig.ui.today.lessonFacts
import com.arashsajjadi.vocabsprig.ui.today.todayData

private data class OpenSession(val id: String, val title: String)

/** Exam practice written for a profile, or for a custom goal's kinds of task, grouped by skill. */
private data class ExamPractice(val title: String, val bySkill: List<Pair<TaskTag, List<Pair<Practice, String>>>>)

private data class LearnData(
    val topics: List<TopicEntity>,
    val exam: ExamPractice?,
    val collections: List<CollectionEntity>,
    val open: OpenSession?,
    val next: LessonPreview?,
    val dayDone: Boolean,
    val due: Int,
    val difficult: Int,
    val learned: Boolean,
)

/** Skills that can be practised on their own; speaking is pronunciation practice. */
private val SKILLS = listOf(
    Skill.LISTENING to "Listening",
    Skill.SPELLING to "Spelling",
    Skill.USAGE to "Usage",
    Skill.COLLOCATION to "Word partners",
    Skill.WORD_FORMATION to "Word forms",
)

private val SPOKEN_SKILLS = setOf(Skill.LISTENING, Skill.SPELLING)

/** U09: the current lesson first, then review and practice, the goal's tasks, and other ways in. */
@Composable
fun LearnScreen(
    graph: AppGraph,
    onStartLesson: (collectionId: String?, theme: String?) -> Unit,
    onReview: () -> Unit,
    onPractise: (Practice) -> Unit,
    onContinue: (sessionId: String) -> Unit,
    onPlacement: () -> Unit,
    onSentences: () -> Unit,
    onPronunciation: () -> Unit,
) {
    val data by loadOnResume { load(graph) }
    val voice by graph.speaker.status.collectAsStateWithLifecycle()
    val spoken = rememberSpeak(graph) != null
    val learn = data ?: return LoadingState()
    // One lesson or practice session at a time; the screens below need none.
    val free = learn.open == null
    var openSkill by rememberSaveable { mutableStateOf<String?>(null) }

    ScreenColumn {
        val open = learn.open
        if (open != null) {
            Panel {
                Text("Your lesson is waiting", style = MaterialTheme.typography.titleMedium)
                Secondary(open.title)
            }
            PrimaryButton("Resume", onClick = { onContinue(open.id) })
        } else {
            DailyLesson(learn.next, learn.dayDone) { onStartLesson(null, null) }
        }

        SectionTitle("Practise")
        if (free && learn.due > 0) {
            NavRow("Smart review", onReview, detail = ReportText.count(learn.due, "word") + " due")
        }
        if (free && learn.difficult > 0) {
            NavRow(
                "Difficult words", { onPractise(Practice.Difficult) },
                detail = ReportText.count(learn.difficult, "word") + " you often miss",
            )
        }
        NavRow("Sentence practice", onSentences, detail = "Write a sentence with a word and check it.")
        if (free && learn.learned) {
            NavRow("Build sentences", { onPractise(Practice.BuildSentences) }, detail = "Put the words in order.")
        }
        NavRow("Pronunciation practice", onPronunciation, detail = "Listen, say it and compare.")

        if (free && learn.learned) {
            Text("One skill", style = MaterialTheme.typography.titleSmall)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                SKILLS.filter { spoken || it.first !in SPOKEN_SKILLS }.forEach { (skill, title) ->
                    AssistChip(onClick = { onPractise(Practice.OneSkill(skill)) }, label = { Text(title) })
                }
            }
            if (!spoken && voice != VoiceStatus.STARTING) SpeechOffer(graph, PackKind.VOICE)
            Secondary("Extra practice never moves a review date.")
        }

        // Offered even with a paused lesson; the next screen says what happens to it.
        NavRow("Find my starting point", onPlacement, detail = "A short check. Changes where new words start.")
        if (!free) return@ScreenColumn

        learn.exam?.let { exam ->
            SectionTitle("${exam.title} tasks")
            exam.bySkill.forEach { (skill, tasks) ->
                // A skill with one activity starts it; one with several shows them first.
                if (tasks.size == 1) {
                    val (practice, title) = tasks.single()
                    NavRow(skill.title, { onPractise(practice) }, detail = title)
                    return@forEach
                }
                val expanded = openSkill == skill.id
                NavRow(
                    skill.title,
                    { openSkill = if (expanded) null else skill.id },
                    detail = ReportText.count(tasks.size, "task"),
                    expanded = expanded,
                )
                if (expanded) {
                    tasks.forEach { (practice, title) -> NavRow(title, { onPractise(practice) }) }
                }
            }
            Secondary("Written for VocabSprig, not official test material. Practice does not count towards progress.")
        }

        if (learn.topics.isNotEmpty()) {
            SectionTitle("Learn a topic")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                learn.topics.forEach { topic ->
                    AssistChip(onClick = { onStartLesson(null, topic.id) }, label = { Text(topic.title) })
                }
            }
        }
        if (learn.collections.isNotEmpty()) {
            SectionTitle("Collections")
            learn.collections.forEach { collection ->
                NavRow(collection.title, { onStartLesson(collection.id, null) }, detail = collection.description)
            }
        }
    }
}

@Composable
private fun DailyLesson(next: LessonPreview?, dayDone: Boolean, onStart: () -> Unit) {
    if (next == null) {
        Secondary("Nothing is due, and this goal has no new words left.")
        return
    }
    Panel {
        // The same rule as Today, so the two never disagree about whether anything is left to do.
        Secondary(if (dayDone) "Today's work is done. An extra lesson, if you like:" else "Today's lesson")
        Text(next.title, style = MaterialTheme.typography.titleMedium)
        next.task?.let { Secondary("You will work towards: $it") }
        Secondary(lessonFacts(next))
    }
    if (dayDone) {
        SecondaryButton("Study a little more", onClick = onStart)
    } else {
        PrimaryButton("Start lesson", onClick = onStart)
    }
}

private suspend fun load(graph: AppGraph): LearnData {
    val topicsWithWords = graph.content.database().dao().allSenseTopics().filter { it.isPrimary }.map { it.topicId }.toSet()
    val open = graph.sessions.openSession()
    val states = graph.store.allSenseStates().values
    val goal = graph.store.activeGoal()
    return LearnData(
        exam = goal?.let { examPractice(graph, it.profileId, it.taskTags, it.examName) },
        topics = graph.content.topics().filter { it.id in topicsWithWords },
        collections = graph.content.collections(),
        open = open?.let { OpenSession(it.id, it.title) },
        next = if (open == null) graph.sessions.preview(SessionRequest()) else null,
        dayDone = open == null && todayData(graph).finishedToday,
        due = graph.sessions.reviewsWaiting(),
        difficult = states.count { it.instructedAtMs != null && it.isDifficult },
        learned = states.any { it.instructedAtMs != null },
    )
}

private suspend fun examPractice(graph: AppGraph, profileId: String?, taskTags: List<String>, examName: String?): ExamPractice? {
    if (profileId == CUSTOM_PROFILE) {
        val tags = taskTags.mapNotNull(TaskTag::fromId)
        val items = if (tags.isEmpty()) emptyMap() else graph.content.taggedItems(tags)
        val rows = tags.filter { items[it].orEmpty().isNotEmpty() }
            .map { it to listOf((Practice.Tagged(it) as Practice) to "${it.title} practice") }
        return ExamPractice(examName?.ifBlank { null } ?: "Your goal", rows).takeIf { rows.isNotEmpty() }
    }
    val profile = profileId?.let { graph.content.profile(it) } ?: return null
    val rows = graph.content.examTasksBySkill(profile.id).map { (skill, tasks) ->
        skill to tasks.map { (Practice.ExamTask(profile.id, it) as Practice) to it }
    }
    return ExamPractice(profile.title, rows).takeIf { rows.isNotEmpty() }
}
