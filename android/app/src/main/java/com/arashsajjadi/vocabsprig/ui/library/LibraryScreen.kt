package com.arashsajjadi.vocabsprig.ui.library

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SecondaryScrollableTabRow
import androidx.compose.material3.SecondaryTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.arashsajjadi.vocabsprig.AppGraph
import com.arashsajjadi.vocabsprig.data.content.CollectionEntity
import com.arashsajjadi.vocabsprig.data.content.ProfileEntity
import com.arashsajjadi.vocabsprig.data.content.ProfileLink
import com.arashsajjadi.vocabsprig.data.content.Sense
import com.arashsajjadi.vocabsprig.data.content.TopicEntity
import com.arashsajjadi.vocabsprig.learning.Lifecycle
import com.arashsajjadi.vocabsprig.learning.Origin
import com.arashsajjadi.vocabsprig.learning.SenseState
import com.arashsajjadi.vocabsprig.reports.ReportText
import com.arashsajjadi.vocabsprig.ui.common.LinkButton
import com.arashsajjadi.vocabsprig.ui.common.NavRow
import com.arashsajjadi.vocabsprig.ui.common.RecordReading
import com.arashsajjadi.vocabsprig.ui.common.Secondary
import com.arashsajjadi.vocabsprig.ui.common.SectionTitle
import com.arashsajjadi.vocabsprig.ui.common.loadOnResume
import com.arashsajjadi.vocabsprig.ui.common.rememberSpeak
import com.arashsajjadi.vocabsprig.ui.common.screenMargin
import com.arashsajjadi.vocabsprig.ui.common.windowWidth
import com.arashsajjadi.vocabsprig.ui.theme.Spacing
import kotlinx.coroutines.delay

private enum class LibraryTab(val label: String) { VOCABULARY("Vocabulary"), COLLECTIONS("Collections"), PROFILES("Goals") }

/** Filters follow the learner's own evidence, not the packaged difficulty. */
private enum class StatusFilter(val label: String, val matches: (SenseState?) -> Boolean) {
    ALL("All", { true }),
    NEW("New", { it == null || it.instructedAtMs == null && it.origin != Origin.PREVIOUSLY_KNOWN }),
    KNOWN("Known before", { it?.origin == Origin.PREVIOUSLY_KNOWN }),
    LEARNING("Learning", { it != null && it.lifecycle in LEARNING_STATES }),
    RETAINED("Retained", { it?.lifecycle == Lifecycle.RETAINED }),
    DIFFICULT("Difficult", { it?.isDifficult == true }),
    SAVED("Saved", { it?.saved == true }),
}

private val LEARNING_STATES = setOf(Lifecycle.LEARNING, Lifecycle.CONSOLIDATING, Lifecycle.RELEARNING)

private data class LibraryData(
    val senses: List<Sense>,
    val topics: List<TopicEntity>,
    val members: Map<String, Set<String>>,
    val collections: List<Pair<CollectionEntity, List<String>>>,
    val profiles: List<Pair<ProfileEntity, Set<String>>>,
    val packages: Map<String, String>,
    val goalProfile: String?,
)

