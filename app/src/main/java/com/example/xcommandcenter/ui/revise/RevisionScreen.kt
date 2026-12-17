package com.example.xcommandcenter.ui.revise

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.activity.compose.BackHandler
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.OutlinedTextField
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberDrawerState
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.xcommandcenter.R
import com.example.xcommandcenter.data.repository.RevisionRepository
import com.example.xcommandcenter.domain.ItemRef
import com.example.xcommandcenter.domain.ItemType
import com.example.xcommandcenter.domain.Spaced
import com.example.xcommandcenter.ui.AppViewModelProvider
import com.example.xcommandcenter.ui.common.ItemCardData
import com.example.xcommandcenter.ui.common.kindColor
import com.example.xcommandcenter.ui.common.kindIcon
import com.example.xcommandcenter.ui.common.tabAccent
import com.example.xcommandcenter.ui.common.tabIcon
import com.example.xcommandcenter.ui.revise.RevisionViewModel.Mode
import com.example.xcommandcenter.ui.revise.RevisionViewModel.Move
import kotlinx.coroutines.launch
import java.time.LocalDate

/**
 * Revising (§2.86): one idea per screen, in full. Up and down go between levels, left and right
 * between ideas side by side, Next walks the set in reading order; linked items open as a summary
 * over it. Recall hides all but the title until shown, then asks how well it was remembered. Book
 * shows the set as one page.
 */
@Composable
fun RevisionScreen(
    onBack: () -> Unit,
    onOpen: (ItemRef) -> Unit,
    viewModel: RevisionViewModel = viewModel(factory = AppViewModelProvider.Factory),
) {
    val drawer = rememberDrawerState(DrawerValue.Closed)
    val scope = rememberCoroutineScope()
    val cards by viewModel.cardsByRef.collectAsStateWithLifecycle()
    val starred by viewModel.starred.collectAsStateWithLifecycle()
    val tree = viewModel.tree
    // Back closes the search, then steps back through the places read, then leaves (§2.98).
    val back: () -> Unit = {
        when {
            viewModel.searching -> viewModel.closeSearch()
            viewModel.canStepBack -> viewModel.stepBack()
            else -> onBack()
        }
    }
    BackHandler(enabled = viewModel.searching || viewModel.canStepBack) { back() }

    ModalNavigationDrawer(
        drawerState = drawer,
        gesturesEnabled = drawer.isOpen,
        drawerContent = {
            ModalDrawerSheet { if (tree != null) Outline(tree, viewModel.key, cards) { k -> viewModel.jump(k); scope.launch { drawer.close() } } }
        },
    ) {
        Scaffold(
            topBar = {
                TopAppBar(
                    title = {
                        Text(
                            when {
                                viewModel.ideaId != 0L -> "Starred · ${viewModel.title}"
                                viewModel.setId == 0L && viewModel.mode == Mode.RECALL -> viewModel.title
                                else -> "${viewModel.mode.label} · ${viewModel.title}"
                            },
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    },
                    navigationIcon = { IconButton(onClick = back) { Icon(painterResource(R.drawable.ic_arrow_back), contentDescription = "Back") } },
                    actions = {
                        if (viewModel.mode != Mode.RECALL && tree != null && !viewModel.searching) {
                            IconButton(onClick = viewModel::openSearch) { Icon(painterResource(R.drawable.ic_search), contentDescription = "Search") }
                        }
                        if (viewModel.mode != Mode.BOOK && tree != null) {
                            IconButton(onClick = { scope.launch { drawer.open() } }) { Icon(painterResource(R.drawable.ic_outline_tree), contentDescription = "Outline") }
                        }
                        viewModel.starTarget?.let { id ->
                            val on = id in starred
                            IconButton(onClick = { viewModel.toggleStar(id) }) {
                                Icon(
                                    painterResource(if (on) R.drawable.ic_star else R.drawable.ic_star_outline),
                                    contentDescription = if (on) "Unstar" else "Star",
                                )
                            }
                        }
                        if (viewModel.ideaId == 0L) ModeMenu(viewModel)
                    },
                )
            },
            bottomBar = { if (!viewModel.loading && !viewModel.searching) BottomControls(viewModel) },
        ) { padding ->
            Box(Modifier.fillMaxSize().padding(padding)) {
                when {
                    viewModel.loading -> CircularProgressIndicator(Modifier.align(Alignment.Center))
                    viewModel.searching && tree != null -> SearchView(tree, viewModel)
                    tree == null && viewModel.ideaId != 0L -> Empty("This idea is gone. It may be in the recycle bin.")
                    tree == null && viewModel.mode != Mode.RECALL -> Empty("This set's idea or note is gone. It may be in the recycle bin.")
                    viewModel.mode == Mode.BOOK && tree != null -> BookView(tree, viewModel)
                    viewModel.mode == Mode.RECALL && viewModel.position >= viewModel.queue.size -> ReviewDone(viewModel, onBack)
                    else -> Reader(viewModel)
                }
            }
        }
    }

    if (viewModel.trail.isNotEmpty()) SideTrip(viewModel, onOpen)
}

/** Searching the place shown and what is under it, or the whole set in Book (§2.98). */
@Composable
private fun SearchView(tree: RevisionRepository.Tree, viewModel: RevisionViewModel) {
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    val from = viewModel.searchFrom?.let { tree.nodes[it] }
    val results = viewModel.results
    Column(Modifier.fillMaxSize()) {
        OutlinedTextField(
            value = viewModel.query,
            onValueChange = viewModel::search,
            singleLine = true,
            placeholder = { Text(if (from == null || from.key == tree.root) "Search this set" else "Search under ${from.title}", maxLines = 1, overflow = TextOverflow.Ellipsis) },
            leadingIcon = { Icon(painterResource(R.drawable.ic_search), contentDescription = null) },
            trailingIcon = { IconButton(onClick = viewModel::closeSearch) { Icon(painterResource(R.drawable.ic_close), contentDescription = "Close search") } },
            shape = RoundedCornerShape(22.dp),
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp).focusRequester(focus),
        )
        when {
            viewModel.query.isBlank() -> Unit
            results.isEmpty() -> Empty("Nothing matches.")
            else -> LazyColumn(contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                items(results, key = { it.key }) { hit -> HitRow(hit, tree.nodes[hit.key]) { viewModel.pick(hit) } }
            }
        }
    }
}

