package com.arashsajjadi.vocabsprig.ui.onboarding

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import com.arashsajjadi.vocabsprig.AppGraph
import com.arashsajjadi.vocabsprig.session.LessonPreview
import com.arashsajjadi.vocabsprig.session.SessionRequest
import com.arashsajjadi.vocabsprig.ui.common.Heading
import com.arashsajjadi.vocabsprig.ui.common.LoadingState
import com.arashsajjadi.vocabsprig.ui.common.Panel
import com.arashsajjadi.vocabsprig.ui.common.PrimaryButton
import com.arashsajjadi.vocabsprig.ui.common.ScreenColumn
import com.arashsajjadi.vocabsprig.ui.common.Secondary
import com.arashsajjadi.vocabsprig.ui.common.SecondaryButton
import com.arashsajjadi.vocabsprig.ui.common.loadOnResume
import com.arashsajjadi.vocabsprig.ui.today.plural

private data class Plan(val preview: LessonPreview?, val first: Boolean)

/** U07: what the next lesson holds, and the one obvious next step. */
@Composable
fun FirstPlanScreen(graph: AppGraph, request: SessionRequest, onStart: () -> Unit, onChangeTopic: () -> Unit) {
    val data by loadOnResume {
        Plan(graph.sessions.preview(request), graph.store.allSenseStates().values.none { it.instructedAtMs != null })
    }
    val plan = data ?: return LoadingState()
    val preview = plan.preview
    ScreenColumn {
        if (preview == null) {
            Heading("Nothing new here")
            Text("Every word in this topic has been studied or is waiting for review. Choose another topic.")
            PrimaryButton("Change topic", onClick = onChangeTopic)
            return@ScreenColumn
        }
        Heading(if (plan.first) "Lesson 1" else "Next lesson")
        Panel {
            Text(preview.title, style = MaterialTheme.typography.titleMedium)
            preview.scenario?.let { Text(it) }
            preview.task?.let { Secondary("At the end: $it.") }
        }
        Text("Up to ${preview.newWords} new ${plural(preview.newWords, "word")}")
        if (preview.reviews > 0) Text("${preview.reviews} ${plural(preview.reviews, "review")}")
        Text("About ${preview.minutes} ${plural(preview.minutes, "minute")}")
        Secondary(if (preview.speaking) "Speaking is optional." else "No speaking needed.")
        Secondary("It starts by checking which of the words you already know; those are not taught again.")
        PrimaryButton("Start lesson", onClick = onStart)
        SecondaryButton("Change topic", onClick = onChangeTopic)
    }
}
