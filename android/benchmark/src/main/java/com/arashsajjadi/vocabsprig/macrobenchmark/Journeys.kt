package com.arashsajjadi.vocabsprig.macrobenchmark

import androidx.benchmark.macro.MacrobenchmarkScope
import androidx.test.uiautomator.By
import androidx.test.uiautomator.BySelector
import androidx.test.uiautomator.Direction
import androidx.test.uiautomator.StaleObjectException
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.UiObject2
import androidx.test.uiautomator.Until
import java.util.regex.Pattern

const val PACKAGE = "com.arashsajjadi.vocabsprig.benchmark"
private const val WAIT_MS = 5_000L
private const val MAX_SWIPES = 8
private const val SWIPE_STEPS = 100
private const val SETTLE_MS = 800L

/** Something Today shows once its data has loaded. */
val TODAY_CONTENT: BySelector = By.text(
    Pattern.compile(
        "Set a goal|Continue|Start the first lesson|Start lesson|Continue learning|Study a little more|" +
            "Nothing to study right now",
    ),
)

/**
 * The visible object with this text, swiping up to reach it. Compose lists report the end of a scroll
 * unreliably, so this swipes a fixed number of times rather than trusting UiObject2.scrollUntil.
 */
fun UiDevice.find(text: String): UiObject2? {
    wait(Until.findObject(By.text(text)), 1_500)?.let { return it }
    repeat(MAX_SWIPES) {
        swipe(displayWidth / 2, displayHeight * 3 / 4, displayWidth / 2, displayHeight / 4, SWIPE_STEPS)
        // A tap on a list that is still flinging only stops the fling, so let it come to rest.
        Thread.sleep(SETTLE_MS)
        wait(Until.findObject(By.text(text)), 500)?.let { return it }
    }
    return null
}

fun UiDevice.tap(text: String): Boolean = find(text) != null && clickWhenShown(By.text(text))

/** Taps what matches [selector], looking again when the screen redrew between finding and tapping. */
fun UiDevice.clickWhenShown(selector: BySelector): Boolean {
    repeat(3) {
        val found = wait(Until.findObject(selector), WAIT_MS) ?: return false
        try {
            found.click()
            waitForIdle()
            return true
        } catch (redrawn: StaleObjectException) {
            Thread.sleep(SETTLE_MS)
        }
    }
    return false
}

/**
 * Taps [text] and waits until the next screen shows [then] and [leaving] has gone, so the next step cannot
 * hit the old screen while it fades out.
 */
private fun UiDevice.step(text: String, leaving: String, then: String) {
    check(tap(text)) { "no \"$text\" on screen" }
    check(wait(Until.hasObject(By.text(then)), WAIT_MS)) { "\"$text\" did not lead to \"$then\"" }
    check(wait(Until.gone(By.text(leaving)), WAIT_MS)) { "\"$leaving\" stayed after \"$text\"" }
}

/** Walks through first-run setup when it is showing, so journeys start on Today. */
fun MacrobenchmarkScope.finishSetup() {
    startActivityAndWait()
    val first = device.wait(Until.findObject(By.text(Pattern.compile("Get started|Library"))), WAIT_MS)
    if (first?.text != "Get started") return
    device.step("Get started", leaving = "Get started", then = "IELTS Academic")
    check(device.tap("IELTS Academic")) { "no goal to choose" }
    device.step("Continue", leaving = "IELTS Academic", then = "Your plan")
    device.step("Save plan", leaving = "Save plan", then = "Your day")
    device.step("Set up later", leaving = "Set up later", then = "Your phone")
    device.step("Continue", leaving = "Your phone", then = "Library")
}

/** Starts a lesson and works through its first items, saying "I don't know" to the checks. */
fun MacrobenchmarkScope.shortLesson(items: Int = 12) {
    device.tap("Today")
    // A profile run repeats the journey, so Today may offer the lesson it paused last time.
    check(device.clickWhenShown(TODAY_CONTENT)) { "no lesson to start" }
    device.wait(Until.findObject(By.text("Start lesson")), 2_000)?.click() // The first lesson shows its plan first.
    val advance = By.text(Pattern.compile("I don't know|Show the meaning|Continue|I already know this|Skip"))
    repeat(items) { device.clickWhenShown(advance) }
    device.pressBack()
    device.tap("Pause")
}

fun MacrobenchmarkScope.browse() {
    device.tap("Library")
    device.findObject(By.scrollable(true))?.let {
        it.setGestureMargin(device.displayWidth / 5)
        it.fling(Direction.DOWN)
        it.fling(Direction.DOWN)
    }
    device.tap("Progress")
    device.findObject(By.scrollable(true))?.fling(Direction.DOWN)
    device.tap("Learn")
    device.tap("Today")
}
