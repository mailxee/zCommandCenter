package web

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.ComposeViewport
import com.example.xcommandcenter.data.repository.LinkGraph
import com.example.xcommandcenter.data.web.WebSnapshot
import com.example.xcommandcenter.domain.AppMode
import com.example.xcommandcenter.domain.ItemRef
import com.example.xcommandcenter.domain.MapPositions
import com.example.xcommandcenter.domain.MapViews
import com.example.xcommandcenter.ui.links.MapActions
import com.example.xcommandcenter.ui.links.MapCanvas
import com.example.xcommandcenter.ui.links.MapPrintView
import com.example.xcommandcenter.ui.links.MapSelection
import com.example.xcommandcenter.ui.links.MapState
import com.example.xcommandcenter.ui.links.MapStylePicker
import com.example.xcommandcenter.ui.links.buildMapState
import kotlinx.browser.document
import kotlinx.coroutines.delay

@OptIn(ExperimentalComposeUiApi::class)
fun main() {
    ComposeViewport(document.body!!) {
        var dark by remember { mutableStateOf(Store.dark) }
        MaterialTheme(colorScheme = if (dark) darkColorScheme() else lightColorScheme()) {
            Surface(Modifier.fillMaxSize()) { App(dark) { dark = it; Store.dark = it } }
        }
    }
}

/** The copy as read: its data, the graph and settings made from it, and when it arrived. */
private class Loaded(val data: WebSnapshot.Data, val graph: LinkGraph, val prefs: WebSnapshot.Prefs, val received: Long?)

/** On zwaheed.com (§2.101) the copy sits beside the page; on the Pi it comes from the Pi's service. */
private val onSite = pageSource() == "site"

private suspend fun load(): Result<Loaded?> = runCatching {
    val text = fetchText(if (onSite) "data/web.json" else "api/web.json") ?: return@runCatching null
    val data = WebSnapshot.decode(text)
    val received = if (onSite) data.made else receivedAt()
    Loaded(data, WebSnapshot.graph(data), WebSnapshot.prefs(data), received)
}

/** When the Pi got its newest copy; on the website, when the phone made the copy there now. */
private suspend fun receivedAt(): Long? = if (onSite) {
    fetchText("data/web.json")?.let { Regex("\"made\"\\s*:\\s*(\\d+)").find(it)?.groupValues?.get(1)?.toLongOrNull() }
} else {
    fetchText("api/status")?.let { Regex("\"received\"\\s*:\\s*(\\d+)").find(it)?.groupValues?.get(1)?.toLongOrNull() }
}

/** How often the page looks for a newer copy from the phone. */
private const val CHECK_MS = 60_000L

@Composable
private fun App(dark: Boolean, setDark: (Boolean) -> Unit) {
    var loaded by remember { mutableStateOf<Loaded?>(null) }
    var problem by remember { mutableStateOf<String?>(null) }
    var waiting by remember { mutableStateOf(true) }
    LaunchedEffect(Unit) {
        while (true) {
            val received = if (loaded == null) null else receivedAt()
            if (loaded == null || (received != null && received != loaded?.received)) {
                load().fold(
                    { l -> if (l != null) { loaded = l; problem = null } else if (loaded == null) problem = "No copy yet. In ME Pi on the phone, tap Send now." },
                    { e -> problem = "Couldn't read the copy: ${e.message}" },
                )
                waiting = false
            }
            delay(CHECK_MS)
        }
    }
    val l = loaded
    when {
        l != null -> Viewer(l, dark, setDark)
        waiting -> Message("Loading…")
        else -> Message(problem ?: if (onSite) "Couldn't read the copy." else "Couldn't reach the Pi.")
    }
}

