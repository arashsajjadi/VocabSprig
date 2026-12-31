package com.arashsajjadi.vocabsprig.ui.learn

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import com.arashsajjadi.vocabsprig.AppGraph
import com.arashsajjadi.vocabsprig.data.content.CollectionEntity
import com.arashsajjadi.vocabsprig.data.content.TopicEntity
import com.arashsajjadi.vocabsprig.ui.common.LoadingState
import com.arashsajjadi.vocabsprig.ui.common.NavRow
import com.arashsajjadi.vocabsprig.ui.common.PrimaryButton
import com.arashsajjadi.vocabsprig.ui.common.ScreenColumn
import com.arashsajjadi.vocabsprig.ui.common.Secondary
import com.arashsajjadi.vocabsprig.ui.common.SecondaryButton
import com.arashsajjadi.vocabsprig.ui.common.SectionTitle
import com.arashsajjadi.vocabsprig.ui.common.loadOnResume
import com.arashsajjadi.vocabsprig.ui.theme.Spacing

private data class LearnData(val topics: List<TopicEntity>, val collections: List<CollectionEntity>)

/** U09: the same course, entered by topic, by collection or for review. */
@Composable
fun LearnScreen(
    graph: AppGraph,
    onStartLesson: (collectionId: String?, theme: String?) -> Unit,
    onReview: () -> Unit,
    onPlacement: () -> Unit,
) {
    val data by loadOnResume {
        val topicsWithWords = graph.content.database().dao().allSenseTopics().filter { it.isPrimary }.map { it.topicId }.toSet()
        LearnData(graph.content.topics().filter { it.id in topicsWithWords }, graph.content.collections())
    }
    val learn = data ?: return LoadingState()
    ScreenColumn {
        PrimaryButton("Start lesson", onClick = { onStartLesson(null, null) })
        SecondaryButton("Review only", onClick = onReview)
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
        SectionTitle("Level")
        NavRow("Check your level again", onPlacement, detail = "Changes where new words start, not your history.")
        Secondary("Your goal decides which words come first. Change it in Settings.")
    }
}
