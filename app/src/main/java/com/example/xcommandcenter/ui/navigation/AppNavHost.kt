package com.example.xcommandcenter.ui.navigation

import com.example.xcommandcenter.ui.person.PersonDetailScreen
import com.example.xcommandcenter.ui.idea.IdeaDetailScreen
import com.example.xcommandcenter.ui.revise.RevisionScreen
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.example.xcommandcenter.domain.ItemRef
import com.example.xcommandcenter.domain.ItemType
import com.example.xcommandcenter.ui.block.BlockDetailScreen
import com.example.xcommandcenter.ui.book.BookDetailScreen
import com.example.xcommandcenter.ui.book.ChapterDetailScreen
import com.example.xcommandcenter.ui.habit.HabitDetailScreen
import com.example.xcommandcenter.ui.home.HomeScreen
import com.example.xcommandcenter.ui.links.MapScreen
import com.example.xcommandcenter.ui.links.TidyScreen
import com.example.xcommandcenter.ui.note.NoteDetailScreen
import com.example.xcommandcenter.ui.plan.PlanDetailScreen
import com.example.xcommandcenter.ui.quote.QuoteDetailScreen
import com.example.xcommandcenter.ui.settings.SettingsScreen
import com.example.xcommandcenter.ui.settings.GlossaryScreen
import com.example.xcommandcenter.ui.settings.BinScreen
import com.example.xcommandcenter.ui.task.TaskDetailScreen

/**
 * @param openItem an item to open, e.g. from a tapped reminder; [onItemOpened] consumes it.
 * @param openSettings true to open Settings, e.g. from a failed backup's notification; [onSettingsOpened] consumes it.
 * @param sharedOutline a Word outline shared to the app, previewed on the home screen; [onSharedOutlineTaken] consumes it.
 */
