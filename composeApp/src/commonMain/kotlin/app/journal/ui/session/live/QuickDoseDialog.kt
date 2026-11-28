package app.journal.ui.session.live

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.journal.data.JournalRepository
import app.journal.data.IJournalRepository
import app.journal.model.Dose
import app.journal.model.Session
import app.journal.model.Substance
import app.journal.model.SubstanceSearch
import app.journal.model.TimelineEvent
import app.journal.model.TimelineEventType
import app.journal.ui.components.*
import app.journal.util.currentTimeMillis
import app.journal.util.platformDeviceOrigin
import app.journal.util.typicalDoseBand

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun QuickDoseDialog(
    substances: List<Substance>,
    session: Session,
    repo: IJournalRepository,
    onDismiss: () -> Unit,
) {
    val now = currentTimeMillis()
    var selectedSubstanceId by remember { mutableStateOf("") }
    var customSubstanceName by remember { mutableStateOf("") }
    var amount by remember { mutableStateOf("") }
    var unit by remember { mutableStateOf("mg") }
    // A unit picked by hand outranks the substance default until the substance changes.
    var unitChosen by remember { mutableStateOf(false) }
    var route by remember { mutableStateOf("Oral") }
    var note by remember { mutableStateOf("") }
    var doseMinutesAgo by remember { mutableStateOf("") }

    val roaOptions = listOf("Oral", "Sublingual", "Insufflated", "Inhaled", "Vaporized",
        "Intranasal", "Intramuscular", "Intravenous", "Rectal")

    val chosenSubstanceId = if (selectedSubstanceId.isNotBlank()) selectedSubstanceId
        else if (customSubstanceName.isNotBlank()) "live:${customSubstanceName.lowercase().replace(" ", "_")}"
        else ""
    // Bands carry the source's own unit, so the row starts the way the substance is dosed.
    val typicalBand = substances.find { it.id == selectedSubstanceId }?.let { typicalDoseBand(it.dosageBands) }
    val parsedAmount = amount.toDoubleOrNull()
    val amountValid = parsedAmount != null && parsedAmount.isFinite() && parsedAmount >= 0.0
    val canSubmit = chosenSubstanceId.isNotBlank() && amountValid

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Log Dose") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (substances.isNotEmpty()) {
                    var expanded by remember { mutableStateOf(false) }
                    var query by remember { mutableStateOf("") }
                    val filtered = remember(substances, query, selectedSubstanceId) {
                        val q = (query.ifBlank {
                            substances.find { it.id == selectedSubstanceId }?.name ?: ""
                        }).lowercase()
                        if (q.isBlank()) substances
                        else SubstanceSearch.rank(substances, q)
                    }
                    ExposedDropdownMenuBox(expanded = expanded, onExpandedChange = { expanded = it }) {
                        OutlinedTextField(value = if (selectedSubstanceId.isNotBlank())
                                substances.find { it.id == selectedSubstanceId }?.name ?: "" else query,
                            onValueChange = { query = it; selectedSubstanceId = ""; expanded = true },
                            label = { Text("Substance (type to search)") }, singleLine = true,
                            trailingIcon = {
                                if (selectedSubstanceId.isNotBlank()) {
                                    IconButton(onClick = { selectedSubstanceId = ""; query = "" }) {
                                        Icon(Icons.Default.Clear, contentDescription = "Clear substance")
                                    }
                                } else ExposedDropdownMenuDefaults.TrailingIcon(expanded)
                            },
                            modifier = Modifier.menuAnchor().fillMaxWidth())
                        ExposedDropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                            filtered.take(50).forEach { sub ->
                                DropdownMenuItem(text = { Text(sub.name) },
                                    onClick = {
                                        selectedSubstanceId = sub.id
                                        query = ""
                                        expanded = false
                                        unitChosen = false
                                        typicalDoseBand(sub.dosageBands)?.let { unit = it.unit }
                                    })
                            }
                            if (filtered.size > 50) {
                                DropdownMenuItem(text = {
                                    Text("...${filtered.size - 50} more, keep typing to narrow",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }, onClick = {}, enabled = false)
                            }
                        }
                    }
                } else Text("No substances in database. Add one first.", color = MaterialTheme.colorScheme.error)

                OutlinedTextField(value = customSubstanceName, onValueChange = { customSubstanceName = it; if (it.isNotBlank()) selectedSubstanceId = "" },
                    label = { Text("Or type a new substance name") }, singleLine = true, modifier = Modifier.fillMaxWidth().testTag("quick-dose-custom"), enabled = selectedSubstanceId.isBlank())

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = amount, onValueChange = { amount = it }, label = { Text("Amount") }, singleLine = true, modifier = Modifier.weight(1f).testTag("quick-dose-amount"))
                    OutlinedTextField(value = unit, onValueChange = { unit = it; unitChosen = true }, label = { Text("Unit") }, singleLine = true, modifier = Modifier.width(80.dp).testTag("quick-dose-unit"))
                }
                if (typicalBand != null) {
                    Text("Typical ${typicalBand.text}", style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.testTag("quick-dose-typical"))
                }

                var routeExpanded by remember { mutableStateOf(false) }
                ExposedDropdownMenuBox(expanded = routeExpanded, onExpandedChange = { routeExpanded = it }) {
                    OutlinedTextField(value = route, onValueChange = {}, readOnly = true, label = { Text("Route") },
                        trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(routeExpanded) }, modifier = Modifier.menuAnchor().fillMaxWidth())
                    ExposedDropdownMenu(expanded = routeExpanded, onDismissRequest = { routeExpanded = false }) {
                        roaOptions.forEach { opt -> DropdownMenuItem(text = { Text(opt) }, onClick = { route = opt; routeExpanded = false }) }
                    }
                }

                OutlinedTextField(value = note, onValueChange = { note = it }, label = { Text("Note (optional)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = doseMinutesAgo, onValueChange = { doseMinutesAgo = it.filter { c -> c.isDigit() } },
                        label = { Text("Min ago") }, singleLine = true, modifier = Modifier.width(100.dp), placeholder = { Text("0") })
                    Text("min ago (0 = now)", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        },
        confirmButton = {
            AppTextButton(onClick = {
                if (canSubmit) {
                    val trimmedName = customSubstanceName.trim()
                    // Typing a name that already exists must link to it, never fork a duplicate.
                    val resolvedId = if (selectedSubstanceId.isNotBlank()) selectedSubstanceId
                    else repo.substances.value.firstOrNull { it.name.equals(trimmedName, ignoreCase = true) }?.id
                        ?: "live:${trimmedName.lowercase().replace(" ", "_")}".also { id ->
                            val now2 = currentTimeMillis()
                            repo.upsertSubstance(Substance(id = id, name = trimmedName,
                                createdAt = now2, updatedAt = now2, deviceOrigin = platformDeviceOrigin(), cachedAt = now2, sourceVersion = "live"))
                        }
                    selectedSubstanceId = resolvedId
                    // A typed name that matched the library takes the library's typical unit too.
                    val resolved = repo.substances.value.firstOrNull { it.id == resolvedId }
                    val doseUnit = if (unitChosen) unit
                        else resolved?.let { typicalDoseBand(it.dosageBands)?.unit } ?: unit
                    val doseTime = now - (doseMinutesAgo.toLongOrNull() ?: 0L) * 60000L
                    repo.upsertDose(Dose(id = "dose:live:${now}_${session.id}", sessionId = session.id, substanceId = resolvedId,
                        routeOfAdministration = route, amount = parsedAmount ?: 0.0, unit = doseUnit,
                        timestamp = doseTime, createdAt = now, updatedAt = now, deviceOrigin = platformDeviceOrigin()))
                    val doseBody = listOfNotNull(
                        "$amount $doseUnit $route".takeIf { it.isNotBlank() },
                        note.ifBlank { null }
                    ).joinToString("\n")
                    val resolvedName = repo.substances.value.firstOrNull { it.id == resolvedId }?.name
                        ?: trimmedName
                    repo.upsertTimelineEvent(TimelineEvent(id = "event:dose:${now}_${session.id}", sessionId = session.id,
                        timestamp = doseTime, eventType = TimelineEventType.NOTE, label = "Dose: $resolvedName",
                        body = doseBody.ifBlank { null }, createdAt = now, updatedAt = now, deviceOrigin = platformDeviceOrigin()))
                    onDismiss()
                }
            }, enabled = canSubmit) { Text("Log") }
        },
        dismissButton = { AppTextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}
