package com.arashsajjadi.vocabsprig.sync

import android.app.ActivityManager
import android.os.Build
import com.arashsajjadi.vocabsprig.AppGraph
import com.arashsajjadi.vocabsprig.data.content.ContentDatabase
import com.arashsajjadi.vocabsprig.sync.backup.BackupService
import com.arashsajjadi.vocabsprig.sync.erase.DataControls
import com.arashsajjadi.vocabsprig.sync.keys.KeyRing
import com.arashsajjadi.vocabsprig.sync.keys.KeystoreSecretBox
import com.arashsajjadi.vocabsprig.sync.nearby.BluetoothLink
import com.arashsajjadi.vocabsprig.sync.nearby.PeerIdentity
import com.arashsajjadi.vocabsprig.sync.nearby.PeerSession
import com.arashsajjadi.vocabsprig.sync.share.IncomingFiles
import com.arashsajjadi.vocabsprig.sync.share.TransferFiles
import com.arashsajjadi.vocabsprig.speech.SpeechService
import com.arashsajjadi.vocabsprig.tutor.TutorModule
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

/** Moving, protecting and deleting learner data, created on first use like the rest of the graph. */
class SyncModule(private val graph: AppGraph) {
    private val app = graph.app
    private val privateDirectory by lazy { File(app.noBackupFilesDir, "sync") }

    private val environment by lazy {
        ExchangeEnvironment(
            appVersion = app.packageManager.getPackageInfo(app.packageName, 0).versionName.orEmpty(),
            contentVersion = {
                withContext(Dispatchers.IO) {
                    app.assets.open(ContentDatabase.VERSION_PATH).bufferedReader().use { it.readText().trim() }
                }
            },
            deviceName = { "${Build.MANUFACTURER.replaceFirstChar(Char::uppercase)} ${Build.MODEL}" },
            knownSenses = ::knownSenses,
        )
    }

    val keys by lazy { KeyRing(File(privateDirectory, "keys.json"), KeystoreSecretBox()) }
    val engine by lazy {
        SyncEngine(
            graph.learnerDatabase, graph.store, graph.clock, environment,
            onJoined = { graph.reminderPrefs.update { it.copy(primaryDevice = false) } },
        ) { backups.discardSafetyCopy() }
    }
    val backups by lazy {
        BackupService(
            app, graph.learnerDatabase, graph.store, graph.clock, environment,
            readSettings = { graph.settings.current() },
            updateSettings = { graph.settings.update(it) },
        )
    }
    val data by lazy {
        DataControls(graph.learnerDatabase, graph.store, ::wipeOutsideDatabase, { backups.discardSafetyCopy() }) {
            app.getSystemService(ActivityManager::class.java).clearApplicationUserData()
        }
    }
    val files by lazy { TransferFiles(app, graph.clock) }
    val incoming = IncomingFiles()
    val bluetooth by lazy { BluetoothLink(app) }
    val nearby by lazy {
        PeerSession(
            engine, graph.learnerDatabase, keys, { PeerIdentity.fromKeystore() }, graph.clock,
            File(privateDirectory, "nearby"),
        )
    }

    private val cleaned = AtomicBoolean()

    /**
     * Leftovers of interrupted transfers and expired safety copies. Once per process: later, a file being
     * reviewed may be staged there.
     */
    suspend fun cleanUp() = withContext(Dispatchers.IO) {
        if (!cleaned.compareAndSet(false, true)) return@withContext
        File(privateDirectory, "nearby").deleteRecursively()
        backups.cleanUp()
        files.cleanUp()
    }

    private suspend fun wipeOutsideDatabase() = withContext(Dispatchers.IO) {
        keys.clear()
        PeerIdentity.destroy()
        graph.settings.clear()
        files.deleteAll()
        privateDirectory.deleteRecursively()
        // Tutor and speech model files and test results; threads are in the database already cleared.
        graph.releaseModels()
        File(app.noBackupFilesDir, TutorModule.DIRECTORY).deleteRecursively()
        File(app.noBackupFilesDir, SpeechService.DIRECTORY).deleteRecursively()
        Unit
    }

    /** Which of these meanings this installation can show, following content aliases. */
    private suspend fun knownSenses(ids: Collection<String>): Set<String> {
        val found = graph.content.senses(ids.toList()).keys
        return found + (ids - found).filter { graph.content.sense(it) != null }
    }
}
