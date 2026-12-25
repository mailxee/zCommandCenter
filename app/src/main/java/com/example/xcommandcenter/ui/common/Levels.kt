package com.example.xcommandcenter.ui.common

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.xcommandcenter.XCommandCenterApp
import com.example.xcommandcenter.domain.ItemRef
import com.example.xcommandcenter.domain.ItemType
import com.example.xcommandcenter.domain.Visibility
import com.example.xcommandcenter.domain.VisibilityRules
import kotlinx.coroutines.launch

/**
 * "Website" card of a detail screen (§2.101): who may see this item on zwaheed.com. Applies at
 * once, like completing a plan: it is not part of the form.
 */
@Composable
fun LevelSection(viewModel: ItemDetailViewModel) {
    val id = viewModel.itemId.collectAsStateWithLifecycle().value
    val type = viewModel.type
    val repository = (LocalContext.current.applicationContext as XCommandCenterApp).container.levelRepository
    val levels by repository.levels.collectAsStateWithLifecycle(emptyMap())
    val chosen by repository.chosen.collectAsStateWithLifecycle(emptyMap())
    val scope = rememberCoroutineScope()
    val ref = ItemRef(type, id)
    val shown = levels[ref]
    val own = chosen[ref]
    val cap = VisibilityRules.cap(type)

    Card(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 12.dp)) {
            Text("Website", style = MaterialTheme.typography.titleMedium)
            when {
                id == 0L -> Hint("Save this item to choose who sees it on your website. Until then it would be ${VisibilityRules.default(type).label}.")
                !VisibilityRules.choosable(type) -> Hint("A chapter follows its book: ${shown?.label ?: "…"}.")
                else -> {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 4.dp)) {
                        if (VisibilityRules.isTree(type)) {
                            FilterChip(own == null, { scope.launch { repository.set(ref, null) } }, label = { Text("Same as above") })
                        }
                        Visibility.entries.filter { it <= cap }.forEach { level ->
                            FilterChip(own == level, { scope.launch { repository.set(ref, level) } }, label = { Text(level.label) })
                        }
                    }
                    shown?.let { Hint(explain(type, it, own)) }
                }
            }
        }
    }
}

private fun explain(type: ItemType, shown: Visibility, own: Visibility?): String {
    val what = "Shown as ${shown.label}: ${shown.description.replaceFirstChar { it.lowercase() }}"
    val above = if (type == ItemType.IDEA) "the idea above it" else "the plan above it"
    val why = when {
        own == null && VisibilityRules.isTree(type) -> " It follows $above, or starts at Me at the top."
        own != null && own > shown -> " Kept to ${shown.label} by $above."
        else -> ""
    }
    val never = if (VisibilityRules.cap(type) < Visibility.PUBLIC) " ${type.tabLabel} are never public." else ""
    return what + why + never
}
