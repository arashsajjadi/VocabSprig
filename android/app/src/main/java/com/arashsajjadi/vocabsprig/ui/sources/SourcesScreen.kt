package com.arashsajjadi.vocabsprig.ui.sources

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import com.arashsajjadi.vocabsprig.AppGraph
import com.arashsajjadi.vocabsprig.data.learner.InstalledPackageEntity
import com.arashsajjadi.vocabsprig.data.sources.SourceCollection
import com.arashsajjadi.vocabsprig.ui.common.LinkButton
import com.arashsajjadi.vocabsprig.ui.common.LoadingState
import com.arashsajjadi.vocabsprig.ui.common.NavRow
import com.arashsajjadi.vocabsprig.ui.common.Panel
import com.arashsajjadi.vocabsprig.ui.common.PrimaryButton
import com.arashsajjadi.vocabsprig.ui.common.ScreenColumn
import com.arashsajjadi.vocabsprig.ui.common.Secondary
import com.arashsajjadi.vocabsprig.ui.common.SectionTitle
import com.arashsajjadi.vocabsprig.ui.common.loadOnResume
import kotlinx.coroutines.launch

private data class SourcesData(val collections: List<SourceCollection>, val packages: List<InstalledPackageEntity>)

/** The learner's lists and installed packages, with where their content came from. */
@Composable
fun SourcesScreen(graph: AppGraph, onAdd: () -> Unit, onOpen: (String) -> Unit) {
    var version by remember { mutableIntStateOf(0) }
    var removing by remember { mutableStateOf<InstalledPackageEntity?>(null) }
    var notice by rememberSaveable { mutableStateOf<String?>(null) }
    val data by loadOnResume(version) { SourcesData(graph.sources.collections(), graph.sources.packages()) }
    val scope = rememberCoroutineScope()
    val loaded = data ?: return LoadingState()

    ScreenColumn {
        PrimaryButton("Add a learning source", onClick = onAdd)
        notice?.let { Text(it) }
        if (loaded.collections.isEmpty() && loaded.packages.isEmpty()) {
            Secondary("You have not added anything yet. The built-in curriculum is always here.")
        }
        if (loaded.collections.isNotEmpty()) SectionTitle("Your lists")
        loaded.collections.forEach { list ->
            val parts = listOfNotNull(
                if (list.words == 1) "1 word" else "${list.words} words",
                list.deferred.takeIf { it > 0 }?.let { "$it to decide" },
                if (list.packageId != null) "from a package" else null,
            )
            NavRow(list.title, { onOpen(list.id) }, detail = parts.joinToString(" · "))
        }
        if (loaded.packages.isNotEmpty()) SectionTitle("Installed packages")
        loaded.packages.forEach { pack ->
            Panel {
                Text(pack.title)
                Secondary("Version ${pack.revision} · ${if (pack.official) "Official" else "Personal"} package")
                // Licences require the attribution to stay visible wherever the content is used.
                pack.credits.lines().filter { it.isNotBlank() }.forEach { Secondary(it) }
                LinkButton("Remove", onClick = { removing = pack })
            }
        }
    }

    removing?.let { pack ->
        AlertDialog(
            onDismissRequest = { removing = null },
            title = { Text("Remove “${pack.title}”?") },
            text = { Text("Its words leave your library. Words you have already studied stay, so their reviews keep working.") },
            confirmButton = {
                TextButton(onClick = {
                    removing = null
                    scope.launch {
                        val kept = graph.sources.removePackage(pack.packageId)
                        notice = if (kept == 0) "Removed." else "Removed. $kept studied words stay in your library."
                        version++
                    }
                }) { Text("Remove") }
            },
            dismissButton = { TextButton(onClick = { removing = null }) { Text("Keep") } },
        )
    }
}
