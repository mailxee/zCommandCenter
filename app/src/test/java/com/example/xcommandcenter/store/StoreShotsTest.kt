package com.example.xcommandcenter.store

import android.graphics.Bitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import com.example.xcommandcenter.MainActivity
import org.junit.Assume.assumeTrue
import com.example.xcommandcenter.domain.ItemRef
import com.example.xcommandcenter.domain.ItemType
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** Pictures of the app for the Play listing, saved only when a build/store-shots folder is there. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w360dp-h640dp-xxhdpi")
class StoreShotsTest {
    private val out = File("build/store-shots")

    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    private fun settle() {
        repeat(40) { compose.mainClock.advanceTimeBy(100); org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle(); Thread.sleep(50) }
        compose.waitForIdle()
    }

    private fun shot(name: String) {
        compose.waitForIdle()
        settle()
        val bmp = compose.onRoot().captureToImage().asAndroidBitmap()
        File(out, "$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun tap(text: String) {
        compose.onAllNodesWithText(text)[0].performClick()
    }

    private fun app() = compose.activity.application as com.example.xcommandcenter.XCommandCenterApp

    private fun back() {
        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.waitForIdle()
    }

    @Test
    fun shots() {
        assumeTrue(out.isDirectory)
        shot("01-schedule")
        tap("Plans"); shot("02-plans")
        tap("Tasks"); shot("03-tasks")
        tap("Habits"); shot("04-habits")
        tap("Think"); shot("05-ideas")
        kotlinx.coroutines.runBlocking {
            val repo = app().container.revisionRepository
            repo.addSet(ItemRef(ItemType.IDEA, 1))
            repo.addSet(ItemRef(ItemType.IDEA, 11))
        }
        tap("Revise"); shot("06-revise")
        app().container.linkRepository.showNetwork(ItemRef(ItemType.IDEA, 11)); compose.waitForIdle()
        compose.onNodeWithContentDescription("Map of links").performClick(); shot("07-map")
        back()
        app().container.linkRepository.exitLinkMode()
        tap("Revise"); tap("Start review"); repeat(2) { settle() }; tap("Show answer"); shot("09-review")
        back()
        tap("Ideas"); compose.onAllNodesWithText("Live deliberately", substring = true, useUnmergedTree = true)[0].performClick(); shot("08-idea")
    }
}
