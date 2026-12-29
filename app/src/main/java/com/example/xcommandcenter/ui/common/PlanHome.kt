package com.example.xcommandcenter.ui.common

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.takeOrElse
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.xcommandcenter.domain.ItemRef
import com.example.xcommandcenter.domain.ItemType
import com.example.xcommandcenter.domain.PlanRole

/**
 * "Plan" on a task's or habit's page (§2.106): the plan it is under, with the plans above it, and
 * Change. Every task and habit is under exactly one plan; one with none chosen goes under the
 * default plans when saved.
 */
@Composable
fun PlanHomeSection(viewModel: ItemDetailViewModel, onOpen: (ItemRef) -> Unit) {
    val path by viewModel.homePlan.collectAsStateWithLifecycle()
    var choosing by rememberSaveable { mutableStateOf(false) }
    SectionTitle("Plan")
    Row(verticalAlignment = Alignment.CenterVertically) {
        val plan = path.lastOrNull()
        if (plan == null) {
            val fallback = if (viewModel.type == ItemType.TASK) "${PlanRole.REST.title}, or ${PlanRole.RECURRING.title} if it repeats" else PlanRole.REST.title
            Text("None chosen: it goes under $fallback.", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        } else {
            Text(
                path.joinToString(" › ") { it.title },
                style = itemTextStyle(ItemType.PLAN, MaterialTheme.typography.bodyLarge),
                color = itemSpanStyle(ItemType.PLAN).color.takeOrElse { MaterialTheme.colorScheme.primary },
                modifier = Modifier.weight(1f).clickable { onOpen(plan.ref) },
            )
        }
        OutlinedButton(onClick = { choosing = true }) { Text("Change") }
    }
    if (choosing) {
        LinkPickerDialog(
            self = viewModel.ref,
            alreadyLinked = setOfNotNull(path.lastOrNull()?.ref),
            search = { _, q -> viewModel.searchPlans(q) },
            chapters = { kotlinx.coroutines.flow.flowOf(emptyList()) },
            tree = viewModel::treeOf,
            onPick = { viewModel.choosePlan(it.id); choosing = false },
            onDismiss = { choosing = false },
            onlyTab = ItemType.PLAN,
            onlyTitle = "Put under which plan?",
        )
    }
}
