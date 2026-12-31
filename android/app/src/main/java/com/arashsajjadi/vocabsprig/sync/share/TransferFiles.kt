package com.arashsajjadi.vocabsprig.sync.share

import android.content.ClipData
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.FileProvider
import com.arashsajjadi.vocabsprig.data.AppClock
import com.arashsajjadi.vocabsprig.sync.format.TransferKind
import java.io.File

/** Its own class, so this provider can't merge with another library's FileProvider entry. */
class TransferFileProvider : FileProvider()

/** Temporary copies of encrypted files handed to other apps. */
class TransferFiles(private val context: Context, private val clock: AppClock) {
    private val directory = File(context.cacheDir, "exports")

    /** A new, empty place for a file called [title], made safe to use as a file name. */
    fun create(title: String, kind: TransferKind): File {
        val folder = File(directory, clock.nowMs().toString()).apply { mkdirs() }
        return File(folder, "${safeName(title)}.${kind.extension}")
    }

    fun uriFor(file: File): Uri = FileProvider.getUriForFile(context, "${context.packageName}$AUTHORITY", file)

    /**
     * A chooser that grants the receiving app read access to this one file only. Choosing an app says nothing
     * about whether the file arrives.
     */
    fun shareIntent(file: File, kind: TransferKind): Intent {
        val uri = uriFor(file)
        val send = Intent(Intent.ACTION_SEND)
            .setType(kind.mimeType)
            .putExtra(Intent.EXTRA_STREAM, uri)
            .putExtra(Intent.EXTRA_TITLE, file.name)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        // The chooser and the preview read through the clip data's grant.
        send.clipData = ClipData.newUri(context.contentResolver, file.name, uri)
        // Offering the file back to this app would only import what is already here.
        val own = arrayOf(ComponentName(context, IncomingFileActivity::class.java))
        return Intent.createChooser(send, null)
            .putExtra(Intent.EXTRA_EXCLUDE_COMPONENTS, own)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }

    /** Old copies are removed once whatever they were shared with has had a day to read them. */
    fun cleanUp() {
        directory.listFiles().orEmpty()
            .filter { folder -> clock.nowMs() - (folder.name.toLongOrNull() ?: 0) > KEPT_MS }
            .forEach { it.deleteRecursively() }
    }

    fun deleteAll() {
        directory.deleteRecursively()
    }

    companion object {
        const val AUTHORITY = ".transfers"
        private const val KEPT_MS = 24L * 60 * 60 * 1000
        private const val MAX_NAME = 60

        /** Keeps letters and digits in any script, spaces, dashes and underscores; never a path. */
        fun safeName(title: String): String = title
            .map { if (it.isLetterOrDigit() || it == ' ' || it == '-' || it == '_') it else ' ' }
            .joinToString("")
            .replace(Regex(" +"), " ")
            .trim()
            .take(MAX_NAME)
            .trim()
            .ifEmpty { "VocabSprig" }
    }
}
