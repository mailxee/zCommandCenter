package com.example.xcommandcenter.ui.decision

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.xcommandcenter.R
import com.example.xcommandcenter.data.entity.DecisionEntity
import com.example.xcommandcenter.domain.DecisionMatrix
import com.example.xcommandcenter.domain.DecisionStatus
import com.example.xcommandcenter.domain.DecisionVerdict
import com.example.xcommandcenter.domain.ItemRef
import com.example.xcommandcenter.domain.ItemType
import com.example.xcommandcenter.ui.AppViewModelProvider
import com.example.xcommandcenter.ui.common.DateField
import com.example.xcommandcenter.ui.common.DetailScaffold
import com.example.xcommandcenter.ui.common.LinkedItemsSection
import com.example.xcommandcenter.ui.common.PriorityField
import com.example.xcommandcenter.ui.common.RemindersSection
import com.example.xcommandcenter.ui.common.SectionTitle
import com.example.xcommandcenter.ui.common.TagsSection
import com.example.xcommandcenter.ui.common.display
import com.example.xcommandcenter.ui.common.tabAccent
import java.time.Instant
import java.time.ZoneId
import kotlin.math.roundToInt

/**
 * A decision's page (§2.105): the question and context, the options with their pros and cons, an
 * optional weighted matrix, prompts for thinking it through, then the choice and why. Once decided
 * that is shown as it was, with the review, notes and the decisions it revisits or that revisit it.
 */
@Composable
fun DecisionDetailScreen(
    onBack: () -> Unit,
    onOpen: (ItemRef) -> Unit,
    onCreateTask: (decisionId: Long) -> Unit,
    onRevisited: (ItemRef) -> Unit,
    viewModel: DecisionDetailViewModel = viewModel(factory = AppViewModelProvider.Factory),
) {
    val id by viewModel.itemId.collectAsStateWithLifecycle()
    val d = viewModel.decision
    val frozen = viewModel.frozen
    var confirmDecide by rememberSaveable { mutableStateOf(false) }
    var confirmRevisit by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(viewModel.revisited) {
        viewModel.revisited?.let {
            viewModel.revisitOpened()
            onRevisited(ItemRef(ItemType.DECISION, it))
        }
    }

    DetailScaffold(
        title = if (id == 0L) "New decision" else "Decision",
        viewModel = viewModel,
        onBack = onBack,
        onSave = viewModel::save,
        onDelete = if (id == 0L) null else viewModel::delete,
        menu = if (id != 0L && frozen) { close ->
            DropdownMenuItem(text = { Text("Revisit: decide again") }, onClick = { close(); confirmRevisit = true })
        } else null,
    ) {
        History(viewModel, onOpen)
        if (frozen) Frozen(viewModel) else Open(viewModel)

        if (!frozen) {
            HorizontalDivider()
            val why = viewModel.cannotDecide
            Button(onClick = { confirmDecide = true }, enabled = why == null, modifier = Modifier.fillMaxWidth()) { Text("Decide") }
            if (why != null) Text(why, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (id != 0L && frozen) {
            Review(viewModel)
            Notes(viewModel)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { onCreateTask(id) }) { Text("+ Task to act on it") }
                OutlinedButton(onClick = { confirmRevisit = true }) { Text("Revisit") }
            }
        }
        PriorityField(d.priority) { p -> viewModel.update { it.copy(priority = p) } }
        RemindersSection(viewModel)
        TagsSection(viewModel)
        LinkedItemsSection(viewModel, onOpen)
    }

    if (confirmDecide) {
        AlertDialog(
            onDismissRequest = { confirmDecide = false },
            title = { Text("Decide: ${viewModel.options.getOrNull(d.chosen)?.title.orEmpty()}?") },
            text = {
                Text(
                    "What you have written is then kept as it is, so your future self can see why. " +
                        "Later you can add notes, review how it went, or revisit it." +
                        (if (d.reasons.isBlank()) "\n\nYou haven't said why yet." else "") +
                        (if (d.reviewOn == null) "\n\nNo review date is set." else ""),
                )
            },
            confirmButton = { TextButton(onClick = { confirmDecide = false; viewModel.decide() }) { Text("Decide") } },
            dismissButton = { TextButton(onClick = { confirmDecide = false }) { Text("Not yet") } },
        )
    }
    if (confirmRevisit) {
        AlertDialog(
            onDismissRequest = { confirmRevisit = false },
            title = { Text("Revisit this decision?") },
            text = {
                Text(
                    "A new open decision starts from this one's question, context, options and criteria. " +
                        "This one stays as it is; once the new one is decided, this one is marked superseded.",
                )
            },
            confirmButton = { TextButton(onClick = { confirmRevisit = false; viewModel.revisit() }) { Text("Revisit") } },
            dismissButton = { TextButton(onClick = { confirmRevisit = false }) { Text("Cancel") } },
        )
    }
}