/** U17: search and browse the catalogue, filtered by what you have done with each word. */
@Composable
fun LibraryScreen(graph: AppGraph, onAddSource: () -> Unit, onSources: () -> Unit, onOpen: (String) -> Unit) {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var query by rememberSaveable { mutableStateOf("") }
    var status by rememberSaveable { mutableStateOf(StatusFilter.ALL) }
    var topic by rememberSaveable { mutableStateOf<String?>(null) }
    var collection by rememberSaveable { mutableStateOf<String?>(null) }
    var profile by rememberSaveable { mutableStateOf<String?>(null) }
    var task by rememberSaveable { mutableStateOf<String?>(null) }
    var source by rememberSaveable { mutableStateOf<String?>(null) }
    var level by rememberSaveable { mutableStateOf<Int?>(null) }
    var moreFilters by rememberSaveable { mutableStateOf(false) }
    var matches by remember { mutableStateOf<List<Sense>?>(null) }
    val focus = LocalFocusManager.current

    val catalogue by loadOnResume {
        LibraryData(
            senses = graph.content.allSenses(),
            topics = graph.content.topics(),
            members = graph.content.topicMembers(),
            collections = graph.content.collections().map { it to graph.content.collectionSenseIds(it.id) },
            profiles = graph.content.profiles().map { it to graph.content.profileSenseIds(it.id) },
            packages = graph.sources.packages().associate { it.packageId to it.title },
            goalProfile = graph.store.activeGoal()?.profileId,
        )
    }
    // Reloaded on return so a word saved or studied elsewhere shows its new status.
    val states by loadOnResume { graph.store.allSenseStates() }
    LaunchedEffect(query) {
        matches = if (query.isBlank()) {
            null
        } else {
            delay(150)
            // Every match, so that the filters below never hide one.
            graph.content.search(query, limit = Int.MAX_VALUE)
        }
    }

    // Loaded per collection: a package collection can hold words that browsing all words leaves out.
    val scopedWords by produceState<List<Sense>?>(null, collection) {
        value = collection?.let { id ->
            val ids = graph.content.collectionSenseIds(id)
            val found = graph.content.senses(ids)
            ids.mapNotNull(found::get)
        }
    }
    val data = catalogue
    val progress = states
    val speak = rememberSpeak(graph)

    // Exam tasks follow the profile filter, or else the goal.
    val taskProfile = profile ?: data?.goalProfile
    val tasks by produceState(emptyMap<String, Set<String>>(), taskProfile) {
        value = taskProfile?.let { graph.content.taskWords(it) }.orEmpty()
    }
    val activeTask = task?.takeIf { it in tasks }

    val inScope = remember(data, matches, scopedWords, topic, collection, profile, activeTask, tasks, source, level) {
        val base = matches ?: if (collection != null) scopedWords.orEmpty() else data?.senses.orEmpty()
        val topicIds = topic?.let { data?.members?.get(it).orEmpty() }
        val profileIds = profile?.let { id -> data?.profiles?.firstOrNull { it.first.id == id }?.second }
        val taskIds = activeTask?.let { tasks[it] }
        // Search results come from every word, so the chosen collection is applied to them too.
        val collectionIds = collection?.let { scopedWords?.mapTo(HashSet()) { word -> word.id } }
        base.filter {
            (collectionIds == null || it.id in collectionIds) && (topicIds == null || it.id in topicIds) &&
                (profileIds == null || it.id in profileIds) &&
                (taskIds == null || it.id in taskIds) && (source == null || WordSource.of(it) == source) &&
                (level == null || it.band == level)
        }
    }
    val shown = remember(inScope, status, progress) { inScope.filter { status.matches(progress?.get(it.id)) } }

    Column(Modifier.fillMaxSize()) {
        val tabs: @Composable () -> Unit = {
            LibraryTab.entries.forEachIndexed { index, entry ->
                Tab(selected = tab == index, onClick = { tab = index }, text = { Text(entry.label) })
            }
        }
        // At large text or on a narrow screen, equal thirds would break the labels, so the tabs take their own
        // width and scroll.
        if (LocalDensity.current.fontScale > 1.15f || windowWidth() < 360.dp) {
            SecondaryScrollableTabRow(selectedTabIndex = tab, edgePadding = 0.dp, tabs = tabs)
        } else {
            SecondaryTabRow(selectedTabIndex = tab, tabs = tabs)
        }
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(horizontal = screenMargin(), vertical = Spacing.sm)) {
            val current = LibraryTab.entries[tab]
            // Searching and adding work before the word list has loaded.
            if (current == LibraryTab.VOCABULARY) {
                item(key = "search") {
                    OutlinedTextField(
                        value = query,
                        onValueChange = { query = it },
                        label = { Text("Search words and meanings") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(onSearch = { focus.clearFocus() }),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
            // While searching, results come first; adding words waits until the search is cleared.
            val searching = current == LibraryTab.VOCABULARY && query.isNotBlank()
            if (current != LibraryTab.PROFILES && !searching) item(key = "sources") { SourceLinks(onAddSource, onSources) }
            if (data == null || progress == null) {
                item(key = "loading") { Secondary("Loading your words…") }
                return@LazyColumn
            }
            when (current) {
                LibraryTab.VOCABULARY -> {
                    item {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                            StatusFilter.entries.forEach { filter ->
                                FilterChip(status == filter, { status = filter }, { Text(filter.label) })
                            }
                        }
                    }
                    item {
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                            item { FilterChip(topic == null, { topic = null }, { Text("All topics") }) }
                            items(data.topics.filter { !data.members[it.id].isNullOrEmpty() }, key = { it.id }) {
                                FilterChip(topic == it.id, { topic = if (topic == it.id) null else it.id }, { Text(it.title) })
                            }
                        }
                    }
                    item {
                        val active = listOfNotNull(activeTask, source, level).size
                        FilterChip(moreFilters || active > 0, { moreFilters = !moreFilters }, {
                            Text(if (active > 0) "More filters ($active)" else "More filters")
                        })
                    }
                    if (moreFilters) {
                        item { LevelFilter(level) { level = it } }
                        item { TaskFilter(tasks.keys.toList(), activeTask) { task = it } }
                        item { SourceFilter(data, source) { source = it } }
                    }
                    val scoped = listOfNotNull(
                        collection?.let { id -> data.collections.firstOrNull { it.first.id == id }?.first?.title },
                        profile?.let { id -> data.profiles.firstOrNull { it.first.id == id }?.first?.title },
                    )
                    if (scoped.isNotEmpty()) {
                        item {
                            val scope = scoped.joinToString()
                            FilterChip(
                                true, { collection = null; profile = null }, { Text("In $scope  ✕") },
                                Modifier.semantics { contentDescription = "Showing words in $scope only. Show all words" },
                            )
                        }
                    }
                    data.profiles.firstOrNull { it.first.id == profile }?.first?.let { chosen ->
                        item(key = "profile-source") { ProfileSource(graph, chosen) }
                    }
                    val filtering = status != StatusFilter.ALL || topic != null || source != null || level != null ||
                        activeTask != null || collection != null || profile != null
                    if (filtering) {
                        item {
                            LinkButton("Clear filters", {
                                status = StatusFilter.ALL; topic = null; source = null; level = null; task = null
                                collection = null; profile = null
                            })
                        }
                    }
                    item {
                        val count = ReportText.count(shown.size, "meaning")
                        Secondary(
                            when {
                                shown.isNotEmpty() -> count
                                query.isBlank() -> "No words here yet. Try another filter."
                                else -> "No match. Try another filter or a shorter part of the word."
                            },
                            Modifier.padding(vertical = Spacing.xs),
                        )
                    }
                    items(shown, key = { it.id }) {
                        if (it.definition != null) RecordReading(graph, it.id)
                        SenseRow(it, progress[it.id], speak, onOpen)
                    }
                }
                LibraryTab.COLLECTIONS -> items(data.collections, key = { it.first.id }) { (entry, ids) ->
                    val studied = ids.count { progress[it]?.instructedAtMs != null }
                    NavRow(entry.title, detail = "${ReportText.count(ids.size, "word")} · $studied studied · ${entry.description}", onClick = {
                        collection = entry.id
                        profile = null
                        query = ""
                        tab = LibraryTab.VOCABULARY.ordinal
                    })
                }
                LibraryTab.PROFILES -> items(data.profiles, key = { it.first.id }) { (entry, ids) ->
                    val studied = ids.count { progress[it]?.instructedAtMs != null }
                    NavRow(entry.title, detail = "${ReportText.count(ids.size, "word")} · $studied studied", onClick = {
                        profile = entry.id
                        collection = null
                        query = ""
                        tab = LibraryTab.VOCABULARY.ordinal
                    })
                }
            }
        }
    }
}

/** Where a profile's description comes from and what practice can't tell, with the provider's own pages. */
@Composable
private fun ProfileSource(graph: AppGraph, profile: ProfileEntity) {
    val uri = LocalUriHandler.current
    val links by produceState(emptyList<ProfileLink>(), profile.id) { value = graph.content.profileLinks(profile.id) }
    val pages = listOfNotNull(profile.sourceUrl?.let { ProfileLink("Provider's page", it) }) + links
    Column {
        Secondary("${profile.description} ${profile.limitations}")
        if (pages.isNotEmpty()) {
            Secondary("From ${profile.provider}, checked ${profile.checkedDate}. The pages open in your browser.")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                pages.forEach { page -> LinkButton(page.title, { runCatching { uri.openUri(page.url) } }) }
            }
        }
    }
}

