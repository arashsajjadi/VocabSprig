package com.arashsajjadi.vocabsprig.download

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.workDataOf
import com.arashsajjadi.vocabsprig.AppGraph
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit

/** One file of a download: where it comes from and exactly what it must be. */
data class RemoteFile(val url: String, val bytes: Long, val sha256: String)

/** Something the learner can add: a sentence feedback model or a speech pack. */
data class Download(
    val id: String,
    /** The learner-facing name, such as "Balanced sentence feedback". */
    val name: String,
    val files: List<RemoteFile>,
    /** Space needed beyond the downloaded bytes, to unpack the files or for what the runtime builds from them. */
    val extraBytes: Long,
    /** Whether [file] is already installed, so it isn't fetched again. */
    val present: (RemoteFile) -> Boolean,
    /** Moves a verified file into place. */
    val adopt: suspend (RemoteFile, File) -> Unit,
) {
    val totalBytes: Long get() = files.sumOf { it.bytes }
}

/** Fetches a download's files into the app's private staging area and installs each one as it is verified. */
class DownloadJob(
    private val directory: File,
    private val http: HttpDownload,
    private val freeBytes: () -> Long = { directory.apply { mkdirs() }.usableSpace },
) {
    /** Bytes already on the phone: installed files and partly fetched ones. */
    fun done(download: Download): Long = download.files.sumOf { file ->
        if (download.present(file)) file.bytes else part(file).length().coerceAtMost(file.bytes)
    }

    /** Space still needed to finish [download]. */
    fun needed(download: Download): Long = download.totalBytes - done(download) + download.extraBytes

    suspend fun run(download: Download, progress: (Long) -> Unit) {
        val missing = download.files.filterNot(download.present)
        if (missing.isEmpty()) return
        val needed = needed(download)
        if (freeBytes() < needed) throw DownloadFailure.NoSpace(needed)
        for (file in missing) {
            val before = done(download) - part(file).length().coerceAtMost(file.bytes)
            val staging = part(file)
            try {
                http.fetch(file.url, file.bytes, file.sha256, staging) { progress(before + it) }
            } catch (failure: IOException) {
                // Storage that fills up shows as a failed write, or as a connection that seems to break.
                if (freeBytes() < MINIMUM_FREE) throw DownloadFailure.NoSpace(needed(download))
                throw failure
            }
            download.adopt(file, staging)
            staging.delete()
        }
    }

    /** Deletes what has been fetched of [download] but not installed. */
    fun discard(download: Download) {
        download.files.forEach { part(it).delete() }
    }

    fun hasPart(download: Download): Boolean = download.files.any { !download.present(it) && part(it).length() > 0 }

    fun part(file: RemoteFile) = File(directory, "${file.sha256}.part")

    private companion object {
        const val MINIMUM_FREE = 20L * 1024 * 1024
    }
}

/** Why a download did not finish, as the learner is told it. */
enum class DownloadProblem { NETWORK, UNAVAILABLE, CORRUPT, NO_SPACE, OTHER }

sealed interface TransferState {
    /** Waiting for a connection, or to try again. */
    /** Queued: for its first run, for a connection, or after a run that failed and will be repeated. */
    data class Waiting(val retrying: Boolean = false) : TransferState
    data class Running(val done: Long) : TransferState
    data class Failed(val problem: DownloadProblem) : TransferState
}

/** Starts, stops and reports downloads. */
interface Transfers {
    fun start(id: String)
    fun cancel(id: String)

    /** Forgets a failure, so a later look doesn't report it again. */
    fun clear(id: String)
    fun states(): Flow<Map<String, TransferState>>
}

/**
 * Downloads as WorkManager work: they wait for a connection, carry on in the background with a notification,
 * and resume from the bytes already fetched after an interruption or a restart.
 */
class WorkTransfers(private val context: Context) : Transfers {
    private val work: WorkManager get() = WorkManager.getInstance(context)
    private val cleared = MutableStateFlow(emptySet<String>())

