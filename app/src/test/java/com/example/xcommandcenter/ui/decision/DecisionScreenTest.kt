package com.example.xcommandcenter.ui.decision

import android.content.Context
import android.graphics.Bitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.lifecycle.SavedStateHandle
import androidx.test.core.app.ApplicationProvider
import com.example.xcommandcenter.XCommandCenterApp
import com.example.xcommandcenter.domain.DecisionStatus
import com.example.xcommandcenter.ui.navigation.Routes
import com.example.xcommandcenter.ui.theme.AppTheme
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * A decision made on its page (§2.105): written, weighed, chosen and decided, which keeps it as
 * it was. With build/decision-shots made, each step is saved as a picture.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w400dp-h2600dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class DecisionScreenTest {
    @get:Rule val compose = createComposeRule()

    private val c = (ApplicationProvider.getApplicationContext<Context>() as XCommandCenterApp).container

    private fun model(id: Long) = DecisionDetailViewModel(
        SavedStateHandle(mapOf(Routes.ARG_ID to id)), c.decisionRepository, c.linkRepository, c.tagRepository, c.itemCardSource, c.reminderRepository,
    )

    private fun field(label: String) = compose.onNode(hasSetTextAction() and hasText(label))

    @Test
    fun aDecisionIsWeighedDecidedAndThenKeptAsItWas() {
        val vm = model(0)
        compose.setContent { AppTheme { DecisionDetailScreen(onBack = {}, onOpen = {}, onCreateTask = {}, onRevisited = {}, viewModel = vm) } }
        field("What are you deciding?").performTextReplacement("Take the job in Lahore?")
        field("Option 1").performTextReplacement("Stay")
        field("Option 2").performTextReplacement("Move")
        compose.onNodeWithText("Only two options?", substring = true).assertExistsSafely()
        compose.onNodeWithText("Weigh on criteria").performScrollTo().performClick()
        field("Criterion").performTextReplacement("Family")
        compose.waitForIdle()
        // Move scores 5 on Family, Stay 2.
        vm.score(vm.options[0].key, vm.criteria[0].key, 2)
        vm.score(vm.options[1].key, vm.criteria[0].key, 5)
        compose.waitForIdle()
        compose.onNodeWithText("Score 100% · highest").assertExistsSafely()
        compose.onAllNodesWithText("Choose")[1].performScrollTo().performClick()
        field("Why this option").performScrollTo().performTextReplacement("Closer to family")
        shoot("1-open")

        compose.onNodeWithText("Decide").performScrollTo().performClick()
        compose.onNode(hasText("Decide") and androidx.compose.ui.test.hasAnyAncestor(androidx.compose.ui.test.isDialog())).performClick()
        repeat(50) {
            if (vm.itemId.value != 0L && vm.frozen) return@repeat
            Thread.sleep(100)
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
            compose.waitForIdle()
        }
        check(vm.itemId.value != 0L && vm.frozen) { "not decided: id ${vm.itemId.value}, status ${vm.decision.status}, message ${vm.message}" }
        val stored = runBlocking { c.decisionRepository.get(vm.itemId.value)!! }
        assertEquals(DecisionStatus.DECIDED, stored.status)
        assertEquals(1, stored.chosen)
        assertEquals("Closer to family", stored.reasons)
        compose.onNodeWithText("Move", substring = false).assertExistsSafely()
        // What was thought then is no longer a field.
        assertEquals(0, compose.onAllNodes(hasSetTextAction() and hasText("Why this option")).fetchSemanticsNodes().size)
        shoot("2-decided")
    }

    private fun androidx.compose.ui.test.SemanticsNodeInteraction.assertExistsSafely() = assertExists()

    private fun shoot(name: String) {
        val dir = File("build/decision-shots").takeIf { it.isDirectory } ?: return
        val bitmap = compose.onRoot().captureToImage().asAndroidBitmap()
        File(dir, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
}