@Composable
private fun Message(text: String) = Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
    Text(text, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun Viewer(l: Loaded, dark: Boolean, setDark: (Boolean) -> Unit) {
    var mode by remember { mutableStateOf(Store.mode ?: l.prefs.mode) }
    var root by remember { mutableStateOf(Store.root?.takeIf { r -> l.data.index.any { it.ref == r } }) }
    var detailed by remember { mutableStateOf(Store.detailed) }
    var selection by remember { mutableStateOf<MapSelection?>(null) }
    // Changes made here (folds, layouts) bump this, so the map is built again.
    var version by remember { mutableStateOf(0) }
    var printView by remember { mutableStateOf<MapPrintView?>(null) }
    var printing by remember { mutableStateOf(false) }
    var picking by remember { mutableStateOf(false) }
    var outline by remember { mutableStateOf(Store.outline) }

    val state: MapState = remember(l, mode, root, detailed, version) {
        val base = MapPositions.viewKey(mode, root)
        val view = if (detailed) MapViews.detailKey(base) else base
        val phone = l.prefs.views[view] ?: if (detailed) l.prefs.views[base]?.let { MapViews.View(folded = it.folded) } else null
        val saved = Store.folded(view)?.let { (phone ?: MapViews.View()).copy(folded = it, camera = null) } ?: phone?.copy(camera = null)
        val styles = l.prefs.styles[mode].orEmpty().let { s -> Store.style(mode, root)?.let { s + (root to it) } ?: s }
        buildMapState(l.graph, root, styles, mode, l.prefs.tabModes, l.prefs.filter, view, saved, l.data.explanations).let { s ->
            val offsets = MapPositions.resolve(l.prefs.positions, view, s.inTree, s::styleOf)
            s.copy(baseKey = base, detailed = detailed, details = if (detailed) l.data.details else emptyMap(), offsets = offsets, moved = offsets.isNotEmpty())
        }
    }
    val title = if (outline) "Ideas" else state.root?.title ?: "Everything"
    val who = when (l.data.level) {
        "PUBLIC" -> "Public copy"
        "ME" -> "Your copy"
        else -> "Read-only copy"
    }

    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    who + " · " + dateTimeText((l.received ?: l.data.made).toDouble()),
                    style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            FilterChip(!outline, { outline = false; Store.outline = false }, label = { Text("Map") })
            FilterChip(outline, { outline = true; Store.outline = true; selection = null }, label = { Text("Outline") })
            if (!outline) OutlinedButton({ picking = true }) { Text("Map of…") }
            if (root != null) TextButton({ root = null; Store.root = null; selection = null }) { Text("Everything") }
            AppMode.entries.forEach { m ->
                FilterChip(mode == m, { mode = m; Store.mode = m; selection = null }, label = { Text(if (m == AppMode.THINK) "Think" else "Do") })
            }
            MapStylePicker("Layout", state.top, inherited = null, onPick = { Store.setStyle(mode, root, it); version++ })
            FilterChip(detailed, { detailed = !detailed; Store.detailed = detailed }, label = { Text("Detailed") })
            TextButton({ printing = true }, enabled = printView != null) { Text("Print") }
            TextButton({ setDark(!dark) }) { Text(if (dark) "Light" else "Dark") }
            TextButton({ toggleFullScreen() }) { Text("Full screen") }
        }
        HorizontalDivider()
        if (outline) Box(Modifier.weight(1f).fillMaxWidth()) {
            IdeaOutline(l.data) { r -> root = r; Store.root = r; mode = AppMode.THINK; Store.mode = mode; outline = false; Store.outline = false; selection = null }
        } else Box(Modifier.weight(1f).fillMaxWidth()) {
            if (state.nodes.isEmpty()) {
                Message(if (root == null) "Nothing linked yet." else "Nothing to show in ${if (mode == AppMode.THINK) "Think" else "Do"}.")
            } else {
                MapCanvas(
                    state, selection, null,
                    MapActions(
                        select = { selection = it },
                        tapNode = { selection = MapSelection.Node(it) },
                        moveNode = { _, _ -> },
                        toggleFold = { ref ->
                            val now = state.folded
                            Store.setFolded(state.viewKey, if (ref in now) now - ref else now + ref)
                            version++
                        },
                    ),
                    onView = { printView = it },
                )
            }
            (selection as? MapSelection.Node)?.let { sel ->
                state.byRef[sel.ref]?.let { node ->
                    ItemPanel(node.entry.ref, node.entry.title, node.entry.subtitle, l, state, Modifier.align(Alignment.BottomCenter),
                        onMap = { root = it; Store.root = it; selection = null }, onClose = { selection = null })
                }
            }
        }
    }
    if (picking) MapPicker(l, mode, { picking = false }) { r -> root = r; Store.root = r; selection = null; picking = false }
    if (printing) printView?.let { v -> PrintDialog(v, title, dark) { printing = false } }
}

