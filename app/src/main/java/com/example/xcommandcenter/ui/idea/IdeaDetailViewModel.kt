package com.example.xcommandcenter.ui.idea

import com.example.xcommandcenter.domain.PlanTree
import com.example.xcommandcenter.domain.ItemRef
import android.net.Uri
import com.example.xcommandcenter.data.backup.BackupRepository
import com.example.xcommandcenter.data.backup.IdeaNetworkFiles
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import com.example.xcommandcenter.data.entity.IdeaEntity
import com.example.xcommandcenter.data.entity.IdeaListItemEntity
import com.example.xcommandcenter.data.repository.IdeaRepository
import com.example.xcommandcenter.data.repository.LinkRepository
import com.example.xcommandcenter.data.repository.ReminderRepository
import com.example.xcommandcenter.data.repository.TagRepository
import com.example.xcommandcenter.domain.IdeaKind
import com.example.xcommandcenter.domain.ItemType
import com.example.xcommandcenter.ui.common.ItemCardSource
import com.example.xcommandcenter.ui.common.ItemDetailViewModel
import com.example.xcommandcenter.ui.common.ListLine
import com.example.xcommandcenter.ui.common.ListLines
import com.example.xcommandcenter.ui.navigation.Routes
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class IdeaDetailViewModel(
    savedStateHandle: SavedStateHandle,
    private val repository: IdeaRepository,
    links: LinkRepository,
    tags: TagRepository,
    cards: ItemCardSource,
    private val reminderRepo: ReminderRepository,
    private val backup: BackupRepository? = null,
) : ItemDetailViewModel(savedStateHandle, ItemType.IDEA, links, tags, cards, reminderRepo) {

    var idea by mutableStateOf(
        IdeaEntity(title = "", parentId = savedStateHandle.get<Long>(Routes.ARG_PARENT)?.takeIf { it != 0L }),
    )
        private set

    /** Whether the idea is starred (§2.97). Changed at once, not with Save: a bookmark, not an edit. */
    var starred by mutableStateOf(false)
        private set

    /** The idea's list, edited here and saved with the idea. */
    var list by mutableStateOf<List<ListLine>>(emptyList())
        private set

    private val lines = ListLines()

    /** All ideas, for the "Under" picker and the list of ideas under this one. */
    val allIdeas: StateFlow<List<IdeaEntity>> = repository.observeAll()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    init {
        val id = itemId.value
        if (id != 0L) {
            viewModelScope.launch {
                idea = repository.get(id) ?: return@launch onMissing()
                starred = idea.starredAt != null
                list = repository.listItems(id).map { lines.line(it.text) }
                markClean()
            }
        }
        markClean()
    }

    override fun formState(): Any = idea to list

    override val selfName: String get() = "This ${idea.kind.label.lowercase()}"

    fun update(transform: (IdeaEntity) -> IdeaEntity) {
        idea = transform(idea)
    }

    fun toggleStar() {
        val id = itemId.value.takeIf { it != 0L } ?: return
        starred = !starred
        val now = starred
        viewModelScope.launch { repository.setStarred(id, now) }
    }

    fun addListItem(text: String) {
        list = lines.add(list, text)
    }

    fun updateListItem(key: Long, transform: (ListLine) -> ListLine) {
        list = lines.update(list, key, transform)
    }

    fun removeListItem(key: Long) {
        list = lines.remove(list, key)
    }

    fun moveListItem(from: Int, to: Int) {
        list = lines.move(list, from, to)
    }

    /**
     * Puts existing ideas under this one straight away, like linking: they keep everything else.
     * Only for a saved idea; the picker leaves out this idea and the ones above it.
     */
    fun addUnder(ids: List<Long>) {
        val parentId = itemId.value
        if (parentId == 0L || ids.isEmpty()) return
        viewModelScope.launch {
            try {
                ids.forEach { repository.moveUnder(it, parentId) }
            } catch (e: IllegalArgumentException) {
                message = e.message
            }
        }
    }

    fun save(close: Boolean) {
        if (idea.title.isBlank()) {
            message = "Write the idea first"
            return
        }
        val toSave = idea.copy(id = itemId.value, title = idea.title.trim(), body = idea.body.trim())
        val listItems = list.filter { it.text.isNotBlank() }.map { IdeaListItemEntity(ideaId = itemId.value, position = 0, text = it.text.trim()) }
        viewModelScope.launch {
            try {
                onSaved(repository.save(toSave, listItems), close)
            } catch (e: IllegalArgumentException) {
                message = e.message
            }
        }
    }

    /** A file name for this idea's network: its title, made safe for a file name, and the date. */
    fun networkFileName(): String = IdeaNetworkFiles.name(idea.title)

    /** Writes this idea and everything under it, as saved, to [uri] (see [IdeaNetwork]). */
    fun exportNetwork(uri: Uri) {
        val id = itemId.value
        val backup = backup ?: return
        if (id == 0L) return
        viewModelScope.launch {
            message = try {
                val count = backup.exportIdeas(uri, id)
                "Exported ${if (count == 1) "1 idea" else "$count ideas"}."
            } catch (e: Exception) {
                "Export failed: ${e.message ?: e.javaClass.simpleName}"
            }
        }
    }

    /** The note this idea became, to open in its place (§2.85). */
    var turnedInto by mutableStateOf<ItemRef?>(null)
        private set

    /** What turning into a note did, said once the note opens. */
    var turnedMessage: String? = null
        private set

    /**
     * Saves the idea, then makes it and the ideas under it one note (§2.85): those ideas as an
     * indented list in its text, or with [asList] as its list. The ideas go to the recycle bin.
     */
    fun turnIntoNote(asList: Boolean) {
        if (idea.title.isBlank()) {
            message = "Write the idea first"
            return
        }
        val toSave = idea.copy(id = itemId.value, title = idea.title.trim(), body = idea.body.trim())
        val listItems = list.filter { it.text.isNotBlank() }.map { IdeaListItemEntity(ideaId = itemId.value, position = 0, text = it.text.trim()) }
        viewModelScope.launch {
            try {
                val id = repository.save(toSave, listItems)
                reminderRepo.replace(ItemRef(ItemType.IDEA, id), reminders)
                markClean()
                val under = PlanTree.subtreeIds(id, allIdeas.value, { it.id }, { it.parentId }).size - 1
                repository.toNote(id, asList)?.let { noteId ->
                    turnedMessage = when (under) {
                        0 -> "Turned into a note"
                        1 -> "Turned into a note; the idea under it is in the recycle bin"
                        else -> "Turned into a note; the $under ideas under it are in the recycle bin"
                    }
                    turnedInto = ItemRef(ItemType.NOTE, noteId)
                }
            } catch (e: IllegalArgumentException) {
                message = e.message
            }
        }
    }

    fun delete() = deleteThen { repository.delete(it) }

    /** How many ideas are below this one, for offering to delete them with it. */
    fun belowCount(): Int = itemId.value.takeIf { it != 0L }?.let { id ->
        PlanTree.subtreeIds(id, allIdeas.value, { it.id }, { it.parentId }).size - 1
    } ?: 0

    fun deleteWithBelow() = deleteThen { repository.deleteWithBelow(it) }
}
