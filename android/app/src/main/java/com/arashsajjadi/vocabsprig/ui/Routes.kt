package com.arashsajjadi.vocabsprig.ui

import kotlinx.serialization.Serializable

/* Typed destinations. Arguments are stable ids, never content. */

@Serializable object WelcomeRoute
@Serializable object GoalRoute
@Serializable object PlanRoute
@Serializable object RoutineRoute
@Serializable object PlacementRoute
@Serializable object DeviceSetupRoute
@Serializable data class FirstPlanRoute(val theme: String? = null)

@Serializable object TodayRoute
@Serializable object LearnRoute
@Serializable object LibraryRoute
@Serializable object ProgressRoute

@Serializable data class SessionRoute(val sessionId: String)
@Serializable data class SessionEndRoute(val sessionId: String)
@Serializable data class SenseRoute(val senseId: String)
@Serializable object SettingsRoute
@Serializable object AboutRoute
@Serializable object NoticesRoute
@Serializable data class DocumentRoute(val file: String)
@Serializable object DiagnosticsRoute
@Serializable object SourcesRoute
@Serializable object AddSourceRoute
@Serializable data class CollectionRoute(val collectionId: String)
@Serializable data class EntryRoute(val entryId: String)
@Serializable data class SentenceRoute(val senseId: String? = null)
@Serializable object TutorModelRoute
@Serializable object SpeechPacksRoute
@Serializable data class PronunciationRoute(val senseId: String)
