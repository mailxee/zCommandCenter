package web

import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.xcommandcenter.data.web.WebSnapshot
import com.example.xcommandcenter.domain.IdeaKind
import com.example.xcommandcenter.domain.ItemRef
import com.example.xcommandcenter.domain.ItemType
import com.example.xcommandcenter.ui.common.KindIcon
import com.example.xcommandcenter.ui.common.kindColor

/**
 * The ideas as a tree, as the phone's Ideas tab shows them (§2.101): each idea under the one it is
 * under, siblings in the phone's order. A row opens to show its explanation, list, pictures and what
 * it is linked to; "Its map" shows its map.
 */
@Composable
fun IdeaOutline(data: WebSnapshot.Data, onMap: (ItemRef) -> Unit) {
    val titles = remember(data) { data.index.associate { it.ref to it } }
    val children = remember(data) { data.ideas.groupBy { it.parentId } }
    val linked = remember(data) {
        val m = HashMap<ItemRef, MutableList<ItemRef>>()
        data.links.forEach { l ->
            val a = ItemRef(l.aType, l.aId)
            val b = ItemRef(l.bType, l.bId)
            m.getOrPut(a) { mutableListOf() } += b
            m.getOrPut(b) { mutableListOf() } += a
        }
        m
    }
    var open by remember { mutableStateOf(Store.outlineOpen() ?: emptySet()) }
    var query by remember { mutableStateOf("") }

    // The rows to show: depth first; with a search, the matches and the ideas above them, all open.
    val rows = remember(data, open, query) {
        val q = query.trim().lowercase()
        val out = mutableListOf<Pair<Int, Long>>()
        fun matches(id: Long): Boolean {
            val e = titles[ItemRef(ItemType.IDEA, id)] ?: return false
            return e.title.lowercase().contains(q) || data.details[e.ref]?.explanation?.lowercase()?.contains(q) == true
        }
        val keep = HashSet<Long>()
        if (q.isNotEmpty()) {
            fun mark(id: Long): Boolean {
                var any = matches(id)
                children[id].orEmpty().forEach { if (mark(it.id)) any = true }
                if (any) keep += id
                return any
            }
            children[null].orEmpty().forEach { mark(it.id) }
        }
        fun walk(parent: Long?, depth: Int) {
            children[parent].orEmpty().forEach { idea ->
                if (q.isNotEmpty() && idea.id !in keep) return@forEach
                out += depth to idea.id
                if (q.isNotEmpty() || idea.id in open) walk(idea.id, depth + 1)
            }
        }
        walk(null, 0)
        out
    }

    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(query, { query = it }, Modifier.weight(1f).widthIn(max = 480.dp), placeholder = { Text("Find an idea") }, singleLine = true)
            Spacer(Modifier.width(8.dp))
            TextButton({ open = data.ideas.map { it.id }.toSet(); Store.setOutlineOpen(open) }) { Text("Open all") }
            TextButton({ open = emptySet(); Store.setOutlineOpen(open) }) { Text("Close all") }
        }
        if (rows.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(if (query.isBlank()) "No ideas in this copy." else "No idea matches.", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        LazyColumn(Modifier.fillMaxSize().padding(horizontal = 12.dp)) {
            items(rows, key = { it.second }) { (depth, id) ->
                val ref = ItemRef(ItemType.IDEA, id)
                val entry = titles[ref] ?: return@items
                val kind = data.ideas.firstOrNull { it.id == id }?.kind ?: IdeaKind.IDEA
                val hasChildren = children[id].orEmpty().isNotEmpty()
                val isOpen = id in open || query.isNotBlank()
                var details by remember(id) { mutableStateOf(false) }
                Column(Modifier.fillMaxWidth().padding(start = (depth * 22).dp)) {
                    Row(
                        Modifier.fillMaxWidth().clickable { details = !details }.padding(vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            if (!hasChildren) " " else if (isOpen) "▾" else "▸",
                            Modifier.width(22.dp).clickable(enabled = hasChildren) {
                                open = if (id in open) open - id else open + id
                                Store.setOutlineOpen(open)
                            },
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        KindIcon(kind)
                        Spacer(Modifier.width(8.dp))
                        Text(entry.title, Modifier.weight(1f), color = kindColor(kind).takeIf { depth == 0 } ?: MaterialTheme.colorScheme.onSurface,
                            fontWeight = if (depth == 0) FontWeight.SemiBold else FontWeight.Normal)
                        if (data.images[ref].orEmpty().isNotEmpty()) Text("🖼", Modifier.padding(start = 6.dp))
                    }
                    if (details) {
                        Column(Modifier.padding(start = 52.dp, bottom = 8.dp)) {
                            Text(kind.label, style = MaterialTheme.typography.labelMedium, color = kindColor(kind))
                            data.details[ref]?.explanation?.takeIf { it.isNotBlank() }?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
                            data.details[ref]?.list?.forEach { Text("• $it", style = MaterialTheme.typography.bodyMedium) }
                            Pictures(data.images[ref].orEmpty())
                            val others = linked[ref].orEmpty().mapNotNull { titles[it] }.filter { it.type != ItemType.IDEA || it.id !in (children[id].orEmpty().map { c -> c.id }) }
                            if (others.isNotEmpty()) {
                                Text("Linked", Modifier.padding(top = 6.dp), style = MaterialTheme.typography.labelLarge)
                                Text(others.joinToString(" · ") { it.title + " (" + it.type.singular + ")" }, style = MaterialTheme.typography.bodySmall)
                            }
                            TextButton({ onMap(ref) }) { Text("Its map") }
                        }
                    }
                }
            }
            item { Spacer(Modifier.height(24.dp)) }
        }
    }
}

/** An item's pictures in a row, read from the website (§2.101); none when the copy has none. */
@Composable
fun Pictures(files: List<String>) {
    if (files.isEmpty() || pageSource() != "site") return
    Row(Modifier.padding(top = 8.dp).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        files.forEach { name ->
            var image by remember(name) { mutableStateOf<ImageBitmap?>(null) }
            LaunchedEffect(name) {
                image = fetchBytes("data/pictures/" + encodeName(name))?.let { bytes ->
                    runCatching { org.jetbrains.skia.Image.makeFromEncoded(bytes).toComposeImageBitmap() }.getOrNull()
                }
            }
            val shown = image
            if (shown != null) {
                Image(shown, contentDescription = null, Modifier.size(160.dp).clip(RoundedCornerShape(8.dp)), contentScale = ContentScale.Crop)
            } else {
                Box(Modifier.size(160.dp))
            }
        }
    }
}
