package com.example.xcommandcenter.pi

import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class MainActivityTest {
    @get:Rule
    val rule = createAndroidComposeRule<MainActivity>()

    @Test
    fun opensAndShowsTheSetupGuide() {
        rule.onNodeWithText("Manage Everything Pi").assertExists()
        rule.onNodeWithText("Send now").assertExists()
        rule.onNodeWithText("Share the Pi viewer").performScrollTo().assertExists()
    }
}
