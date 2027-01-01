package com.arashsajjadi.vocabsprig.ui.onboarding

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.FilterChip
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardCapitalization
import com.arashsajjadi.vocabsprig.AppGraph
import com.arashsajjadi.vocabsprig.data.content.ProfileEntity
import com.arashsajjadi.vocabsprig.learning.CUSTOM_PROFILE
import com.arashsajjadi.vocabsprig.learning.TaskTag
import com.arashsajjadi.vocabsprig.ui.common.ChoiceRow
import com.arashsajjadi.vocabsprig.ui.common.Heading
import com.arashsajjadi.vocabsprig.ui.common.LinkButton
import com.arashsajjadi.vocabsprig.ui.common.LoadingState
import com.arashsajjadi.vocabsprig.ui.common.PrimaryButton
import com.arashsajjadi.vocabsprig.ui.common.ScreenColumn
import com.arashsajjadi.vocabsprig.ui.common.Secondary
import com.arashsajjadi.vocabsprig.ui.common.SectionTitle
import com.arashsajjadi.vocabsprig.ui.theme.Spacing
import kotlinx.coroutines.launch

private const val MAX_NAME = 40

/** Varieties of English a learner can prefer, by language tag. */
private val VARIETIES = listOf("en-CA" to "Canadian", "en-US" to "American", "en-GB" to "British")

private data class Current(
    val name: String,
    val dialect: String,
    val examName: String,
    val taskTags: List<String>,
    val profileId: String?,
)

/** U02: which English the learner is working towards. Every choice leads to the same vocabulary course. */
@Composable
fun GoalScreen(
    graph: AppGraph,
    selected: String?,
    onSelect: (String) -> Unit,
    dialect: String?,
    onDialect: (String) -> Unit,
    examName: String?,
    onExamName: (String) -> Unit,
    taskTags: List<String>?,
    onTaskTags: (List<String>) -> Unit,
    onContinue: () -> Unit,
) {
    val profiles by produceState<List<ProfileEntity>?>(null) { value = graph.content.profiles() }
    val current by produceState<Current?>(null) {
        val goal = graph.store.activeGoal()
        value = Current(
            graph.store.learner().displayName.orEmpty(), goal?.dialect ?: VARIETIES.first().first,
            goal?.examName.orEmpty(), goal?.taskTags.orEmpty(), goal?.profileId,
        )
    }
    val list = profiles ?: return LoadingState("Loading goals")
    val saved = current ?: return LoadingState("Loading goals")
    // Changing a plan starts from the goal it has.
    LaunchedEffect(Unit) { if (selected == null) saved.profileId?.let(onSelect) }
    val scope = rememberCoroutineScope()
    var query by rememberSaveable { mutableStateOf("") }
    var name by rememberSaveable { mutableStateOf(saved.name) }
    var browsing by rememberSaveable { mutableStateOf(false) }
    val chosen = list.firstOrNull { it.id == selected }

    ScreenColumn {
        Heading("What are you working towards?")
        if (chosen == null || browsing) {
            Secondary("The goal changes which words and tasks come first. You can change it later.")
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                label = { Text("Search goals") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            val (general, exams) = list.filter { it.matches(query) }.partition { it.family == "general" }
            val choose = { profile: ProfileEntity ->
                onSelect(profile.id)
                browsing = false
            }
            if (exams.isNotEmpty()) SectionTitle("Exams")
            exams.forEach { ProfileRow(it, selected == it.id) { choose(it) } }
            if (general.isNotEmpty()) SectionTitle("General English")
            general.forEach { ProfileRow(it, selected == it.id) { choose(it) } }
            if (general.isEmpty() && exams.isEmpty()) {
                Secondary("No goal matches. Clear the search and choose General English or Custom goal.")
            }
            return@ScreenColumn
        }
        ProfileRow(chosen, selected = true) {}
        Secondary(chosen.description)
        if (chosen.limitations.isNotBlank()) Secondary(chosen.limitations)
        LinkButton("Choose another goal", onClick = { browsing = true })

        if (chosen.id == CUSTOM_PROFILE) {
            val tags = taskTags ?: saved.taskTags
            SectionTitle("Your exam or purpose")
            OutlinedTextField(
                value = examName ?: saved.examName,
                onValueChange = { onExamName(it.take(MAX_NAME)) },
                label = { Text("Its name (optional)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            Secondary("Which kinds of task should practice include?")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                TaskTag.entries.forEach { tag ->
                    FilterChip(
                        selected = tag.id in tags,
                        onClick = { onTaskTags(if (tag.id in tags) tags - tag.id else tags + tag.id) },
                        label = { Text(tag.title) },
                    )
                }
            }
        }

        SectionTitle("Which English do you prefer?")
        VARIETIES.forEach { (tag, title) ->
            ChoiceRow(title, (dialect ?: saved.dialect) == tag, { onDialect(tag) })
        }
        Secondary("Picks the reading voice when your device has one for that variety.")

        OutlinedTextField(
            value = name,
            onValueChange = { name = it.take(MAX_NAME) },
            label = { Text("What should we call you? (optional)") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words),
            modifier = Modifier.fillMaxWidth(),
        )
        PrimaryButton(
            "Continue",
            onClick = {
                scope.launch {
                    graph.store.setDisplayName(name)
                    onDialect(dialect ?: saved.dialect)
                    onContinue()
                }
            },
        )
    }
}

private fun ProfileEntity.matches(query: String): Boolean {
    val wanted = query.trim()
    return wanted.isEmpty() || listOfNotNull(title, variant, description, family).any { it.contains(wanted, ignoreCase = true) }
}

@Composable
private fun ProfileRow(profile: ProfileEntity, selected: Boolean, onSelect: () -> Unit) {
    val variant = profile.variant?.takeIf { it.isNotBlank() && !profile.title.endsWith(it) }
    ChoiceRow(profile.title, selected, onSelect, detail = variant)
}
