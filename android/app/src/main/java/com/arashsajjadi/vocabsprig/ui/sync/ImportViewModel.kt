package com.arashsajjadi.vocabsprig.ui.sync

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.arashsajjadi.vocabsprig.AppGraph
import com.arashsajjadi.vocabsprig.sync.ImportPreview
import com.arashsajjadi.vocabsprig.sync.ImportResult
import com.arashsajjadi.vocabsprig.sync.Relation
import com.arashsajjadi.vocabsprig.sync.StagedSync
import com.arashsajjadi.vocabsprig.sync.backup.BackupPreview
import com.arashsajjadi.vocabsprig.sync.backup.RestoreResult
import com.arashsajjadi.vocabsprig.sync.backup.StagedBackup
import com.arashsajjadi.vocabsprig.sync.format.RecoveryKey
import com.arashsajjadi.vocabsprig.sync.format.TransferException
import com.arashsajjadi.vocabsprig.sync.format.TransferHeader
import com.arashsajjadi.vocabsprig.sync.format.TransferKind
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException
import java.io.InputStream

sealed interface ImportStep {
    data object Choose : ImportStep
    data object Working : ImportStep
    data class NeedsKey(val keyId: String, val message: String?) : ImportStep
    data class ReviewSync(val preview: ImportPreview) : ImportStep
    data class ReviewBackup(val preview: BackupPreview) : ImportStep
    data class Imported(val result: ImportResult) : ImportStep
    data class Restored(val result: RestoreResult) : ImportStep
    data object Undone : ImportStep
    data class Failed(val message: String) : ImportStep
}

/** Reads a progress or backup file, shows what it would change and applies it only when asked. */
class ImportViewModel(private val graph: AppGraph) : ViewModel() {
    private val _step = MutableStateFlow<ImportStep>(ImportStep.Choose)
    val step: StateFlow<ImportStep> = _step.asStateFlow()

    private var source: Uri? = null
    private var sync: StagedSync? = null
    private var backup: StagedBackup? = null

    /** The key that opened the current file, used to answer with updates the sender can open. */
    var fileKey: RecoveryKey? = null
        private set

    fun open(uri: Uri) {
        source = uri
        work { read(uri) }
    }

    fun unlock(typed: String) {
        val needed = _step.value as? ImportStep.NeedsKey ?: return
        val uri = source ?: return
        work {
            try {
                graph.sync.keys.unlock(typed, needed.keyId)
                read(uri)
            } catch (e: TransferException.WrongKey) {
                needed.copy(message = e.message)
            }
        }
    }

    private suspend fun read(uri: Uri): ImportStep {
        release()
        val header = input(uri).use { TransferHeader.read(it).first }
        return try {
            when (header.kind) {
                TransferKind.SYNC -> {
                    val staged = input(uri).use { graph.sync.engine.read(it, ::findKey) }
                    sync = staged
                    ImportStep.ReviewSync(graph.sync.engine.preview(staged))
                }
                TransferKind.BACKUP -> {
                    val staged = input(uri).use { graph.sync.backups.inspect(it, ::findKey) }
                    backup = staged
                    ImportStep.ReviewBackup(staged.preview)
                }
            }
        } catch (e: TransferException.MissingKey) {
            ImportStep.NeedsKey(e.keyId, null)
        }
    }

    fun importSync(combine: Boolean) {
        val staged = sync ?: return
        val relation = (_step.value as? ImportStep.ReviewSync)?.preview?.relation ?: return
        work {
            val result = graph.sync.engine.apply(staged, mergeSeparate = combine)
            // A device that joins an existing history also uses its key from now on.
            fileKey?.let { graph.sync.keys.add(it, makePrimary = relation == Relation.JOIN) }
            sync = null
            ImportStep.Imported(result)
        }
    }

    fun restore(keepDeletions: Boolean) {
        val staged = backup ?: return
        work {
            val fresh = graph.learnerDatabase.dao().eventCount() == 0
            val result = graph.sync.backups.restore(staged, keepDeletions)
            fileKey?.let { graph.sync.keys.add(it, makePrimary = fresh) }
            backup = null
            ImportStep.Restored(result)
        }
    }

    fun undoRestore() = work {
        graph.sync.backups.undoRestore()
        ImportStep.Undone
    }

    fun startOver() {
        release()
        source = null
        _step.value = ImportStep.Choose
    }

    override fun onCleared() = release()

    private fun release() {
        backup?.let { graph.sync.backups.discard(it) }
        backup = null
        sync = null
    }

    private fun findKey(keyId: String): RecoveryKey? = graph.sync.keys.find(keyId).also { fileKey = it }

    private fun input(uri: Uri): InputStream =
        graph.app.contentResolver.openInputStream(uri) ?: throw IOException("The file couldn't be opened")

    private fun work(action: suspend () -> ImportStep) {
        if (_step.value is ImportStep.Working) return
        _step.value = ImportStep.Working
        viewModelScope.launch {
            _step.value = try {
                withContext(Dispatchers.IO) { action() }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                ImportStep.Failed(failureMessage(e))
            }
        }
    }
}
