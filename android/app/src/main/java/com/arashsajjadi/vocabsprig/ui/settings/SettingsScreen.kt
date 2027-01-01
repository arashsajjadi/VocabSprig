package com.arashsajjadi.vocabsprig.ui.settings

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.arashsajjadi.vocabsprig.AppGraph
import com.arashsajjadi.vocabsprig.R
import com.arashsajjadi.vocabsprig.data.Settings
import com.arashsajjadi.vocabsprig.data.ThemeMode
import com.arashsajjadi.vocabsprig.ui.common.NavRow
import com.arashsajjadi.vocabsprig.ui.common.ScreenColumn
import com.arashsajjadi.vocabsprig.ui.common.SwitchRow
import com.arashsajjadi.vocabsprig.ui.common.loadOnResume
import com.arashsajjadi.vocabsprig.ui.tutor.checkerSummary
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Six rows. Everything else is asked where it is used. */
@Composable
fun SettingsScreen(
    graph: AppGraph,
    onGoal: () -> Unit,
    onSentenceFeedback: () -> Unit,
    onSync: () -> Unit,
    onAbout: () -> Unit,
) {
    val settings by graph.settings.flow.collectAsStateWithLifecycle(Settings())
    val scope = rememberCoroutineScope()
    val dark = when (settings.theme) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }

    val checker by loadOnResume { withContext(Dispatchers.IO) { checkerSummary(graph.tutor.service.status()) } }

    ScreenColumn {
        NavRow("My learning goal", onGoal, icon = R.drawable.ic_setting_goal)
        // Follows the phone until it is switched here.
        SwitchRow(
            "Dark mode", dark,
            { on -> scope.launch { graph.settings.update { it.copy(theme = if (on) ThemeMode.DARK else ThemeMode.LIGHT) } } },
            icon = R.drawable.ic_setting_dark,
        )
        DailyReminder(graph)
        NavRow("AI sentence checker", onSentenceFeedback, detail = checker, icon = R.drawable.ic_setting_feedback)
        NavRow("Sync & backup", onSync, icon = R.drawable.ic_setting_sync)
        NavRow("About", onAbout, icon = R.drawable.ic_setting_about)
    }
}
