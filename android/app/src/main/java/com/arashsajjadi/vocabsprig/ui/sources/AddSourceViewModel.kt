package com.arashsajjadi.vocabsprig.ui.sources

import android.content.ContentResolver
import android.net.Uri
import android.provider.OpenableColumns
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.arashsajjadi.vocabsprig.AppGraph
import com.arashsajjadi.vocabsprig.data.sources.Choice
import com.arashsajjadi.vocabsprig.data.sources.ImportPreview
import com.arashsajjadi.vocabsprig.data.sources.ImportStaging
import com.arashsajjadi.vocabsprig.data.sources.InstallResult
import com.arashsajjadi.vocabsprig.data.sources.ListRejected
import com.arashsajjadi.vocabsprig.data.sources.PackError
import com.arashsajjadi.vocabsprig.data.sources.PackRejected
import com.arashsajjadi.vocabsprig.data.sources.PackSummary
import com.arashsajjadi.vocabsprig.data.sources.RowEdit
import com.arashsajjadi.vocabsprig.data.sources.WordLists
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.ByteArrayInputStream
import java.io.IOException

sealed interface AddStep {
    data class Choose(val resume: String?, val message: String? = null) : AddStep

    data class Working(val label: String, val progress: Float? = null) : AddStep

    data class ReviewList(val name: String, val title: String, val originalOrder: Boolean, val preview: ImportPreview) : AddStep

    data class ReviewPackage(val name: String, val summary: PackSummary, val originalOrder: Boolean) : AddStep

    data class Refused(val title: String, val problems: List<String>) : AddStep

    data class Added(val message: String, val collectionId: String?) : AddStep
}

/**
 * The add-a-source flow. The chosen input is copied into private staging first, so a preview survives the
 * app being closed, and nothing reaches the library until the learner confirms.
 */
class AddSourceViewModel(private val graph: AppGraph) : ViewModel() {
    private val staging = graph.importStaging
    private val repository = graph.sources
    private val _step = MutableStateFlow<AddStep>(AddStep.Choose(null))
    val step: StateFlow<AddStep> = _step.asStateFlow()
    private var job: Job? = null

    /** Held by whatever is reading or writing the staged input, so a cancelled step cannot clash with a new one. */
    private val staged = Mutex()

    init {
        viewModelScope.launch { _step.value = start() }
    }

    fun chooseList(resolver: ContentResolver, uri: Uri) = work("Reading the list") {
        val name = displayName(resolver, uri)
        val type = resolver.getType(uri).orEmpty()
        val format = WordLists.formatOfName(name) ?: if (type.startsWith("text/")) WordLists.formatOfName("list.txt") else null
        if (format == null || listOf("image/", "audio/", "video/", "application/pdf").any(type::startsWith)) {
            return@work AddStep.Refused("Not a word list", listOf("Choose a .csv or .txt file. Save spreadsheets as CSV first."))
        }
        copy(resolver, uri, ImportStaging.Session(ImportStaging.Kind.LIST, name, format, title = title(name)), repository.limits.maxListBytes.toLong())
        preview()
    }

    fun paste(text: String) = work("Reading the list") {
        val session = ImportStaging.Session(ImportStaging.Kind.LIST, "Pasted list", WordLists.formatOfPaste(text), title = "My words")
        withContext(Dispatchers.IO) {
            staging.begin(session, ByteArrayInputStream(text.toByteArray()), repository.limits.maxListBytes.toLong())
        }
        preview()
    }

    fun choosePackage(resolver: ContentResolver, uri: Uri) = work("Checking the package") {
        val name = displayName(resolver, uri)
        val type = resolver.getType(uri).orEmpty()
        if (listOf("text/", "image/", "audio/", "video/", "application/pdf").any(type::startsWith)) {
            return@work AddStep.Refused("Not a package", listOf("Choose a .lexpack file."))
        }
        copy(resolver, uri, ImportStaging.Session(ImportStaging.Kind.PACKAGE, name), repository.limits.maxArchiveBytes)
        inspect(name)
    }

    fun resume() = work("Reading your unfinished import") {
        val session = staging.current() ?: return@work start()
        if (session.kind == ImportStaging.Kind.LIST) preview() else inspect(session.name)
    }

    /** Stops whatever is running and throws the staged input away. */
    fun discard() {
        job?.cancel()
        _step.value = AddStep.Choose(null)
        job = viewModelScope.launch { staged.withLock { staging.discard() } }
    }

    /** True once a meaning was chosen or a row corrected, which Cancel would throw away. */
    fun reviewChanged(): Boolean = staging.current()?.let { it.choices.isNotEmpty() || it.edits.isNotEmpty() } == true

    fun setTitle(title: String) = revise { it.copy(title = title) }

    fun setOrder(originalOrder: Boolean) {
        val current = _step.value
        if (current is AddStep.ReviewPackage) {
            _step.value = current.copy(originalOrder = originalOrder)
            staging.current()?.let { staging.save(it.copy(originalOrder = originalOrder)) }
        } else {
            revise { it.copy(originalOrder = originalOrder) }
        }
    }