/** The decisions this one revisits and that revisit it. */
@Composable
private fun History(viewModel: DecisionDetailViewModel, onOpen: (ItemRef) -> Unit) {
    val later by viewModel.revisitedBy.collectAsStateWithLifecycle()
    val earlier = viewModel.revisits
    if (viewModel.decision.revisits != null) {
        HistoryLine("Revisits", earlier, onOpen, missing = "an earlier decision, now deleted")
    }
    later.forEach { HistoryLine(if (it.status.frozen) "Superseded by" else "Being revisited in", it, onOpen) }
}

@Composable
private fun HistoryLine(label: String, other: DecisionEntity?, onOpen: (ItemRef) -> Unit, missing: String = "") {
    Surface(
        shape = MaterialTheme.shapes.small,
        color = MaterialTheme.colorScheme.secondaryContainer,
        modifier = Modifier.fillMaxWidth().clickable(enabled = other != null) { other?.let { onOpen(ItemRef(ItemType.DECISION, it.id)) } },
    ) {
        Column(Modifier.padding(10.dp)) {
            Text(label, style = MaterialTheme.typography.labelMedium)
            Text(
                other?.let { "${it.question} · ${it.status.label}" + (it.decidedAt?.let { t -> ", " + day(t) } ?: "") } ?: missing,
                style = MaterialTheme.typography.bodyMedium,
            )
        }
    }
}

