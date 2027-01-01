package com.arashsajjadi.vocabsprig.ui.onboarding

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import com.arashsajjadi.vocabsprig.AppGraph
import com.arashsajjadi.vocabsprig.session.LessonPreview
import com.arashsajjadi.vocabsprig.session.SessionRequest
import com.arashsajjadi.vocabsprig.ui.common.Heading
import com.arashsajjadi.vocabsprig.ui.common.LinkButton
import com.arashsajjadi.vocabsprig.ui.common.LoadingState
import com.arashsajjadi.vocabsprig.ui.common.Panel
import com.arashsajjadi.vocabsprig.ui.common.PrimaryButton
import com.arashsajjadi.vocabsprig.ui.common.ScreenColumn
import com.arashsajjadi.vocabsprig.ui.common.Secondary
import com.arashsajjadi.vocabsprig.ui.common.SecondaryButton
import com.arashsajjadi.vocabsprig.ui.common.loadOnResume
import com.arashsajjadi.vocabsprig.ui.today.lessonFacts

private data class Plan(val preview: LessonPreview?, val first: Boolean)

/** What the next lesson holds, and the one obvious next step. The starting-point check is offered, never required. */
@Composable
fun FirstPlanScreen(
    graph: AppGraph,
    request: SessionRequest,
    onStart: () -> Unit,
    onCheckLevel: () -> Unit,
    onChangeTopic: () -> Unit,
) {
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
        Heading(if (plan.first) "Your first lesson" else "Next lesson")
        Panel {
            Text(preview.title, style = MaterialTheme.typography.titleMedium)
            preview.scenario?.let { Text(it) }
            Secondary(lessonFacts(preview))
        }
        Secondary("Each new word is explained first, then practised. Audio and writing are part of it; speaking is optional.")
        PrimaryButton("Start learning", onClick = onStart)
        if (plan.first) SecondaryButton("Find my starting point", onClick = onCheckLevel)
        LinkButton("Change topic", onClick = onChangeTopic)
    }
}
