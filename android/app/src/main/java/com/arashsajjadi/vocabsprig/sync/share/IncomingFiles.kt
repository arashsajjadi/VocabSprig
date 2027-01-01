package com.arashsajjadi.vocabsprig.sync.share

import android.app.Activity
import android.content.ContentResolver
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import com.arashsajjadi.vocabsprig.MainActivity
import com.arashsajjadi.vocabsprig.VocabSprigApp
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** A file another app sent, waiting for the import screen. Nothing is read until that screen opens it. */
class IncomingFiles {
    private val waiting = MutableStateFlow<Uri?>(null)
    val pending: StateFlow<Uri?> = waiting.asStateFlow()

    fun offer(uri: Uri) {
        waiting.value = uri
    }

    fun take(): Uri? = waiting.value.also { waiting.value = null }
}

/**
 * The share and "Open with" target. It accepts only content URIs, hands the address to the app together with
 * the read grant and closes; the file is checked by its contents, so the sender's name and type are never
 * trusted.
 */
class IncomingFileActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val uri = sharedUri(intent)
        if (savedInstanceState == null && uri != null && uri.scheme == ContentResolver.SCHEME_CONTENT) {
            (application as VocabSprigApp).graph.sync.incoming.offer(uri)
            startActivity(
                Intent(this, MainActivity::class.java).setData(uri).addFlags(
                    Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or
                        Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_GRANT_READ_URI_PERMISSION,
                ),
            )
        }
        finish()
    }

    @Suppress("DEPRECATION") // The typed getter needs Android 13.
    private fun sharedUri(intent: Intent): Uri? = when {
        intent.action == Intent.ACTION_VIEW -> intent.data
        intent.action != Intent.ACTION_SEND -> null
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU ->
            intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
        else -> intent.getParcelableExtra(Intent.EXTRA_STREAM)
    }
}