/** Everything that can be edited while the decision is open. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Open(viewModel: DecisionDetailViewModel) {
    val d = viewModel.decision
    OutlinedTextField(
        value = d.question,
        onValueChange = { v -> viewModel.update { it.copy(question = v) } },
        label = { Text("What are you deciding?") },
        modifier = Modifier.fillMaxWidth(),
    )
    OutlinedTextField(
        value = d.context,
        onValueChange = { v -> viewModel.update { it.copy(context = v) } },
        label = { Text("Context: why now, constraints, what you know and don't") },
        minLines = 2,
        modifier = Modifier.fillMaxWidth(),
    )
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text("Easy to undo", style = MaterialTheme.typography.bodyLarge)
            Text(
                if (d.reversible) "A two-way door: decide quickly, and adjust later." else "A one-way door: hard to undo, so take the time to weigh it.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Switch(checked = d.reversible, onCheckedChange = { v -> viewModel.update { it.copy(reversible = v) } })
    }

    SectionTitle("Options")
    val totals = viewModel.totals
    val best = DecisionMatrix.best(totals)
    viewModel.options.forEachIndexed { i, option ->
        OptionCard(viewModel, i, option, totals.getOrNull(i), best == i)
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(onClick = viewModel::addOption) { Text("+ Option") }
        if (!viewModel.weighing) OutlinedButton(onClick = viewModel::startWeighing) { Text("Weigh on criteria") }
    }
    if (viewModel.options.count { it.title.isNotBlank() } in 1..2) {
        Hint("Only two options? Is there a third, or a way to have both?")
    }

    if (viewModel.weighing) Criteria(viewModel)

    SectionTitle("Think it through")
    val prompts = if (d.reversible) DecisionMatrix.prompts.take(2) else DecisionMatrix.prompts
    prompts.forEach { Hint("• $it") }

    SectionTitle("The choice")
    OutlinedTextField(
        value = d.reasons,
        onValueChange = { v -> viewModel.update { it.copy(reasons = v) } },
        label = { Text("Why this option") },
        minLines = 2,
        modifier = Modifier.fillMaxWidth(),
    )
    OutlinedTextField(
        value = d.expected,
        onValueChange = { v -> viewModel.update { it.copy(expected = v) } },
        label = { Text("What you expect to happen") },
        modifier = Modifier.fillMaxWidth(),
    )
    Confidence(d.confidence) { c -> viewModel.update { it.copy(confidence = c) } }
    OutlinedTextField(
        value = d.premortem,
        onValueChange = { v -> viewModel.update { it.copy(premortem = v) } },
        label = { Text(if (d.reversible) "Pre-mortem (optional): if this fails, why?" else "Pre-mortem: a year on it has failed. Why?") },
        modifier = Modifier.fillMaxWidth(),
    )
    DateField("Review on", d.reviewOn, viewModel::setReviewOn)
}

@Composable
private fun OptionCard(viewModel: DecisionDetailViewModel, at: Int, option: OptionLine, total: Double?, best: Boolean) {
    val chosen = viewModel.decision.chosen == at
    OutlinedCard(
        border = if (chosen) BorderStroke(2.dp, tabAccent(ItemType.DECISION)) else androidx.compose.material3.CardDefaults.outlinedCardBorder(),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = option.title,
                    onValueChange = { v -> viewModel.updateOption(option.key) { it.copy(title = v) } },
                    label = { Text("Option ${at + 1}") },
                    singleLine = true,
                    modifier = Modifier.weight(1f),
                )
                IconButton(onClick = { viewModel.removeOption(option.key) }) {
                    Icon(painterResource(R.drawable.ic_close), contentDescription = "Remove option")
                }
            }
            OutlinedTextField(
                value = option.pros,
                onValueChange = { v -> viewModel.updateOption(option.key) { it.copy(pros = v) } },
                label = { Text("For") },
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = option.cons,
                onValueChange = { v -> viewModel.updateOption(option.key) { it.copy(cons = v) } },
                label = { Text("Against") },
                modifier = Modifier.fillMaxWidth(),
            )
            if (viewModel.weighing) {
                viewModel.criteria.filter { it.title.isNotBlank() }.forEach { c ->
                    ScoreRow(c.title, viewModel.scores[option.key to c.key]) { viewModel.score(option.key, c.key, it) }
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    total?.let { "Score ${(it * 100).roundToInt()}%" + if (best) " · highest" else "" } ?: "",
                    style = MaterialTheme.typography.labelLarge,
                    color = if (best) tabAccent(ItemType.DECISION) else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
                FilterChip(selected = chosen, onClick = { viewModel.choose(option.key) }, label = { Text(if (chosen) "Chosen" else "Choose") })
            }
        }
    }
}

@Composable
private fun Criteria(viewModel: DecisionDetailViewModel) {
    SectionTitle("Criteria")
    Hint("What matters here, and how much (1 to 5). Then score each option on each, 1 to 5. Your principles make good criteria.")
    viewModel.criteria.forEach { c ->
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = c.title,
                onValueChange = { v -> viewModel.updateCriterion(c.key) { it.copy(title = v) } },
                label = { Text("Criterion") },
                singleLine = true,
                modifier = Modifier.weight(1f),
            )
            IconButton(onClick = { viewModel.removeCriterion(c.key) }) {
                Icon(painterResource(R.drawable.ic_close), contentDescription = "Remove criterion")
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Weight", style = MaterialTheme.typography.bodyMedium)
            SingleChoiceSegmentedButtonRow(Modifier.weight(1f)) {
                (1..5).forEach { w ->
                    SegmentedButton(
                        selected = c.weight == w,
                        onClick = { viewModel.updateCriterion(c.key) { it.copy(weight = w) } },
                        shape = SegmentedButtonDefaults.itemShape(w - 1, 5),
                        icon = {},
                        label = { Text("$w") },
                    )
                }
            }
        }
    }
    OutlinedButton(onClick = viewModel::addCriterion) { Text("+ Criterion") }
}

/** A criterion's 1 to 5 for one option; tapping the chosen score again clears it. */
@Composable
private fun ScoreRow(criterion: String, score: Int?, onScore: (Int) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(criterion, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f), maxLines = 1)
        (DecisionMatrix.MIN..DecisionMatrix.MAX).forEach { s ->
            val on = score != null && s <= score
            Surface(
                shape = CircleShape,
                color = if (on) tabAccent(ItemType.DECISION) else MaterialTheme.colorScheme.surfaceVariant,
                modifier = Modifier.padding(horizontal = 2.dp).size(30.dp).clickable(onClickLabel = "Score $s") { onScore(s) },
            ) {
                Box30 { Text("$s", style = MaterialTheme.typography.labelMedium, color = if (on) MaterialTheme.colorScheme.surface else MaterialTheme.colorScheme.onSurfaceVariant) }
            }
        }
    }
}

@Composable
private fun Box30(content: @Composable () -> Unit) {
    androidx.compose.foundation.layout.Box(contentAlignment = Alignment.Center) { content() }
}

@Composable
private fun Confidence(value: Int?, onChange: (Int?) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("How sure: " + (value?.let { "$it%" } ?: "not said"), style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
        if (value != null) TextButton(onClick = { onChange(null) }) { Text("Clear") }
    }
    Slider(
        value = (value ?: 50).toFloat(),
        onValueChange = { onChange((it / 5).roundToInt() * 5) },
        valueRange = 0f..100f,
        steps = 19,
    )
}

