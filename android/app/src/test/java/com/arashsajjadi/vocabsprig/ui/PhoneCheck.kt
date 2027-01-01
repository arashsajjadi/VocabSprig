package com.arashsajjadi.vocabsprig.ui

import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.test.onAllNodesWithText

/**
 * Waits for the setup screen and its checks of this phone. Their answers change its height, so a tap aimed
 * before they arrive can land where Continue used to be.
 */
fun ComposeTestRule.awaitPhoneCheck(timeoutMillis: Long) = waitUntil("the phone check is done", timeoutMillis) {
    fun shown(text: String) = onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()
    shown("Your phone") && !shown("Checking…") && !shown("Checking the offline voice…")
}
