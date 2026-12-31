package com.arashsajjadi.vocabsprig.ui.about

import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.platform.LocalContext
import com.arashsajjadi.vocabsprig.ui.common.LoadingState
import com.arashsajjadi.vocabsprig.ui.common.ScreenColumn
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
fun NoticesScreen() {
    val context = LocalContext.current
    val text by produceState<String?>(null) {
        value = withContext(Dispatchers.IO) {
            context.assets.open("notices/THIRD_PARTY_NOTICES.md").bufferedReader().use { it.readText() }
        }
    }
    val notices = text ?: return LoadingState()
    ScreenColumn {
        SelectionContainer { Text(notices, style = MaterialTheme.typography.bodyMedium) }
    }
}