/** A place found by a search: its title, the path above it and the line that matched (§2.98). */
@Composable
fun HitRow(hit: RevisionRepository.Hit, node: RevisionRepository.Node?, onClick: () -> Unit) {
    val accent = node?.let { nodeColor(it) } ?: hit.kind?.let { kindColor(it) } ?: MaterialTheme.colorScheme.onSurfaceVariant
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).clickable(onClick = onClick),
    ) {
        Row(Modifier.padding(horizontal = 12.dp, vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Icon(
                painterResource(node?.let { nodeIcon(it) } ?: hit.kind?.let { kindIcon(it) } ?: R.drawable.ic_post),
                contentDescription = null,
                tint = accent,
                modifier = Modifier.size(20.dp).padding(top = 2.dp),
            )
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                if (hit.path.isNotEmpty()) {
                    Text(hit.path.joinToString(" › "), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Text(hit.title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                hit.snippet?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis) }
            }
        }
    }
}

@Composable
private fun ModeMenu(viewModel: RevisionViewModel) {
    var open by remember { mutableStateOf(false) }
    Box {
        TextButton(onClick = { open = true }) { Text(viewModel.mode.label) }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            Mode.entries.filter { viewModel.setId != 0L || it == Mode.RECALL }.forEach { m ->
                DropdownMenuItem(
                    text = { Text(m.label) },
                    onClick = { open = false; viewModel.changeMode(m) },
                    leadingIcon = { if (m == viewModel.mode) Icon(painterResource(R.drawable.ic_check), contentDescription = null) },
                )
            }
        }
    }
}

