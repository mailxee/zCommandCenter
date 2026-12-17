package com.example.xcommandcenter.ui.home

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.xcommandcenter.R
import com.example.xcommandcenter.data.prefs.RevisionPrefsRepository
import com.example.xcommandcenter.data.repository.RevisionRepository
import com.example.xcommandcenter.domain.ItemRef
import com.example.xcommandcenter.domain.ItemType
import com.example.xcommandcenter.ui.common.kindColor
import com.example.xcommandcenter.ui.revise.HitRow
import com.example.xcommandcenter.ui.common.kindIcon
import com.example.xcommandcenter.ui.common.tabAccent
import com.example.xcommandcenter.ui.common.tabIcon
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit

/** The Revise tab's name in the remembered selection; it is not an item type. */
const val REVISE_TAB = "REVISE"

/** The accent of the Revise tab: the Ideas tab's, for most of what is revised are ideas. */
@Composable
fun reviseAccent() = tabAccent(ItemType.IDEA)

/**
 * The Revise tab (§2.86): today's review at the top, then each set with how much of it has been
 * revised and what is due. A set opens to be read; pressing and holding one offers more.
 */
@Composable
fun ReviseTab(
    viewModel: HomeViewModel,
    onRevise: (setId: Long, recall: Boolean) -> Unit,
    onReadIdea: (Long) -> Unit = {},
    onReadAt: (setId: Long, at: String) -> Unit = { _, _ -> },
) {
    val sets by viewModel.revisionSets.collectAsStateWithLifecycle()
    val today by viewModel.revisionToday.collectAsStateWithLifecycle()
    val starred by viewModel.starredIdeas.collectAsStateWithLifecycle()
    val starredIds = starred.map { it.id }.toSet()
    LaunchedEffect(Unit) { viewModel.syncRevision() }

    // Searching every set and starred idea (§2.98): the results take the tab's place.
    val query by viewModel.reviseQuery.collectAsStateWithLifecycle()
    if (query.isNotBlank()) {
        val results by viewModel.reviseResults.collectAsStateWithLifecycle()
        if (results.isEmpty()) {
            Box(Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
                Text("Nothing matches.", style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            return
        }
        LazyColumn(contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            items(results, key = { "${it.setId}/${it.ideaId}/${it.key}" }) { hit ->
                // The path names where it is: its set, or Starred.
                val where = if (hit.setId != null) hit.path.ifEmpty { listOf("Set") } else listOf("★ Starred")
                HitRow(hit.copy(path = where), null) {
                    when {
                        hit.setId != null -> onReadAt(hit.setId, hit.key)
                        hit.ideaId != null -> onReadIdea(hit.ideaId)
                    }
                }
            }
        }
        return
    }

    if (sets.isEmpty() && starred.isEmpty()) {
        Column(
            Modifier.fillMaxSize().padding(32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
        ) {
            Icon(painterResource(R.drawable.ic_school), contentDescription = null, tint = reviseAccent(), modifier = Modifier.size(48.dp))
            Text("Nothing to revise yet", style = MaterialTheme.typography.titleLarge)
            Text(
                "Open an idea or a note and choose “Add to revision” in its ⋮ menu, or press and hold its card. " +
                    "It is then shown here idea by idea, and comes back for review as it is due.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
        }
        return
    }

    LazyColumn(contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (starred.isNotEmpty()) {
            item(key = "starredLabel") { GroupLabel("STARRED · ${starred.size}", top = 0.dp) }
            items(starred, key = { "star${it.id}" }) { idea ->
                StarredCard(idea, onRead = { onReadIdea(idea.id) }, onUnstar = { viewModel.setStarred(idea.id, false) })
            }
        }
        if (sets.isEmpty()) return@LazyColumn
        today?.let { t -> item(key = "today") { Box(Modifier.padding(top = if (starred.isEmpty()) 0.dp else 12.dp)) { TodayCard(t) { onRevise(0L, true) } } } }
        item(key = "label") {
            Text(
                "SETS · ${sets.size}",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 4.dp, top = 8.dp),
            )
        }
        items(sets, key = { it.set.id }) { s ->
            SetCard(
                s,
                onRead = { onRevise(s.set.id, false) },
                onRecall = { onRevise(s.set.id, true) },
                onRemove = { viewModel.revisionToggle.remove(ItemRef(s.set.type, s.set.itemId)) },
                // Only a set made from an idea has a star to give (§2.97).
                star = if (s.set.type != ItemType.IDEA) null else (s.set.itemId in starredIds) to { on: Boolean -> viewModel.setStarred(s.set.itemId, on) },
            )
        }
    }
}

@Composable
private fun GroupLabel(text: String, top: androidx.compose.ui.unit.Dp = 8.dp) {
    Text(
        text,
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(start = 4.dp, top = top),
    )
}

/** A starred idea (§2.97): tapping reads it on its own; pressing and holding offers Unstar. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun StarredCard(idea: com.example.xcommandcenter.data.entity.IdeaEntity, onRead: () -> Unit, onUnstar: () -> Unit) {
    var menu by remember { mutableStateOf(false) }
    val accent = kindColor(idea.kind)
    Box {
        Surface(
            shape = RoundedCornerShape(18.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).combinedClickable(onClick = onRead, onLongClick = { menu = true }),
        ) {
            Row(Modifier.padding(horizontal = 14.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                Icon(painterResource(kindIcon(idea.kind)), contentDescription = null, tint = accent, modifier = Modifier.size(22.dp))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(idea.title, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    if (idea.body.isNotBlank()) {
                        Text(
                            idea.body,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                Icon(painterResource(R.drawable.ic_star), contentDescription = "Starred", tint = accent, modifier = Modifier.size(18.dp))
            }
        }
        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
            DropdownMenuItem(text = { Text("Read") }, onClick = { menu = false; onRead() })
            DropdownMenuItem(text = { Text("Unstar") }, onClick = { menu = false; onUnstar() })
        }
    }
}

@Composable
private fun TodayCard(today: RevisionRepository.Today, onStart: () -> Unit) {
    Surface(shape = RoundedCornerShape(22.dp), color = MaterialTheme.colorScheme.primaryContainer, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("TODAY", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onPrimaryContainer)
            Text(
                when {
                    today.total > 0 -> if (today.total == 1) "1 idea to review" else "${today.total} ideas to review"
                    today.reviewedToday > 0 -> "All done for today"
                    else -> "Nothing due today"
                },
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onPrimaryContainer,
            )
            Text(
                listOfNotNull(
                    "${today.due} due",
                    "${today.new} new",
                    today.reviewedToday.takeIf { it > 0 }?.let { "$it reviewed today" },
                    today.streak.takeIf { it > 0 }?.let { if (it == 1) "1 day streak" else "$it day streak" },
                ).joinToString(" · "),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onPrimaryContainer,
            )
            if (today.total > 0) {
                Button(onClick = onStart, modifier = Modifier.padding(top = 4.dp)) {
                    Icon(painterResource(R.drawable.ic_play), contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Start review")
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SetCard(
    s: RevisionRepository.SetSummary,
    onRead: () -> Unit,
    onRecall: () -> Unit,
    onRemove: () -> Unit,
    /** Whether the set's idea is starred and how to change that; null for a note's set. */
    star: Pair<Boolean, (Boolean) -> Unit>? = null,
) {
    var menu by remember { mutableStateOf(false) }
    val accent = s.kind?.let { kindColor(it) } ?: tabAccent(s.set.type)
    Box {
        Surface(
            shape = RoundedCornerShape(18.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).combinedClickable(onClick = onRead, onLongClick = { menu = true }),
        ) {
            Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                Box(Modifier.size(52.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(
                        progress = { s.revised },
                        modifier = Modifier.size(52.dp),
                        color = accent,
                        trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                        strokeWidth = 4.dp,
                    )
                    Icon(
                        painterResource(s.kind?.let { kindIcon(it) } ?: tabIcon(s.set.type)),
                        contentDescription = null,
                        tint = accent,
                        modifier = Modifier.size(22.dp),
                    )
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(s.title, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(
                        listOf(
                            if (s.set.type == ItemType.NOTE) "Note" else if (s.count == 1) "1 idea" else "${s.count} ideas",
                            "${(s.revised * 100).toInt()}% revised",
                            lastLine(s.lastReviewed),
                        ).joinToString(" · "),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                val dueNow = s.due + s.new
                if (dueNow > 0) {
                    Surface(shape = RoundedCornerShape(50), color = accent.copy(alpha = 0.16f)) {
                        Text(
                            "$dueNow due",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                        )
                    }
                } else {
                    s.nextDue?.let { due ->
                        Text(nextLine(due), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
            DropdownMenuItem(text = { Text("Read") }, onClick = { menu = false; onRead() })
            DropdownMenuItem(text = { Text("Review what is due") }, enabled = s.due + s.new > 0, onClick = { menu = false; onRecall() })
            star?.let { (on, set) ->
                DropdownMenuItem(text = { Text(if (on) "Unstar" else "Star") }, onClick = { menu = false; set(!on) })
            }
            DropdownMenuItem(text = { Text("Remove from revision") }, onClick = { menu = false; onRemove() })
        }
    }
}

private fun day(millis: Long): LocalDate = Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()).toLocalDate()

private fun lastLine(last: Long?): String {
    if (last == null) return "not started"
    return when (val d = ChronoUnit.DAYS.between(day(last), LocalDate.now())) {
        0L -> "revised today"
        1L -> "revised yesterday"
        else -> "revised $d days ago"
    }
}

private fun nextLine(due: Long): String = when (val d = ChronoUnit.DAYS.between(LocalDate.now(), day(due))) {
    in Long.MIN_VALUE..0L -> "today"
    1L -> "tomorrow"
    else -> "in $d days"
}

/** The ⋮ entries for the Revise tab: how many new ideas each day's review brings. */
@Composable
fun ReviseMenuItems(viewModel: HomeViewModel, close: () -> Unit) {
    val perDay by viewModel.newPerDay.collectAsStateWithLifecycle()
    var pick by remember { mutableStateOf(false) }
    DropdownMenuItem(text = { Text("New ideas per day: $perDay") }, onClick = { pick = true })
    DropdownMenu(expanded = pick, onDismissRequest = { pick = false; close() }) {
        RevisionPrefsRepository.CHOICES.forEach { n ->
            DropdownMenuItem(
                text = { Text("$n a day") },
                onClick = { pick = false; close(); viewModel.setNewPerDay(n) },
                leadingIcon = { if (n == perDay) Icon(painterResource(R.drawable.ic_check), contentDescription = null) },
            )
        }
    }
}

/** The Revise tab's label, drawn like the other tabs'. */
@Composable
fun ReviseTabLabel(selected: Boolean, due: Int?) {
    val colors = MaterialTheme.colorScheme
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)) {
        Icon(painterResource(R.drawable.ic_school), contentDescription = null, tint = if (selected) reviseAccent() else colors.onSurfaceVariant, modifier = Modifier.size(20.dp))
        Text("Revise", style = MaterialTheme.typography.titleSmall, color = if (selected) colors.onSurface else colors.onSurfaceVariant)
        Text(due?.takeIf { it > 0 }?.let { "$it due" } ?: " ", style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
    }
}