/** The decision as it was made, then the review date. */
@Composable
private fun Frozen(viewModel: DecisionDetailViewModel) {
    val d = viewModel.decision
    Text(d.question, style = MaterialTheme.typography.titleLarge)
    val chosen = viewModel.options.getOrNull(d.chosen)
    Surface(shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.primaryContainer, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp)) {
            Text("Decided" + (d.decidedAt?.let { " on ${day(it)}" } ?: ""), style = MaterialTheme.typography.labelMedium)
            Text(chosen?.title ?: "—", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Text(
                listOfNotNull(
                    if (d.reversible) "Easy to undo" else "Hard to undo",
                    d.confidence?.let { "$it% sure" },
                ).joinToString(" · "),
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
    if (d.status == DecisionStatus.SUPERSEDED) Hint("A later decision replaced this one; see above.")
    Kept("Context", d.context)
    Kept("Why", d.reasons)
    Kept("Expected", d.expected)
    Kept("Pre-mortem", d.premortem)

    SectionTitle("Options weighed")
    val totals = viewModel.totals
    viewModel.options.forEachIndexed { i, o ->
        Column(Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
            Text(
                (if (i == d.chosen) "✓ " else "") + o.title + (totals.getOrNull(i)?.let { " · ${(it * 100).roundToInt()}%" } ?: ""),
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = if (i == d.chosen) FontWeight.SemiBold else FontWeight.Normal,
            )
            if (o.pros.isNotBlank()) Text("For: ${o.pros}", style = MaterialTheme.typography.bodySmall)
            if (o.cons.isNotBlank()) Text("Against: ${o.cons}", style = MaterialTheme.typography.bodySmall)
        }
    }
    if (viewModel.criteria.isNotEmpty()) {
        Text(
            "Weighed on " + viewModel.criteria.joinToString(", ") { "${it.title} (×${it.weight})" },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
    if (d.status == DecisionStatus.DECIDED) DateField("Review on", d.reviewOn, viewModel::setReviewOn)
}

@Composable
private fun Kept(label: String, text: String) {
    if (text.isBlank()) return
    Column {
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(text, style = MaterialTheme.typography.bodyLarge)
    }
}

/** Looking back: what happened, whether it was a good decision given what was known, and the lessons. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Review(viewModel: DecisionDetailViewModel) {
    val d = viewModel.decision
    if (d.status == DecisionStatus.SUPERSEDED && d.outcome.isBlank()) return
    HorizontalDivider()
    SectionTitle("Review")
    if (d.status == DecisionStatus.REVIEWED) {
        Text("Reviewed" + (d.reviewedAt?.let { " on ${day(it)}" } ?: ""), style = MaterialTheme.typography.labelMedium)
    }
    OutlinedTextField(
        value = d.outcome,
        onValueChange = { v -> viewModel.update { it.copy(outcome = v) } },
        label = { Text("What happened") },
        minLines = 2,
        modifier = Modifier.fillMaxWidth(),
    )
    Text("Given what you knew then, was it a good decision?", style = MaterialTheme.typography.bodyMedium)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        DecisionVerdict.entries.filter { it != DecisionVerdict.NONE }.forEach { v ->
            FilterChip(selected = d.verdict == v, onClick = { viewModel.setVerdict(v) }, label = { Text(v.label) })
        }
    }
    OutlinedTextField(
        value = d.lessons,
        onValueChange = { v -> viewModel.update { it.copy(lessons = v) } },
        label = { Text("Lessons for next time") },
        modifier = Modifier.fillMaxWidth(),
    )
    if (d.status == DecisionStatus.DECIDED) Button(onClick = viewModel::markReviewed) { Text("Mark as reviewed") }
}

/** Dated notes added after deciding; they leave the decision as it was. */
@Composable
private fun Notes(viewModel: DecisionDetailViewModel) {
    val notes by viewModel.notes.collectAsStateWithLifecycle()
    var text by rememberSaveable { mutableStateOf("") }
    SectionTitle("Notes since")
    notes.forEach { n ->
        Row(verticalAlignment = Alignment.Top) {
            Column(Modifier.weight(1f)) {
                Text(day(n.at), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(n.text, style = MaterialTheme.typography.bodyMedium)
            }
            IconButton(onClick = { viewModel.deleteNote(n.id) }) {
                Icon(painterResource(R.drawable.ic_close), contentDescription = "Delete note")
            }
        }
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        OutlinedTextField(value = text, onValueChange = { text = it }, label = { Text("Add a note") }, modifier = Modifier.weight(1f))
        TextButton(onClick = { viewModel.addNote(text); text = "" }, enabled = text.isNotBlank()) { Text("Add") }
    }
}

@Composable
private fun Hint(text: String) {
    Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

private fun day(millis: Long): String = Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()).toLocalDate().display()