@Composable
private fun ItemPanel(
    ref: ItemRef, title: String, subtitle: String?, l: Loaded, state: MapState, modifier: Modifier,
    onMap: (ItemRef) -> Unit, onClose: () -> Unit,
) {
    val detail = l.data.details[ref]
    val linked = state.edges.filter { it.link.a == ref || it.link.b == ref }.map { if (it.link.a == ref) it.link.b else it.link.a }.distinct()
    Card(modifier.padding(12.dp).widthIn(max = 640.dp).fillMaxWidth()) {
        Column(Modifier.padding(16.dp).heightIn(max = 360.dp).verticalScroll(rememberScrollState())) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(ref.type.singular + (subtitle?.let { " · $it" } ?: ""), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(title, style = MaterialTheme.typography.titleMedium)
                }
                if (ref != state.root?.ref) TextButton({ onMap(ref) }) { Text("Its map") }
                TextButton(onClose) { Text("Close") }
            }
            detail?.explanation?.takeIf { it.isNotBlank() }?.let { Text(it, Modifier.padding(top = 8.dp), style = MaterialTheme.typography.bodyMedium) }
            detail?.list?.takeIf { it.isNotEmpty() }?.let { list ->
                list.forEach { Text("• $it", style = MaterialTheme.typography.bodyMedium) }
            }
            Pictures(l.data.images[ref].orEmpty())
            if (linked.isNotEmpty()) {
                Text("Linked on this map", Modifier.padding(top = 10.dp), style = MaterialTheme.typography.labelLarge)
                Text(linked.joinToString(" · ") { state.title(it) }, style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

/** Choosing whose map to show: Everything, or any item with links, found by its title. */
@Composable
private fun MapPicker(l: Loaded, mode: AppMode, onDismiss: () -> Unit, onPick: (ItemRef?) -> Unit) {
    var query by remember { mutableStateOf("") }
    val linked = remember(l, mode) { l.graph.nodes(null, mode) }
    val found = remember(query, linked) {
        val q = query.trim().lowercase()
        l.data.index.filter { it.ref in linked && (q.isEmpty() || it.title.lowercase().contains(q)) }.sortedBy { it.title.lowercase() }.take(200)
    }
    Dialog(onDismiss) {
        Text("Map of…", style = MaterialTheme.typography.titleLarge)
        OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth().padding(top = 8.dp), placeholder = { Text("Find an item") }, singleLine = true)
        LazyColumn(Modifier.heightIn(max = 420.dp).padding(top = 8.dp)) {
            item { Row(Modifier.fillMaxWidth().clickable { onPick(null) }.padding(vertical = 10.dp)) { Text("Everything", style = MaterialTheme.typography.titleSmall) } }
            items(found, key = { "${it.type}:${it.id}" }) { e ->
                Row(Modifier.fillMaxWidth().clickable { onPick(e.ref) }.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(e.title, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Spacer(Modifier.width(8.dp))
                    Text(e.type.singular, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) { TextButton(onDismiss) { Text("Cancel") } }
    }
}

/** A simple modal: a scrim and a card in the middle. */
@Composable
fun Dialog(onDismiss: () -> Unit, content: @Composable () -> Unit) {
    Box(
        Modifier.fillMaxSize().background(MaterialTheme.colorScheme.scrim.copy(alpha = 0.4f)).clickable(onClick = onDismiss),
        contentAlignment = Alignment.Center,
    ) {
        Card(Modifier.widthIn(max = 560.dp).fillMaxWidth().padding(24.dp).clickable(enabled = false) {}) {
            Column(Modifier.padding(20.dp)) { content() }
        }
    }
}
