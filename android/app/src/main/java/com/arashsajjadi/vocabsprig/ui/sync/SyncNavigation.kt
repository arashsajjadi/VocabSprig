package com.arashsajjadi.vocabsprig.ui.sync

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavDestination
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavHostController
import androidx.navigation.compose.composable
import com.arashsajjadi.vocabsprig.AppGraph
import com.arashsajjadi.vocabsprig.ui.GoalRoute
import com.arashsajjadi.vocabsprig.ui.SettingsRoute
import com.arashsajjadi.vocabsprig.ui.TodayRoute
import com.arashsajjadi.vocabsprig.ui.WelcomeRoute
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable

@Serializable object DevicesRoute
@Serializable object NearbyRoute
@Serializable object ImportRoute
@Serializable object DataRoute
@Serializable object JoinRoute

/** Opens the import screen for a file another app sent, and clears leftovers once per start. */
@Composable
fun SyncEffects(graph: AppGraph, nav: NavHostController, entry: NavBackStackEntry?) {
    val incoming by graph.sync.incoming.pending.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { graph.sync.cleanUp() }
    LaunchedEffect(incoming, entry) {
        val destination = entry?.destination ?: return@LaunchedEffect
        if (incoming != null && !destination.hasRoute(ImportRoute::class)) nav.navigate(ImportRoute)
    }
}

/** The titles of these screens, or null for any other. */
fun syncTitle(destination: NavDestination): String? = when {
    destination.hasRoute(DevicesRoute::class) -> "Devices and sync"
    destination.hasRoute(NearbyRoute::class) -> "Sync nearby"
    destination.hasRoute(ImportRoute::class) -> "Import"
    destination.hasRoute(DataRoute::class) -> "Backup and erase"
    destination.hasRoute(JoinRoute::class) -> "Restore or join"
    else -> null
}

fun NavGraphBuilder.syncDestinations(graph: AppGraph, nav: NavHostController, scope: CoroutineScope) {
    composable<DevicesRoute> {
        DevicesScreen(
            graph,
            onNearby = { nav.navigate(NearbyRoute) },
            onImport = { nav.navigate(ImportRoute) },
            onBackup = { nav.navigate(DataRoute) },
            onReminders = { if (!nav.popBackStack(SettingsRoute, inclusive = false)) nav.navigate(SettingsRoute) },
        )
    }
    composable<NearbyRoute> { NearbyScreen(graph) { scope.launch { finish(graph, nav) } } }
    composable<ImportRoute> {
        ImportScreen(graph, onDone = { scope.launch { finish(graph, nav) } }, onClose = { nav.popBackStack() })
    }
    composable<DataRoute> { DataScreen(graph) { nav.navigate(ImportRoute) } }
    composable<JoinRoute> { JoinScreen(onImport = { nav.navigate(ImportRoute) }, onNearby = { nav.navigate(NearbyRoute) }) }
}

/**
 * After an exchange or restore. Someone who was still setting up goes to Today once the history brings a
 * goal, or to choosing one otherwise.
 */
private suspend fun finish(graph: AppGraph, nav: NavHostController) {
    val settingUp = runCatching { nav.getBackStackEntry<WelcomeRoute>() }.isSuccess
    when {
        !settingUp -> if (!nav.popBackStack()) nav.navigate(TodayRoute) { popUpTo(0) }
        graph.store.activeGoal() != null -> {
            graph.settings.update { it.copy(onboarded = true) }
            nav.navigate(TodayRoute) { popUpTo(0) }
        }
        else -> {
            // Choosing a goal finishes setting up, as it does for someone starting fresh.
            graph.settings.update { it.copy(onboarded = false) }
            nav.navigate(GoalRoute)
        }
    }
}