    fun choose(line: Int, choice: Choice) = revise { it.copy(preview = it.preview.choose(line, choice)) }

    fun edit(line: Int, edit: RowEdit) {
        val current = _step.value as? AddStep.ReviewList ?: return
        val session = staging.current() ?: return
        staging.save(session.copy(edits = session.edits + (line to edit), choices = current.preview.choices - line))
        work("Checking the changed row") { preview() }
    }

    fun addList() {
        val review = _step.value as? AddStep.ReviewList ?: return
        work("Adding your list") {
            val result = repository.commit(review.preview, review.title, review.originalOrder)
            staging.discard()
            val parts = listOfNotNull(
                "${counted(result.words, "word")} added",
                result.newEntries.takeIf { it > 0 }?.let { "$it of them as your own ${if (it == 1) "entry" else "entries"} to check" },
                result.deferred.takeIf { it > 0 }?.let { "$it to decide later" },
            )
            AddStep.Added(parts.joinToString(", ") + ".", result.collectionId)
        }
    }

    fun install() {
        val review = _step.value as? AddStep.ReviewPackage ?: return
        work("Installing") {
            val result = repository.install(staging.file, review.summary, review.originalOrder) { report("Installing", it) }
            staging.discard()
            when (result) {
                InstallResult.AlreadyInstalled -> AddStep.Added("This package revision is already installed.", null)
                is InstallResult.Installed -> AddStep.Added(
                    listOfNotNull(
                        "${counted(result.words, "word")} installed",
                        result.linked.takeIf { it > 0 }?.let { "$it linked to the curriculum" },
                        result.kept.takeIf { it > 0 }?.let { "${counted(it, "studied word")} kept from the earlier revision" },
                    ).joinToString(", ") + ".",
                    null,
                )
            }
        }
    }

    private fun start(): AddStep = AddStep.Choose(staging.current()?.name)

    private fun revise(change: (AddStep.ReviewList) -> AddStep.ReviewList) {
        val current = _step.value as? AddStep.ReviewList ?: return
        val next = change(current)
        _step.value = next
        val session = staging.current() ?: return
        staging.save(session.copy(title = next.title, originalOrder = next.originalOrder, choices = next.preview.choices))
    }

    private suspend fun preview(): AddStep {
        val session = staging.current() ?: return start()
        val bytes = withContext(Dispatchers.IO) { staging.file.readBytes() }
        val preview = repository.preview(bytes, session.format, session.edits, session.choices) {
            report("Matching words", it)
        }
        return AddStep.ReviewList(session.name, session.title, session.originalOrder, preview)
    }

    private suspend fun inspect(name: String): AddStep {
        val summary = repository.inspect(staging.file) { report("Checking the package", it) }
        return AddStep.ReviewPackage(name, summary, staging.current()?.originalOrder ?: true)
    }

    /** Called from background threads; a step that was already left stays left. */
    private fun report(label: String, progress: Float) {
        _step.update { if (it is AddStep.Working && it.label == label) it.copy(progress = progress) else it }
    }

    private suspend fun copy(resolver: ContentResolver, uri: Uri, session: ImportStaging.Session, limit: Long) =
        withContext(Dispatchers.IO) {
            val context = currentCoroutineContext()
            val input = resolver.openInputStream(uri) ?: throw IOException("The file could not be opened.")
            input.use { staging.begin(session, it, limit) { context.ensureActive() } }
        }

    /** Runs one step at a time; any failure keeps the library unchanged and says why. */
    private fun work(label: String, block: suspend () -> AddStep) {
        job?.cancel()
        _step.value = AddStep.Working(label)
        job = viewModelScope.launch {
            staged.withLock { _step.value = outcome(block) }
        }
    }

    private suspend fun outcome(block: suspend () -> AddStep): AddStep = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (e: PackRejected) {
        // Freeing space is enough to try the same file again.
        if (e.error != PackError.NO_SPACE) staging.discard()
        AddStep.Refused("This package can't be installed", e.problems.take(MAX_SHOWN).map { it.text })
    } catch (e: ListRejected) {
        staging.discard()
        AddStep.Refused("This list can't be read", listOf(e.message.orEmpty()))
    } catch (e: ImportStaging.TooLarge) {
        AddStep.Refused("The file is too large", listOf(e.message.orEmpty()))
    } catch (e: IOException) {
        AddStep.Choose(staging.current()?.name, "The file could not be read: ${e.message}")
    } catch (e: SecurityException) {
        AddStep.Choose(staging.current()?.name, "Access to that file was not granted.")
    } catch (e: IllegalArgumentException) {
        AddStep.Choose(staging.current()?.name, e.message)
    }

    private fun displayName(resolver: ContentResolver, uri: Uri): String =
        resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) cursor.getString(0) else null
        } ?: uri.lastPathSegment?.substringAfterLast('/') ?: "file"

    private fun title(name: String): String = name.substringBeforeLast('.').replace('_', ' ').take(80)

    private companion object {
        const val MAX_SHOWN = 20
    }
}
