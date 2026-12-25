package web

import com.example.xcommandcenter.domain.AppMode
import com.example.xcommandcenter.domain.ItemRef
import com.example.xcommandcenter.domain.ItemType
import com.example.xcommandcenter.domain.MapStyle

/**
 * What this browser keeps of how the maps are looked at (§2.94): the copy itself is read-only, so
 * folds and layouts chosen here stay in this browser and start from the phone's.
 */
object Store {
    private fun refs(set: Set<ItemRef>) = set.joinToString(",") { "${it.type.name}:${it.id}" }

    private fun parseRefs(text: String?): Set<ItemRef>? = text?.split(',')?.filter { it.isNotEmpty() }?.mapNotNull(::parseRef)?.toSet()

    fun parseRef(text: String): ItemRef? {
        val (t, id) = text.split(':').takeIf { it.size == 2 } ?: return null
        val type = ItemType.entries.firstOrNull { it.name == t } ?: return null
        return id.toLongOrNull()?.let { ItemRef(type, it) }
    }

    fun refText(ref: ItemRef?) = ref?.let { "${it.type.name}:${it.id}" } ?: "all"

    fun folded(view: String): Set<ItemRef>? = parseRefs(storageGet("folds|$view"))

    fun setFolded(view: String, folded: Set<ItemRef>?) = storageSet("folds|$view", folded?.let(::refs))

    fun style(mode: AppMode, ref: ItemRef?): MapStyle? = MapStyle.parse(storageGet("layout|${mode.name}|${refText(ref)}"))

    fun setStyle(mode: AppMode, ref: ItemRef?, style: MapStyle?) = storageSet("layout|${mode.name}|${refText(ref)}", style?.name)

    var mode: AppMode?
        get() = AppMode.entries.firstOrNull { it.name == storageGet("mode") }
        set(v) = storageSet("mode", v?.name)

    var root: ItemRef?
        get() = storageGet("root")?.let(::parseRef)
        set(v) = storageSet("root", v?.let(::refText))

    var dark: Boolean
        get() = storageGet("dark") == "1"
        set(v) = storageSet("dark", if (v) "1" else null)

    var detailed: Boolean
        get() = storageGet("detailed") == "1"
        set(v) = storageSet("detailed", if (v) "1" else null)

    /** The ideas open in the outline (§2.101); null before any is opened. */
    fun outlineOpen(): Set<Long>? = storageGet("outline-open")?.split(',')?.mapNotNull { it.toLongOrNull() }?.toSet()

    fun setOutlineOpen(open: Set<Long>) = storageSet("outline-open", open.joinToString(","))

    /** Whether the outline, not the map, is showing. */
    var outline: Boolean
        get() = storageGet("outline") == "1"
        set(v) = storageSet("outline", if (v) "1" else null)
}
