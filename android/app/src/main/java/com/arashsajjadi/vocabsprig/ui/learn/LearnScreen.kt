package com.arashsajjadi.vocabsprig.ui.learn

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.material3.AssistChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.arashsajjadi.vocabsprig.AppGraph
import com.arashsajjadi.vocabsprig.data.content.CollectionEntity
import com.arashsajjadi.vocabsprig.data.content.TopicEntity
import com.arashsajjadi.vocabsprig.learning.CUSTOM_PROFILE
import com.arashsajjadi.vocabsprig.learning.Practice
import com.arashsajjadi.vocabsprig.learning.Skill
import com.arashsajjadi.vocabsprig.learning.StudyDay
import com.arashsajjadi.vocabsprig.learning.TaskTag
import com.arashsajjadi.vocabsprig.session.LessonPreview
import com.arashsajjadi.vocabsprig.session.SessionRequest
import com.arashsajjadi.vocabsprig.speech.VoiceStatus
import com.arashsajjadi.vocabsprig.ui.common.LoadingState
import com.arashsajjadi.vocabsprig.ui.common.NavRow
import com.arashsajjadi.vocabsprig.ui.common.Panel
import com.arashsajjadi.vocabsprig.ui.common.PrimaryButton
import com.arashsajjadi.vocabsprig.ui.common.ScreenColumn
import com.arashsajjadi.vocabsprig.ui.common.Secondary
import com.arashsajjadi.vocabsprig.ui.common.SectionTitle
import com.arashsajjadi.vocabsprig.ui.common.loadOnResume
import com.arashsajjadi.vocabsprig.ui.common.rememberSpeak
import com.arashsajjadi.vocabsprig.ui.theme.Spacing
import com.arashsajjadi.vocabsprig.ui.today.lessonFacts
import com.arashsajjadi.vocabsprig.ui.today.plural

private data class OpenSession(val id: String, val title: String)

private data class ExamPractice(val profileId: String, val title: String, val tasks: Map<String, Int>)

private data class CustomPractice(val title: String, val tags: List<Pair<TaskTag, Int>>)

private data class LearnData(
    val topics: List<TopicEntity>,
    val exam: ExamPractice?,
    val custom: CustomPractice?,
    val collections: List<CollectionEntity>,
    val open: OpenSession?,
    val next: LessonPreview?,
    val due: Int,
    val difficult: Int,
    val learned: Boolean,
)

private val SKILLS = listOf(
    Skill.LISTENING to "Listening",
    Skill.SPELLING to "Spelling",
    Skill.USAGE to "Usage",
    Skill.COLLOCATION to "Collocations",
    Skill.WORD_FORMATION to "Word forms",
    Skill.PRONUNCIATION to "Speaking",
)

private val SPOKEN_SKILLS = setOf(Skill.LISTENING, Skill.SPELLING)

