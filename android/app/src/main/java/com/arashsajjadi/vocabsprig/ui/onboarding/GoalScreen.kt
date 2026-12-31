package com.arashsajjadi.vocabsprig.ui.onboarding

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import com.arashsajjadi.vocabsprig.AppGraph
import com.arashsajjadi.vocabsprig.data.content.ProfileEntity
import com.arashsajjadi.vocabsprig.ui.common.ChoiceRow
import com.arashsajjadi.vocabsprig.ui.common.Heading
import com.arashsajjadi.vocabsprig.ui.common.LoadingState
import com.arashsajjadi.vocabsprig.ui.common.PrimaryButton
import com.arashsajjadi.vocabsprig.ui.common.ScreenColumn
import com.arashsajjadi.vocabsprig.ui.common.Secondary
import com.arashsajjadi.vocabsprig.ui.common.SectionTitle

/** U02: which English the learner is working towards. Every choice leads to the same vocabulary course. */
@Composable
fun GoalScreen(graph: AppGraph, selected: String?, onSelect: (String) -> Unit, onContinue: () -> Unit) {
    val profiles by produceState<List<ProfileEntity>?>(null) { value = graph.content.profiles() }
    val list = profiles ?: return LoadingState("Loading goals")
    ScreenColumn {
        Heading("What are you working towards?")
        Secondary("The goal changes which words and tasks come first. You can change it later.")
        val (general, exams) = list.partition { it.family == "general" }
        SectionTitle("Exams")
        exams.forEach { ProfileRow(it, selected == it.id) { onSelect(it.id) } }
        SectionTitle("General English")
        general.forEach { ProfileRow(it, selected == it.id) { onSelect(it.id) } }
        list.firstOrNull { it.id == selected }?.let { profile ->
            Text(profile.title, style = MaterialTheme.typography.titleMedium)
            Secondary(profile.description)
            if (profile.limitations.isNotBlank()) Secondary(profile.limitations)
        }
        PrimaryButton("Continue", onContinue, enabled = selected != null)
    }
}

@Composable
private fun ProfileRow(profile: ProfileEntity, selected: Boolean, onSelect: () -> Unit) {
    val variant = profile.variant?.takeIf { it.isNotBlank() && !profile.title.endsWith(it) }
    ChoiceRow(profile.title, selected, onSelect, detail = variant)
}