@Composable
fun AppNavHost(
    openItem: ItemRef?,
    onItemOpened: () -> Unit,
    openSettings: Boolean = false,
    onSettingsOpened: () -> Unit = {},
    sharedOutline: android.net.Uri? = null,
    onSharedOutlineTaken: () -> Unit = {},
    navController: NavHostController = rememberNavController(),
) {
    val open: (ItemRef) -> Unit = { navController.navigate(Routes.item(it)) }
    val back: () -> Unit = { navController.popBackStack() }

    LaunchedEffect(openItem) {
        if (openItem != null) {
            navController.navigate(Routes.item(openItem)) { launchSingleTop = true }
            onItemOpened()
        }
    }

    LaunchedEffect(openSettings) {
        if (openSettings) {
            navController.navigate(Routes.SETTINGS) { launchSingleTop = true }
            onSettingsOpened()
        }
    }

    LaunchedEffect(sharedOutline) {
        if (sharedOutline != null) navController.popBackStack(Routes.HOME, inclusive = false)
    }

    NavHost(navController = navController, startDestination = Routes.HOME) {
        composable(Routes.HOME) {
            HomeScreen(
                onOpen = open,
                onCreate = { type -> navController.navigate(Routes.newItem(type)) },
                onCreateUnder = { type, parentId, link -> navController.navigate(Routes.newItem(type, parentId, link)) },
                onCreateBlock = { minute -> navController.navigate(Routes.newBlock(minute)) },
                onSettings = { navController.navigate(Routes.SETTINGS) },
                onMap = { root -> navController.navigate(Routes.map(root)) },
                onRevise = { setId, recall -> navController.navigate(Routes.revise(setId, if (recall) "RECALL" else "READ")) },
                onReadIdea = { navController.navigate(Routes.readIdea(it)) },
                onReadAt = { setId, at -> navController.navigate(Routes.revise(setId, "READ", at)) },
                sharedOutline = sharedOutline,
                onSharedOutlineTaken = onSharedOutlineTaken,
            )
        }
        composable(
            Routes.REVISE,
            arguments = listOf(
                navArgument(Routes.ARG_SET) { type = NavType.LongType; defaultValue = 0L },
                navArgument(Routes.ARG_MODE) { type = NavType.StringType; defaultValue = "READ" },
                navArgument(Routes.ARG_IDEA) { type = NavType.LongType; defaultValue = 0L },
                navArgument(Routes.ARG_AT) { type = NavType.StringType; defaultValue = "" },
            ),
        ) {
            RevisionScreen(onBack = back, onOpen = open)
        }
        composable(Routes.SETTINGS) {
            SettingsScreen(
                onBack = back,
                onTidy = { navController.navigate(Routes.tidy(null)) },
                onGlossary = { navController.navigate(Routes.GLOSSARY) },
                onBin = { navController.navigate(Routes.BIN) },
            )
        }
        composable(Routes.GLOSSARY) { GlossaryScreen(onBack = back) }
        composable(Routes.BIN) { BinScreen(onBack = back) }
        composable(
            Routes.MAP,
            arguments = listOf(
                navArgument(Routes.ARG_ROOT) { type = NavType.StringType; defaultValue = "" },
                navArgument(Routes.ARG_FOCUS) { type = NavType.StringType; defaultValue = "" },
            ),
        ) {
            MapScreen(onBack = back, onOpen = open, onTidy = { root -> navController.navigate(Routes.tidy(root)) })
        }
        composable(
            Routes.TIDY,
            arguments = listOf(navArgument(Routes.ARG_ROOT) { type = NavType.StringType; defaultValue = "" }),
        ) {
            TidyScreen(onBack = back, onShowOnMap = { root, focus -> navController.navigate(Routes.map(root, focus)) }, onOpen = open)
        }
        composable(
            Routes.ITEM,
            arguments = listOf(
                navArgument(Routes.ARG_TYPE) { type = NavType.StringType },
                navArgument(Routes.ARG_ID) { type = NavType.LongType },
                navArgument(Routes.ARG_PARENT) { type = NavType.LongType; defaultValue = 0L },
                navArgument(Routes.ARG_START) { type = NavType.IntType; defaultValue = -1 },
                navArgument(Routes.ARG_LINK) { type = NavType.StringType; defaultValue = "" },
            ),
        ) { entry ->
            val type = ItemType.valueOf(entry.arguments?.getString(Routes.ARG_TYPE) ?: ItemType.TASK.name)
            when (type) {
                ItemType.TASK -> TaskDetailScreen(onBack = back, onOpen = open)
                ItemType.HABIT -> HabitDetailScreen(onBack = back, onOpen = open)
                ItemType.PLAN -> PlanDetailScreen(
                    onBack = back,
                    onOpen = open,
                    onCreateChild = { parentId -> navController.navigate(Routes.newItem(ItemType.PLAN, parentId)) },
                    onCreateTask = { planId -> navController.navigate(Routes.newItem(ItemType.TASK, link = ItemRef(ItemType.PLAN, planId))) },
                )
                ItemType.NOTE -> NoteDetailScreen(
                    onBack = back,
                    onOpen = open,
                    onTurnedIntoIdea = { ref ->
                        // The note is gone: its page gives way to the idea's.
                        navController.popBackStack()
                        open(ref)
                    },
                )
                ItemType.BOOK -> BookDetailScreen(onBack = back, onOpen = open)
                ItemType.CHAPTER -> ChapterDetailScreen(onBack = back, onOpen = open)
                ItemType.QUOTE -> QuoteDetailScreen(onBack = back, onOpen = open)
                ItemType.BLOCK -> BlockDetailScreen(onBack = back, onOpen = open)
                ItemType.PERSON -> PersonDetailScreen(onBack = back, onOpen = open)
                ItemType.DECISION -> com.example.xcommandcenter.ui.decision.DecisionDetailScreen(
                    onBack = back,
                    onOpen = open,
                    onCreateTask = { id -> navController.navigate(Routes.newItem(ItemType.TASK, link = ItemRef(ItemType.DECISION, id))) },
                    onRevisited = { ref ->
                        // The new decision opens in this one's place; back goes to where this was opened from.
                        navController.popBackStack()
                        open(ref)
                    },
                )
                ItemType.IDEA -> IdeaDetailScreen(
                    onBack = back,
                    onOpen = open,
                    onCreateChild = { parentId -> navController.navigate(Routes.newItem(ItemType.IDEA, parentId)) },
                    onTurnedIntoNote = { ref ->
                        // The idea is gone: its page gives way to the note's.
                        navController.popBackStack()
                        open(ref)
                    },
                )
            }
        }
    }
}
