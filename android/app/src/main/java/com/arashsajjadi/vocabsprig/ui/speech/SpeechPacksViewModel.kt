package com.arashsajjadi.vocabsprig.ui.speech

import android.content.ContentResolver
import android.net.Uri
import android.provider.OpenableColumns
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.arashsajjadi.vocabsprig.AppGraph
import com.arashsajjadi.vocabsprig.data.Settings
import com.arashsajjadi.vocabsprig.speech.NeuralChoice
import com.arashsajjadi.vocabsprig.speech.PackInstall
import com.arashsajjadi.vocabsprig.speech.PackKind
import com.arashsajjadi.vocabsprig.speech.SpeechCheck
import com.arashsajjadi.vocabsprig.speech.SpeechPack
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class PackRow(val pack: SpeechPack, val installed: Boolean, val missing: List<String>)

/** What one engine did at its last check on this phone; nulls until checked since the app started. */
data class EngineState(val works: Boolean?, val time: SpeechCheck.EngineTime?)

data class SpeechPacksUi(
    val rows: List<PackRow> = emptyList(),
    val voices: List<NeuralChoice> = emptyList(),
    val settings: Settings = Settings(),
    val installing: String? = null,
    val message: String? = null,
    val checking: Boolean = false,
    val check: SpeechCheck? = null,
)

class SpeechPacksViewModel(private val graph: AppGraph) : ViewModel() {
    private val speech = graph.speech
    private val _ui = MutableStateFlow(SpeechPacksUi())
    val ui: StateFlow<SpeechPacksUi> = _ui.asStateFlow()

    init {
        viewModelScope.launch { graph.settings.flow.collect { s -> _ui.update { it.copy(settings = s) } } }
        viewModelScope.launch { speech.installed.collect { refresh() } }
    }

    private suspend fun refresh() {
        val rows = withContext(Dispatchers.IO) {
            speech.catalog.packs.map { PackRow(it, speech.packs.installed(it) != null, speech.packs.missing(it)) }
        }
        _ui.update { it.copy(rows = rows, voices = speech.neuralVoices()) }
    }

    private var installing: Job? = null

    /** Installs each chosen file, then says what became ready and what is still missing. */
    fun install(resolver: ContentResolver, files: List<Uri>) {
        if (_ui.value.installing != null) return
        installing = viewModelScope.launch {
            val completed = mutableSetOf<String>()
            val waiting = mutableMapOf<String, List<String>>()
            val refused = mutableListOf<String>()
            try {
                for (uri in files) {
                    val (name, size) = withContext(Dispatchers.IO) { describe(resolver, uri) }
                    _ui.update { it.copy(installing = name, message = null) }
                    val result = withContext(Dispatchers.IO) {
                        resolver.openInputStream(uri)?.use { speech.install(it, size) }
                    }
                    when (result) {
                        is PackInstall.Accepted -> {
                            result.completed.forEach { completed.add(it.name); waiting.remove(it.name) }
                            result.waiting.forEach { (pack, missing) -> waiting[pack.name] = missing }
                        }
                        is PackInstall.NotEnoughSpace ->
                            refused.add("$name needs ${megabytes(result.needed)} of free space")
                        PackInstall.UnknownFile, null -> refused.add("$name is not one of the listed files")
                    }
                }
            } catch (e: CancellationException) {
                // Shown once the copy has really stopped, so another one can't start beside it.
                _ui.update { it.copy(installing = null, message = "Stopped.") }
                withContext(NonCancellable) { refresh() }
                throw e
            } catch (e: Exception) {
                refused.add("A file could not be read")
            }
            val message = buildList {
                if (completed.isNotEmpty()) add("Ready: ${completed.joinToString()}.")
                waiting.forEach { (pack, missing) -> add("$pack still needs ${missing.joinToString()}.") }
                refused.forEach { add("$it.") }
            }.joinToString(" ")
            _ui.update { it.copy(installing = null, message = message.ifEmpty { null }) }
            refresh()
            if (completed.isNotEmpty()) check()
        }
    }

    fun cancelInstall() {
        installing?.cancel()
    }

    /** Checks the installed engines, so a pack that does not work on this phone is found straight away. */
    fun check() {
        if (_ui.value.checking) return
        viewModelScope.launch {
            _ui.update { it.copy(checking = true, check = null) }
            val result = speech.check()
            _ui.update { it.copy(checking = false, check = result) }
        }
    }

    fun remove(pack: SpeechPack) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) { speech.remove(pack) }
            graph.settings.update { s ->
                s.copy(
                    neuralVoice = s.neuralVoice?.takeUnless { it.startsWith("${pack.id}:") },
                    recogniser = s.recogniser?.takeUnless { it == pack.id },
                )
            }
            _ui.update { it.copy(message = "Removed ${pack.name}.", check = null) }
        }
    }

    /** Uses an embedded voice, or the phone's own voice when [choice] is null, and plays a sample. */
    fun useVoice(choice: NeuralChoice?) {
        viewModelScope.launch {
            graph.settings.update { it.copy(neuralVoice = choice?.key) }
            speech.speak(SAMPLE)
        }
    }

    fun useRecogniser(pack: SpeechPack) {
        viewModelScope.launch { graph.settings.update { it.copy(recogniser = pack.id) } }
    }

    fun sample(pack: SpeechPack) {
        val choice = _ui.value.voices.firstOrNull { it.pack.pack.id == pack.id } ?: return
        if (pack.kind == PackKind.VOICE) useVoice(choice)
    }

    private fun describe(resolver: ContentResolver, uri: Uri): Pair<String, Long?> {
        resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { c ->
            if (c.moveToFirst()) {
                val name = c.getString(0) ?: "The file"
                return name to (if (c.isNull(1)) null else c.getLong(1))
            }
        }
        return "The file" to null
    }

    companion object {
        const val SAMPLE = "The city plans to mitigate the risk of flooding."

        fun megabytes(bytes: Long) = "${(bytes + 500_000) / 1_000_000} MB"
    }
}