/** Bands come from how often a word is used: 1 holds the most common words, 5 the rarest. */
@Composable
private fun LevelFilter(selected: Int?, onSelect: (Int?) -> Unit) {
    SectionTitle("Difficulty")
    Secondary("Level 1 holds the most common words, level 5 the rarest.")
    FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.xs)) {
        FilterChip(selected == null, { onSelect(null) }, { Text("Any level") })
        (1..5).forEach { band ->
            FilterChip(selected == band, { onSelect(if (selected == band) null else band) }, { Text("Level $band") })
        }
    }
}

@Composable
private fun TaskFilter(tasks: List<String>, selected: String?, onSelect: (String?) -> Unit) {
    if (tasks.isEmpty()) return Secondary("No exam tasks for this profile yet.")
    SectionTitle("Practised in")
    LazyRow(horizontalArrangement = Arrangement.spacedBy(Spacing.xs)) {
        item { FilterChip(selected == null, { onSelect(null) }, { Text("Any task") }) }
        items(tasks, key = { it }) { name ->
            FilterChip(selected == name, { onSelect(if (selected == name) null else name) }, { Text(name) })
        }
    }
}

@Composable
private fun SourceFilter(data: LibraryData, selected: String?, onSelect: (String?) -> Unit) {
    val sources = remember(data) { data.senses.mapTo(linkedSetOf(WordSource.BUILT_IN), WordSource::of).toList() }
    if (sources.size < 2) return Secondary("All your words come from VocabSprig so far.")
    SectionTitle("Source")
    LazyRow(horizontalArrangement = Arrangement.spacedBy(Spacing.xs)) {
        item { FilterChip(selected == null, { onSelect(null) }, { Text("Any source") }) }
        items(sources, key = { it }) { id ->
            val label = when (id) {
                WordSource.BUILT_IN -> "VocabSprig"
                WordSource.OWN -> "Your entries"
                else -> data.packages[id] ?: "Added package"
            }
            FilterChip(selected == id, { onSelect(if (selected == id) null else id) }, { Text(label) })
        }
    }
}

