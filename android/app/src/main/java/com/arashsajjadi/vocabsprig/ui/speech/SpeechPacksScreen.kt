package com.arashsajjadi.vocabsprig.ui.speech

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.arashsajjadi.vocabsprig.AppGraph
import com.arashsajjadi.vocabsprig.speech.PackKind
import com.arashsajjadi.vocabsprig.speech.SpeechPack
import com.arashsajjadi.vocabsprig.ui.common.AppDialog
import com.arashsajjadi.vocabsprig.ui.common.LinkButton
import com.arashsajjadi.vocabsprig.ui.common.Panel
import com.arashsajjadi.vocabsprig.ui.common.ScreenColumn
import com.arashsajjadi.vocabsprig.ui.common.Secondary
import com.arashsajjadi.vocabsprig.ui.common.formatSize
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** The speech files added to this phone, each of which can be removed to free space. */
@Composable
fun SpeechPacksScreen(graph: AppGraph) {
    val installed by graph.speech.installed.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var removing by rememberSaveable { mutableStateOf<String?>(null) }

    ScreenColumn {
        if (installed.isEmpty()) {
            Secondary("No speech files added. Pronunciation practice offers them when they help.")
        } else {
            Secondary("Removing them frees space. Lessons keep working, and they can be downloaded again.")
        }
        installed.forEach { item ->
            Panel {
                Text(item.pack.learnerName, style = MaterialTheme.typography.titleMedium)
                Secondary("${formatSize(item.pack.installedBytes)} on this phone")
                LinkButton("Remove ${item.pack.learnerName.lowercase()}", { removing = item.pack.id })
            }
        }
    }

    removing?.let { id ->
        val pack = installed.firstOrNull { it.pack.id == id }?.pack ?: return@let
        AppDialog(
            onDismissRequest = { removing = null },
            title = { Text("Remove ${pack.learnerName.lowercase()}?") },
            text = { Text("Lessons keep working. You can download it again.") },
            confirmButton = {
                TextButton(onClick = {
                    removing = null
                    scope.launch {
                        withContext(Dispatchers.IO) { graph.speech.remove(pack) }
                        graph.settings.update { s ->
                            s.copy(
                                neuralVoice = s.neuralVoice?.takeUnless { it.startsWith("${pack.id}:") },
                                recogniser = s.recogniser?.takeUnless { it == pack.id },
                            )
                        }
                    }
                }) { Text("Remove") }
            },
            dismissButton = { TextButton(onClick = { removing = null }) { Text("Keep") } },
        )
    }
}

private val SpeechPack.learnerName: String
    get() = if (kind == PackKind.VOICE) "Offline voice" else "Speech recognition"