    override fun start(id: String) {
        cleared.update { it - id }
        val request = OneTimeWorkRequestBuilder<DownloadWorker>()
            .setInputData(workDataOf(DownloadWorker.KEY_ID to id))
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, BACKOFF_SECONDS, TimeUnit.SECONDS)
            .addTag(TAG)
            .addTag(PREFIX + id)
            .build()
        work.enqueueUniqueWork(PREFIX + id, ExistingWorkPolicy.KEEP, request)
    }

    override fun cancel(id: String) {
        work.cancelUniqueWork(PREFIX + id)
    }

    override fun clear(id: String) {
        cleared.update { it + id }
    }

    override fun states(): Flow<Map<String, TransferState>> = kotlinx.coroutines.flow.combine(
        work.getWorkInfosByTagFlow(TAG).map { infos -> infos.mapNotNull(::state).toMap() },
        cleared,
    ) { states, hidden -> states.filterNot { (id, state) -> state is TransferState.Failed && id in hidden } }

    private fun state(info: WorkInfo): Pair<String, TransferState>? {
        val id = info.tags.firstOrNull { it.startsWith(PREFIX) }?.removePrefix(PREFIX) ?: return null
        val state = when (info.state) {
            WorkInfo.State.ENQUEUED, WorkInfo.State.BLOCKED -> TransferState.Waiting(retrying = info.runAttemptCount > 0)
            WorkInfo.State.RUNNING -> TransferState.Running(info.progress.getLong(DownloadWorker.KEY_DONE, -1))
            WorkInfo.State.FAILED -> TransferState.Failed(
                info.outputData.getString(DownloadWorker.KEY_PROBLEM)
                    ?.let { name -> DownloadProblem.entries.firstOrNull { it.name == name } } ?: DownloadProblem.OTHER,
            )
            WorkInfo.State.SUCCEEDED, WorkInfo.State.CANCELLED -> return null
        }
        return id to state
    }

    private companion object {
        const val TAG = "download"
        const val PREFIX = "download:"
        const val BACKOFF_SECONDS = 20L
    }
}

/** Everything the app downloads: the files, where they are staged, and the work that fetches them. */
class Downloads(
    private val graph: AppGraph,
    val transfers: Transfers = WorkTransfers(graph.app),
    http: HttpDownload = HttpDownload(),
) {
    val job = DownloadJob(File(graph.app.noBackupFilesDir, DIRECTORY), http)
    private val _finished = MutableStateFlow(0)

    /** Counts downloads installed since the app started, so screens can look again. */
    val finished: StateFlow<Int> = _finished.asStateFlow()

    fun resolve(id: String): Download? = when {
        id.startsWith(MODEL_PREFIX) -> graph.tutor.download(id.removePrefix(MODEL_PREFIX))
        id.startsWith(SPEECH_PREFIX) -> graph.speech.download(id.removePrefix(SPEECH_PREFIX))
        else -> null
    }

    suspend fun perform(download: Download, progress: (Long) -> Unit) {
        job.run(download, progress)
        _finished.update { it + 1 }
    }

    /**
     * True when a download may cost money: on a network that charges for data, such as mobile data, or with none
     * at all, since a queued download starts on whatever connects first.
     */
    fun metered(): Boolean =
        !connected() || graph.app.getSystemService(ConnectivityManager::class.java)?.isActiveNetworkMetered == true

    /** False with no network at all. */
    fun connected(): Boolean =
        graph.app.getSystemService(ConnectivityManager::class.java)?.activeNetwork != null

    /** Whether a queued download can start now, rather than waiting for a connection. */
    fun online(): Boolean {
        val manager = graph.app.getSystemService(ConnectivityManager::class.java) ?: return false
        val capabilities = manager.getNetworkCapabilities(manager.activeNetwork) ?: return false
        return capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
    }

    fun discard(id: String) {
        transfers.cancel(id)
        transfers.clear(id)
        resolve(id)?.let(job::discard)
    }

    companion object {
        const val DIRECTORY = "downloads"
        const val MODEL_PREFIX = "model:"
        const val SPEECH_PREFIX = "speech:"
    }
}