@Composable
private fun SourceLinks(onAddSource: () -> Unit, onSources: () -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
        LinkButton("Add a learning source", onClick = onAddSource)
        LinkButton("My sources", onClick = onSources)
    }
}

@Composable
private fun SenseRow(sense: Sense, state: SenseState?, speak: ((String, Sense?) -> Unit)?, onOpen: (String) -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(role = Role.Button) { onOpen(sense.id) }.heightIn(min = Spacing.xxl * 2)
            .padding(vertical = Spacing.xs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            val label = listOfNotNull(sense.pos?.replace('_', ' '), sense.sourceLabel).joinToString(" · ")
            Text("${sense.lemma}  ${if (label.isEmpty()) "" else "($label)"}", style = MaterialTheme.typography.bodyLarge)
            sense.definition?.let {
                Text(
                    it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2, overflow = TextOverflow.Ellipsis,
                )
            }
            statusLabel(state)?.let { Text(it, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary) }
        }
        if (speak != null) {
            IconButton(onClick = { speak(sense.lemma, sense) }) { Icon(Icons.Default.PlayArrow, "Play ${sense.lemma}") }
        }
    }
}

private fun statusLabel(state: SenseState?): String? {
    if (state == null) return null
    val status = when {
        state.lifecycle == Lifecycle.RETAINED -> "Retained"
        state.lifecycle in LEARNING_STATES -> "Learning"
        state.lifecycle == Lifecycle.LAPSED -> "Needs review"
        state.origin == Origin.PREVIOUSLY_KNOWN -> "Known before"
        else -> null
    }
    return listOfNotNull(status, "Difficult".takeIf { state.isDifficult }, "Saved".takeIf { state.saved })
        .joinToString(" · ").ifEmpty { null }
}