@Composable
private fun Empty(text: String) {
    Box(Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
        Text(text, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** The colour of a place in the tree: its idea kind's, the Notes tab's, or plain for a note's point. */
@Composable
private fun nodeColor(node: RevisionRepository.Node): Color = when {
    node.kind != null -> kindColor(node.kind)
    node.ref?.type == ItemType.NOTE -> tabAccent(ItemType.NOTE)
    else -> MaterialTheme.colorScheme.onSurfaceVariant
}

private fun nodeIcon(node: RevisionRepository.Node): Int = when {
    node.kind != null -> kindIcon(node.kind)
    node.ref?.type == ItemType.NOTE -> tabIcon(ItemType.NOTE)
    else -> R.drawable.ic_post
}

private fun nodeLabel(node: RevisionRepository.Node): String = node.kind?.label ?: if (node.ref?.type == ItemType.NOTE) "Note" else "Point"

@Composable
private fun Reader(viewModel: RevisionViewModel) {
    val tree = viewModel.tree ?: return Empty("Nothing is due. New ideas come in tomorrow.")
    val key = viewModel.key ?: return
    val recall = viewModel.mode == Mode.RECALL
    val showAll = !recall || viewModel.revealed
    val linked by viewModel.linked.collectAsStateWithLifecycle()
    val density = LocalDensity.current
    // A fling up past the end goes down a level, one down past the top goes up (§2.86).
    val levels = remember(viewModel) {
        object : NestedScrollConnection {
            var pulled = 0f
            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                if (source == NestedScrollSource.UserInput) pulled += available.y
                return Offset.Zero
            }
            override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity {
                val far = with(density) { 90.dp.toPx() }
                if (viewModel.mode == Mode.READ) {
                    if (pulled < -far || available.y < -2500f) viewModel.down() else if (pulled > far || available.y > 2500f) viewModel.up()
                }
                pulled = 0f
                return Velocity.Zero
            }
        }
    }

    Column(Modifier.fillMaxSize()) {
        if (recall) {
            LinearProgressIndicator(
                progress = { if (viewModel.queue.isEmpty()) 0f else viewModel.position / viewModel.queue.size.toFloat() },
                modifier = Modifier.fillMaxWidth(),
            )
        }
        Breadcrumbs(tree, key, enabled = !recall) { viewModel.jump(it) }
        viewModel.back.lastOrNull()?.let { (t, k) ->
            FilledTonalButton(
                onClick = viewModel::goBack,
                contentPadding = PaddingValues(start = 8.dp, end = 12.dp),
                modifier = Modifier.padding(start = 12.dp).height(34.dp),
            ) {
                Icon(painterResource(R.drawable.ic_arrow_back), contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("Back to ${t.node(k).title}", maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelLarge)
            }
        }
        AnimatedContent(
            targetState = key to showAll,
            transitionSpec = {
                val enter = when (viewModel.move) {
                    Move.NEXT -> slideInHorizontally(tween(240)) { it / 6 } + fadeIn(tween(240))
                    Move.PREV -> slideInHorizontally(tween(240)) { -it / 6 } + fadeIn(tween(240))
                    Move.DOWN -> slideInVertically(tween(260)) { it / 8 } + fadeIn(tween(260))
                    Move.UP -> slideInVertically(tween(260)) { -it / 8 } + fadeIn(tween(260))
                    Move.NONE -> fadeIn(tween(200))
                }
                enter togetherWith fadeOut(tween(90))
            },
            label = "idea",
            modifier = Modifier.weight(1f),
        ) { (k, all) ->
            val node = tree.nodes[k] ?: return@AnimatedContent
            Column(
                Modifier
                    .fillMaxSize()
                    .nestedScroll(levels)
                    .pointerInput(k, recall) {
                        if (recall) return@pointerInput
                        var dx = 0f
                        detectHorizontalDragGestures(
                            onDragEnd = { if (dx < -120f) viewModel.next() else if (dx > 120f) viewModel.prev(); dx = 0f },
                            onDragCancel = { dx = 0f },
                        ) { _, amount -> dx += amount }
                    }
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 14.dp, vertical = 6.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                IdeaCard(node, all, viewModel)
                if (all && node.children.isNotEmpty()) {
                    SectionLabel("Under this · ${node.children.size}")
                    node.children.forEach { c -> ChildRow(tree.node(c)) { viewModel.jump(c) } }
                }
                if (all && linked.isNotEmpty()) {
                    SectionLabel("Linked")
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        linked.forEach { item -> LinkChip(item.entry.type, item.entry.title) { viewModel.open(item.entry) } }
                    }
                }
                Spacer(Modifier.height(24.dp))
            }
        }
    }
}

@Composable
private fun Breadcrumbs(tree: RevisionRepository.Tree, key: String, enabled: Boolean, onJump: (String) -> Unit) {
    val path = generateSequence(key) { tree.node(it).parent }.toList().asReversed()
    // The path wraps onto more lines rather than running off the screen (§2.98).
    FlowRow(
        Modifier.fillMaxWidth().padding(horizontal = 8.dp),
        itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        path.forEachIndexed { i, k ->
            if (i > 0) Text("›", color = MaterialTheme.colorScheme.outline, modifier = Modifier.padding(horizontal = 2.dp))
            val here = k == key
            Text(
                tree.node(k).title,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = if (here) FontWeight.SemiBold else FontWeight.Normal,
                color = if (here) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .then(if (!here && enabled) Modifier.clickable { onJump(k) } else Modifier)
                    .padding(horizontal = 6.dp, vertical = 6.dp),
            )
        }
    }
}

@Composable
private fun IdeaCard(node: RevisionRepository.Node, showAll: Boolean, viewModel: RevisionViewModel) {
    val accent = nodeColor(node)
    Surface(shape = RoundedCornerShape(22.dp), color = MaterialTheme.colorScheme.surfaceContainerLow, modifier = Modifier.fillMaxWidth()) {
        Column {
            Box(Modifier.fillMaxWidth().height(4.dp).background(accent))
            Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Icon(painterResource(nodeIcon(node)), contentDescription = null, tint = accent, modifier = Modifier.size(18.dp))
                    Text(nodeLabel(node).uppercase(), style = MaterialTheme.typography.labelMedium, color = accent, fontWeight = FontWeight.SemiBold)
                }
                Text(node.title, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
                if (showAll) {
                    if (node.body.isNotBlank()) Text(node.body, style = MaterialTheme.typography.bodyLarge)
                    node.list.forEach { line ->
                        Row {
                            Text("•", modifier = Modifier.width(18.dp), color = accent)
                            Text(line, style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                    if (node.body.isBlank() && node.list.isEmpty()) {
                        Text("No explanation.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                } else {
                    // Recall: everything but the title waits until asked for.
                    Column(
                        Modifier.fillMaxWidth().border(1.5.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(14.dp)).padding(18.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Text(
                            "Say what it means, what is under it, and an example. Then check.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Button(onClick = viewModel::reveal) {
                            Icon(painterResource(R.drawable.ic_visibility), contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Show answer")
                        }
                    }
                }
                val card = node.ref?.let { viewModel.cardsByRef.value[it] }
                Text(cardLine(card, viewModel.mode == Mode.RECALL), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

private fun cardLine(card: com.example.xcommandcenter.data.entity.RevisionCardEntity?, recall: Boolean): String {
    if (card == null) return ""
    if (card.lastReviewed == null) return if (recall) "New" else "Not revised yet"
    val days = java.time.temporal.ChronoUnit.DAYS.between(dateOf(card.lastReviewed), LocalDate.now())
    val last = when (days) { 0L -> "today"; 1L -> "yesterday"; else -> "$days days ago" }
    val rating = card.lastRating?.let { r -> Spaced.Rating.entries.firstOrNull { it.name == r }?.label }
    val next = card.due?.let { due ->
        val d = java.time.temporal.ChronoUnit.DAYS.between(LocalDate.now(), dateOf(due))
        when { d <= 0 -> "due today"; d == 1L -> "due tomorrow"; else -> "due in $d days" }
    }
    return listOfNotNull("Revised ${card.reviews} ${if (card.reviews == 1) "time" else "times"}", rating?.let { "last $it, $last" } ?: "last $last", next).joinToString(" · ")
}

private fun dateOf(millis: Long): LocalDate = java.time.Instant.ofEpochMilli(millis).atZone(java.time.ZoneId.systemDefault()).toLocalDate()

@Composable
private fun SectionLabel(text: String) {
    Text(
        text.uppercase(),
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(start = 4.dp, top = 4.dp),
    )
}

@Composable
private fun ChildRow(node: RevisionRepository.Node, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(painterResource(nodeIcon(node)), contentDescription = null, tint = nodeColor(node), modifier = Modifier.size(20.dp))
        Column(Modifier.weight(1f)) {
            Text(node.title, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (node.body.isNotBlank()) Text(node.body, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (node.children.isNotEmpty()) Text("${node.children.size} under", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun LinkChip(type: ItemType, title: String, onClick: () -> Unit) {
    AssistChip(
        onClick = onClick,
        label = { Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        leadingIcon = { Icon(painterResource(tabIcon(type)), contentDescription = type.singular, tint = tabAccent(type), modifier = Modifier.size(AssistChipDefaults.IconSize)) },
    )
}

@Composable
private fun BottomControls(viewModel: RevisionViewModel) {
    if (viewModel.mode == Mode.BOOK || viewModel.tree == null) return
    Surface(tonalElevation = 2.dp) {
        Column {
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            when {
                viewModel.mode == Mode.RECALL && viewModel.position >= viewModel.queue.size -> Unit
                viewModel.mode == Mode.RECALL && viewModel.revealed -> {
                    val preview = viewModel.preview()
                    Row(Modifier.fillMaxWidth().padding(10.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Spaced.Rating.entries.forEach { r ->
                            val color = ratingColor(r)
                            FilledTonalButton(
                                onClick = { viewModel.rate(r) },
                                shape = RoundedCornerShape(12.dp),
                                contentPadding = PaddingValues(vertical = 6.dp),
                                modifier = Modifier.weight(1f).semantics { contentDescription = "${r.label}, next in ${preview[r]}" },
                            ) {
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    Text(r.label, color = color, fontWeight = FontWeight.SemiBold)
                                    Text(preview[r].orEmpty(), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }
                    }
                }
                viewModel.mode == Mode.RECALL -> Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("${viewModel.position + 1} of ${viewModel.queue.size}", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
                    FilledTonalButton(onClick = viewModel::reveal) { Text("Show answer") }
                }
                else -> Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = viewModel::up, enabled = viewModel.canUp()) { Icon(painterResource(R.drawable.ic_arrow_upward), contentDescription = "Up to the idea above") }
                    IconButton(onClick = viewModel::down, enabled = viewModel.canDown()) { Icon(painterResource(R.drawable.ic_arrow_downward), contentDescription = "Down to the first idea under it") }
                    IconButton(onClick = viewModel::prev, enabled = viewModel.canPrev()) { Icon(painterResource(R.drawable.ic_arrow_back), contentDescription = "Previous idea beside it") }
                    IconButton(onClick = viewModel::next, enabled = viewModel.canNext()) { Icon(painterResource(R.drawable.ic_arrow_forward), contentDescription = "Next idea beside it") }
                    Spacer(Modifier.weight(1f))
                    val order = viewModel.tree?.order.orEmpty()
                    Text("${order.indexOf(viewModel.key) + 1} / ${order.size}", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.width(8.dp))
                    Button(onClick = { viewModel.forward() }, enabled = viewModel.canForward()) { Text("Next") }
                }
            }
        }
    }
}

@Composable
private fun ratingColor(r: Spaced.Rating): Color = when (r) {
    Spaced.Rating.AGAIN -> MaterialTheme.colorScheme.error
    Spaced.Rating.HARD -> Color(0xFFD65A00).takeIf { MaterialTheme.colorScheme.background.luminanceLight() } ?: Color(0xFFFFB06B)
    Spaced.Rating.GOOD -> Color(0xFF2E7D32).takeIf { MaterialTheme.colorScheme.background.luminanceLight() } ?: Color(0xFF81C784)
    Spaced.Rating.EASY -> MaterialTheme.colorScheme.primary
}

private fun Color.luminanceLight(): Boolean = (0.299 * red + 0.587 * green + 0.114 * blue) > 0.5

@Composable
private fun ReviewDone(viewModel: RevisionViewModel, onBack: () -> Unit) {
    val counts = viewModel.ratings.values.groupingBy { it }.eachCount()
    Column(
        Modifier.fillMaxSize().padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
    ) {
        Icon(painterResource(R.drawable.ic_completed), contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(56.dp))
        Text(
            if (viewModel.queue.isEmpty()) "Nothing to review now" else "Review done",
            style = MaterialTheme.typography.headlineSmall,
        )
        Text(
            if (viewModel.queue.isEmpty()) "New ideas come in each day, a few at a time."
            else Spaced.Rating.entries.joinToString(" · ") { "${it.label} ${counts[it] ?: 0}" },
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (viewModel.setId != 0L) OutlinedButton(onClick = { viewModel.changeMode(Mode.READ) }) { Text("Read the set") }
            Button(onClick = onBack) { Text("Done") }
        }
    }
}

/** The set as an outline: where reading is, what was revised today, what is due. */
@Composable
private fun Outline(tree: RevisionRepository.Tree, key: String?, cards: Map<ItemRef, com.example.xcommandcenter.data.entity.RevisionCardEntity>, onJump: (String) -> Unit) {
    val today = LocalDate.now()
    LazyColumn(contentPadding = PaddingValues(12.dp)) {
        item {
            Text(tree.node(tree.root).title, style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(8.dp))
            Text("✓ revised today · ● due", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(start = 8.dp, bottom = 8.dp))
        }
        items(tree.order, key = { it }) { k ->
            val node = tree.node(k)
            val depth = generateSequence(node.parent) { tree.node(it).parent }.count()
            val card = node.ref?.let { cards[it] }
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(if (k == key) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent)
                    .clickable { onJump(k) }
                    .padding(start = (8 + depth * 16).dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(painterResource(nodeIcon(node)), contentDescription = null, tint = nodeColor(node), modifier = Modifier.size(18.dp))
                Text(node.title, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f), fontWeight = if (k == key) FontWeight.SemiBold else FontWeight.Normal)
                when {
                    card?.lastReviewed?.let { dateOf(it) } == today -> Text("✓", color = MaterialTheme.colorScheme.primary)
                    card != null && (card.due == null || dateOf(card.due) <= today) -> Box(Modifier.size(8.dp).background(tabAccent(ItemType.IDEA), CircleShape))
                }
            }
        }
    }
}

/** The whole set on one page, indented, with sections to fold. */
@Composable
private fun BookView(tree: RevisionRepository.Tree, viewModel: RevisionViewModel) {
    val shown = buildList {
        fun walk(k: String) {
            add(k)
            if (k !in viewModel.folded) tree.node(k).children.forEach(::walk)
        }
        walk(tree.root)
    }
    val list = rememberLazyListState()
    LaunchedEffect(viewModel.scrollTo) {
        val k = viewModel.scrollTo ?: return@LaunchedEffect
        val i = shown.indexOf(k)
        if (i >= 0) list.animateScrollToItem(i + 1) // after the Collapse all button
        viewModel.scrollTo = null
    }
    LazyColumn(state = list, contentPadding = PaddingValues(horizontal = 18.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        item {
            TextButton(onClick = viewModel::foldAll) { Text(if (viewModel.folded.isEmpty()) "Collapse all" else "Expand all") }
        }
        items(shown, key = { it }) { k ->
            val node = tree.node(k)
            val depth = generateSequence(node.parent) { tree.node(it).parent }.count()
            Column(Modifier.padding(start = (depth * 14).dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.clip(RoundedCornerShape(6.dp)).clickable(enabled = node.children.isNotEmpty()) { viewModel.toggleFold(k) },
                ) {
                    if (node.children.isNotEmpty()) {
                        Icon(
                            painterResource(if (k in viewModel.folded) R.drawable.ic_expand_more else R.drawable.ic_expand_less),
                            contentDescription = if (k in viewModel.folded) "Expand" else "Collapse",
                            modifier = Modifier.size(20.dp),
                        )
                        Spacer(Modifier.width(4.dp))
                    }
                    Text(
                        node.title,
                        style = if (depth == 0) MaterialTheme.typography.headlineSmall else MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
                Text(nodeLabel(node).uppercase(), style = MaterialTheme.typography.labelSmall, color = nodeColor(node))
                if (node.body.isNotBlank()) Text(node.body, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 4.dp))
                node.list.forEach { Text("•  $it", style = MaterialTheme.typography.bodyMedium) }
            }
        }
    }
}

/** A linked item's summary over the reading, with the way back and its own links. */
@Composable
private fun SideTrip(viewModel: RevisionViewModel, onOpen: (ItemRef) -> Unit) {
    val state = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val item: ItemCardData = viewModel.trail.last()
    val type = item.entry.type
    ModalBottomSheet(onDismissRequest = viewModel::closeTrip, sheetState = state) {
        Column(Modifier.padding(horizontal = 18.dp).padding(bottom = 24.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            val from = viewModel.current?.title.orEmpty()
            val path = listOf(from) + viewModel.trail.map { it.entry.title }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilledTonalButton(
                    onClick = { if (viewModel.trail.size > 1) viewModel.tripBack() else viewModel.closeTrip() },
                    contentPadding = PaddingValues(start = 8.dp, end = 12.dp),
                    modifier = Modifier.height(34.dp),
                ) {
                    Icon(painterResource(R.drawable.ic_arrow_back), contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(if (viewModel.trail.size > 1) viewModel.trail[viewModel.trail.size - 2].entry.title else "Back to $from", maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelLarge)
                }
            }
            Text(path.joinToString(" › "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Box(Modifier.size(46.dp).background(MaterialTheme.colorScheme.surfaceContainerHigh, RoundedCornerShape(14.dp)), contentAlignment = Alignment.Center) {
                    Icon(painterResource(tabIcon(type)), contentDescription = null, tint = tabAccent(type), modifier = Modifier.size(26.dp))
                }
                Column(Modifier.weight(1f)) {
                    Text(type.singular, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(item.text.title, style = MaterialTheme.typography.titleLarge)
                    item.entry.subtitle?.takeIf { it.isNotBlank() && type != ItemType.IDEA }?.let {
                        Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            item.text.lines.forEach { Text(it, style = MaterialTheme.typography.bodyLarge) }
            if (item.text.meta.isNotEmpty()) Text(item.text.meta.joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { onOpen(item.ref) }) {
                    Icon(painterResource(R.drawable.ic_open_in_new), contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Open")
                }
                OutlinedButton(onClick = viewModel::closeTrip) { Text("Back to reading") }
            }
            if (item.links.isNotEmpty()) {
                SectionLabel("Its links")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    item.links.forEach { e -> LinkChip(e.type, e.title) { viewModel.open(e) } }
                }
            }
        }
    }
}
