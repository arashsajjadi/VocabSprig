package com.arashsajjadi.vocabsprig.ui.progress

import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavHostController
import androidx.navigation.compose.composable
import androidx.navigation.toRoute
import com.arashsajjadi.vocabsprig.AppGraph
import com.arashsajjadi.vocabsprig.learning.Channel
import com.arashsajjadi.vocabsprig.learning.Skill
import com.arashsajjadi.vocabsprig.reports.ReportChoice
import com.arashsajjadi.vocabsprig.reports.ReportRange
import com.arashsajjadi.vocabsprig.ui.ProgressRoute
import kotlinx.serialization.Serializable

/** Details for the range and filters chosen on the Progress screen. */
@Serializable
data class ProgressDetailsRoute(
    val range: String,
    val profile: String? = null,
    val collection: String? = null,
    val topic: String? = null,
    /** Enum names, so the arguments stay plain strings. */
    val channel: String? = null,
    val skill: String? = null,
)

@Serializable object MotivationRoute

/** U20 and U21, registered together so the root only needs one call. */
fun NavGraphBuilder.progressDestinations(graph: AppGraph, nav: NavHostController, actions: ProgressActions) {
    composable<ProgressRoute> {
        ProgressScreen(
            graph, actions,
            onDetails = { range, choice ->
                nav.navigate(
                    ProgressDetailsRoute(
                        range.code, choice.profileId, choice.collectionId, choice.topicId,
                        choice.channel?.name, choice.skill?.name,
                    ),
                )
            },
            onMotivation = { nav.navigate(MotivationRoute) },
        )
    }
    composable<ProgressDetailsRoute> { entry ->
        val route = entry.toRoute<ProgressDetailsRoute>()
        val choice = ReportChoice(
            route.profile, route.collection, route.topic,
            route.channel?.let(Channel::valueOf), route.skill?.let(Skill::valueOf),
        )
        ReportDetailsScreen(graph, ReportRange.parse(route.range), choice, actions)
    }
    composable<MotivationRoute> { MotivationScreen(graph, actions) }
}