/** U09: the current lesson first, then review, targeted practice, assessment and other ways in. */
@Composable
fun LearnScreen(
    graph: AppGraph,
    onStartLesson: (collectionId: String?, theme: String?) -> Unit,
    onReview: () -> Unit,
    onPractise: (Practice) -> Unit,
    onContinue: (sessionId: String) -> Unit,
    onPlacement: () -> Unit,
    onTutor: () -> Unit,
) {
    val data by loadOnResume { load(graph) }
    val voice by graph.speaker.status.collectAsStateWithLifecycle()
    val spoken = rememberSpeak(graph) != null
    val learn = data ?: return LoadingState()

    ScreenColumn {
        val open = learn.open
        if (open != null) {
            Panel {
                Text("You have a session in progress", style = MaterialTheme.typography.titleMedium)
                Secondary(open.title)
            }
            PrimaryButton("Resume", onClick = { onContinue(open.id) })
            Secondary("Finish it, or stop it for today, to start something else.")
            return@ScreenColumn
        }

        DailyLesson(learn.next) { onStartLesson(null, null) }

        SectionTitle("Review and practise")
        if (learn.due > 0) {
            NavRow("Smart review", onReview, detail = "${learn.due} ${plural(learn.due, "word")} due")
        } else {
            Secondary("Smart review: nothing is due now.")
        }
        if (learn.difficult > 0) {
            NavRow(
                "Difficult words", { onPractise(Practice.Difficult) },
                detail = "${learn.difficult} ${plural(learn.difficult, "word")} you keep missing",
            )
        } else {
            Secondary("Difficult words: none yet. A word appears here after repeated misses.")
        }
        if (learn.learned) {
            Text("Practise one skill", style = MaterialTheme.typography.titleSmall)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                SKILLS.filter { spoken || it.first !in SPOKEN_SKILLS }.forEach { (skill, title) ->
                    AssistChip(onClick = { onPractise(Practice.OneSkill(skill)) }, label = { Text(title) })
                }
            }
            if (!spoken && voice != VoiceStatus.STARTING) {
                Secondary("Listening and spelling practice need an offline English voice on this phone.")
            }
            Secondary("Extra practice never moves a review date.")
        } else {
            Secondary("Skill practice opens after your first lesson.")
        }
        NavRow("Adaptive assessment", onPlacement, detail = "Changes where new words start, not your history.")

        learn.exam?.let { exam ->
            SectionTitle("${exam.title} tasks")
            exam.tasks.forEach { (task, items) ->
                NavRow(task, { onPractise(Practice.ExamTask(exam.profileId, task)) }, detail = "$items practice ${plural(items, "item")}")
            }
            Secondary("Written for VocabSprig, not official test material. Practice does not count towards progress.")
        }

        learn.custom?.let { custom ->
            SectionTitle("${custom.title} practice")
            custom.tags.forEach { (tag, items) ->
                NavRow(tag.title, { onPractise(Practice.Tagged(tag)) }, detail = "$items practice ${plural(items, "item")}")
            }
            Secondary("Written for VocabSprig and not tied to any official exam. Practice does not count towards progress.")
        }

        SectionTitle("Choose a topic")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.xs)) {
            learn.topics.forEach { topic ->
                AssistChip(onClick = { onStartLesson(null, topic.id) }, label = { Text(topic.title) })
            }
        }
        SectionTitle("Collections")
        learn.collections.forEach { collection ->
            NavRow(collection.title, { onStartLesson(collection.id, null) }, detail = collection.description)
        }
        SectionTitle("Writing")
        NavRow("Use a word in a sentence", onTutor, detail = "A word you've studied, checked on this phone if you like.")
        Secondary("Your goal decides which words come first. Change it in Settings.")
    }
}

@Composable
private fun DailyLesson(next: LessonPreview?, onStart: () -> Unit) {
    if (next == null) {
        Secondary("Daily lesson: nothing is due and this goal has no new words left.")
        return
    }
    Panel {
        Secondary("Daily lesson")
        Text(next.title, style = MaterialTheme.typography.titleMedium)
        next.task?.let { Secondary("You will work towards: $it") }
        Secondary(lessonFacts(next))
    }
    PrimaryButton("Start lesson", onClick = onStart)
}

private suspend fun load(graph: AppGraph): LearnData {
    val topicsWithWords = graph.content.database().dao().allSenseTopics().filter { it.isPrimary }.map { it.topicId }.toSet()
    val open = graph.sessions.openSession()
    val states = graph.store.allSenseStates().values
    val today = StudyDay.of(graph.clock.nowMs(), graph.clock.zone())
    val goal = graph.store.activeGoal()
    val profile = goal?.profileId?.let { graph.content.profile(it) }
    val exam = profile?.let { entity ->
        val tasks = graph.content.examTasks(entity.id).mapValues { it.value.size }
        ExamPractice(entity.id, entity.title, tasks).takeIf { tasks.isNotEmpty() }
    }
    val tags = goal?.takeIf { it.profileId == CUSTOM_PROFILE }?.taskTags.orEmpty().mapNotNull(TaskTag::fromId)
    val custom = tags.takeIf { it.isNotEmpty() }?.let {
        val items = graph.content.taggedItems(it)
        CustomPractice(goal?.examName?.ifBlank { null } ?: "Your goal", it.map { tag -> tag to items[tag].orEmpty().size })
    }
    return LearnData(
        exam = exam,
        custom = custom,
        topics = graph.content.topics().filter { it.id in topicsWithWords },
        collections = graph.content.collections(),
        open = open?.let { OpenSession(it.id, it.title) },
        next = if (open == null) graph.sessions.preview(SessionRequest()) else null,
        due = graph.learnerDatabase.dao().dueCount(today),
        difficult = states.count { it.instructedAtMs != null && it.isDifficult },
        learned = states.any { it.instructedAtMs != null },
    )
}
