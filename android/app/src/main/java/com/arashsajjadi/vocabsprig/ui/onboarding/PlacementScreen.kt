package com.arashsajjadi.vocabsprig.ui.onboarding

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import com.arashsajjadi.vocabsprig.AppGraph
import com.arashsajjadi.vocabsprig.data.learner.SessionEntity
import com.arashsajjadi.vocabsprig.learning.TierProbe
import com.arashsajjadi.vocabsprig.ui.common.Heading
import com.arashsajjadi.vocabsprig.ui.common.LoadingState
import com.arashsajjadi.vocabsprig.ui.common.Panel
import com.arashsajjadi.vocabsprig.ui.common.PrimaryButton
import com.arashsajjadi.vocabsprig.ui.common.ScreenColumn
import com.arashsajjadi.vocabsprig.ui.common.Secondary
import com.arashsajjadi.vocabsprig.ui.common.SecondaryButton
import com.arashsajjadi.vocabsprig.ui.common.loadOnResume
import kotlinx.coroutines.launch

private data class Open(val session: SessionEntity?)

/**
 * U05: what the starting-point check is, before it starts. Skipping it is always possible, and a paused lesson
 * is never closed without the learner choosing that.
 */
@Composable
fun PlacementScreen(graph: AppGraph, onBegin: () -> Unit, onResume: (sessionId: String) -> Unit, onSkip: () -> Unit) {
    val scope = rememberCoroutineScope()
    val data by loadOnResume { Open(graph.sessions.openSession()) }
    val open = (data ?: return LoadingState()).session
    val checking = open?.kind == "placement"
    ScreenColumn {
        Heading("Find my starting point")
        Text("Pick the word that matches a meaning. Your answers decide which words lessons teach first.")
        Panel {
            Text("A few minutes", style = MaterialTheme.typography.titleMedium)
            Secondary("Up to ${TierProbe.MAX_PROMPTS} questions. You see the result at the end, not after each one.")
            Secondary("Choose “I don't know” when you don't, or Skip. If you guess, you can say so.")
            Secondary("You can stop at any time. Your saved words and review dates stay as they are.")
        }
        when {
            open == null -> {
                PrimaryButton("Begin", onClick = onBegin)
                SecondaryButton("Start learning instead", onClick = onSkip)
            }
            checking -> {
                PrimaryButton("Continue my check", onClick = { onResume(open.id) })
                SecondaryButton("Start the check again", onClick = {
                    scope.launch {
                        graph.sessions.finish(open.id)
                        onBegin()
                    }
                })
            }
            else -> {
                Panel {
                    Text("A lesson is paused", style = MaterialTheme.typography.titleMedium)
                    Secondary(
                        "${open.title}. Resume it, or end it to start the check now. Answers you gave are kept, " +
                            "and words you have not reached come back in a later lesson.",
                    )
                }
                PrimaryButton("Resume lesson", onClick = { onResume(open.id) })
                SecondaryButton("End lesson and start the check", onClick = {
                    scope.launch {
                        graph.sessions.finish(open.id)
                        onBegin()
                    }
                })
            }
        }
    }
}
