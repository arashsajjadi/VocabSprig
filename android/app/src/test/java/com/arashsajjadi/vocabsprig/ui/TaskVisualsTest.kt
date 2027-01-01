package com.arashsajjadi.vocabsprig.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import com.arashsajjadi.vocabsprig.VocabSprigApp
import com.arashsajjadi.vocabsprig.data.ThemeMode
import com.arashsajjadi.vocabsprig.exercises.ChartKind
import com.arashsajjadi.vocabsprig.exercises.Exercise
import com.arashsajjadi.vocabsprig.exercises.ExerciseType
import com.arashsajjadi.vocabsprig.ui.session.PassageTable
import com.arashsajjadi.vocabsprig.ui.session.PassageText
import com.arashsajjadi.vocabsprig.ui.session.ScenePictures
import com.arashsajjadi.vocabsprig.ui.session.TaskChart
import com.arashsajjadi.vocabsprig.ui.session.passageParts
import com.arashsajjadi.vocabsprig.ui.session.sceneResource
import com.arashsajjadi.vocabsprig.ui.theme.VocabSprigTheme
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Description tasks show original pictures and charts, each also said in words. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h891dp")
class TaskVisualsTest {
    @get:Rule
    val compose = createComposeRule()

    private val graph = ApplicationProvider.getApplicationContext<VocabSprigApp>().graph

    private val tasks: List<Exercise> by lazy {
        runBlocking {
            listOf(
                ExerciseType.SITUATIONAL_RESPONSE, ExerciseType.CONVERSATION, ExerciseType.PARAGRAPH, ExerciseType.PRESENTATION,
            ).flatMap { graph.content.byType(it) }
        }
    }

    @Test
    fun everyPictureAndChartInTheCatalogueCanBeShown() {
        val pictures = tasks.flatMap { it.payload.images }
        assertEquals(15, pictures.toSet().size)
        assertTrue(pictures.all { sceneResource(it) != null })
        assertTrue(tasks.filter { it.payload.images.isNotEmpty() }.all { !it.payload.sceneDescription.isNullOrBlank() })
        assertEquals(ChartKind.entries.toSet(), tasks.mapNotNull { it.payload.chart?.kind }.toSet())
    }

    @Test
    fun aPictureIsAlsoAvailableInWordsAndChartsCarryTheirFigures() {
        val pair = tasks.first { it.payload.images.size == 2 }.payload
        val charts = ChartKind.entries.map { kind -> tasks.first { it.payload.chart?.kind == kind }.payload.chart!! }
        compose.setContent {
            VocabSprigTheme(ThemeMode.LIGHT) {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    ScenePictures(pair.images, pair.sceneDescription)
                    charts.forEach { TaskChart(it) }
                }
            }
        }
        compose.onNodeWithContentDescription("Picture A").assertIsDisplayed()
        compose.onNodeWithContentDescription("Picture B").assertExists()
        compose.onNodeWithText("Describe the picture in words").performScrollTo().performClick()
        compose.onNodeWithText(pair.sceneDescription!!).assertExists()
        val bar = charts.single { it.kind == ChartKind.BAR }
        compose.onNodeWithText("${bar.labels.first()}: $210").assertExists()
        val line = charts.single { it.kind == ChartKind.LINE }
        assertTrue(compose.onAllNodes(hasContentDescription("${line.labels.first()}: ", substring = true)).fetchSemanticsNodes().isNotEmpty())
        val process = charts.single { it.kind == ChartKind.PROCESS }
        compose.onNodeWithText("1. ${process.labels.first()}").assertExists()
        assertTrue(compose.onAllNodes(hasText("Hydro: 41%")).fetchSemanticsNodes().isNotEmpty())
    }

    @Test
    fun theDiagramInAReadingTaskIsDrawnAsATableThatNamesItsColumns() {
        val passage = runBlocking { graph.content.passage("vs.p.000076")!! }
        val parts = passageParts(passage.text)
        val table = parts.filterIsInstance<PassageTable>().single()
        assertEquals(listOf("Centre", "Northside", "Riverfront", "City Hall"), table.rows.first())
        assertTrue(parts.first() is String && parts.last() is String)
        compose.setContent {
            VocabSprigTheme(ThemeMode.LIGHT) { Column(Modifier.verticalScroll(rememberScrollState())) { PassageText(passage.text) } }
        }
        compose.onNodeWithContentDescription("Pool: Northside No, Riverfront Yes, City Hall Yes").assertExists()
    }
}
