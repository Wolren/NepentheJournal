package app.journal.ui.session

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.journal.ui.components.*
import app.journal.ui.components.routeColor
import app.journal.model.CustomUnit
import app.journal.model.Dose
import app.journal.model.StomachFullness
import app.journal.model.Substance
import app.journal.model.SubstanceSearch
import app.journal.util.currentTimeMillis
import app.journal.util.platformDeviceOrigin
import app.journal.util.typicalDoseBand
import kotlinx.coroutines.launch

val ROA_OPTIONS = listOf(
    "Oral", "Sublingual", "Insufflated", "Inhaled", "Vaporized",
    "Intranasal", "Intramuscular", "Intravenous", "Subcutaneous",
    "Rectal", "Transdermal", "Buccal"
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RoaDropdown(
    selected: String,
    onSelect: (String) -> Unit,
    expanded: Boolean,
    onExpandedChange: (Boolean) -> Unit
) {
    val selectedColor = routeColor(selected)
    Text("Route", style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant)
    Spacer(Modifier.height(4.dp))
    ExposedDropdownMenuBox(
        expanded = expanded,
        onExpandedChange = onExpandedChange
    ) {
        OutlinedTextField(
            value = selected,
            onValueChange = {},
            readOnly = true,
            trailingIcon = {
                Row(verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    Surface(modifier = Modifier.size(8.dp), shape = CircleShape, color = selectedColor) {}
                    ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded)
                }
            },
            modifier = Modifier.menuAnchor().fillMaxWidth(),
            singleLine = true
        )
        ExposedDropdownMenu(
            expanded = expanded,
            onDismissRequest = { onExpandedChange(false) }
        ) {
            ROA_OPTIONS.forEach { option ->
                val color = routeColor(option)
                DropdownMenuItem(
                    leadingIcon = {
                        Surface(modifier = Modifier.size(10.dp), shape = CircleShape, color = color) {}
                    },
                    text = { Text(option) },
                    onClick = { onSelect(option); onExpandedChange(false) }
                )
            }
        }
    }
}

val UNIT_OPTIONS = listOf("µg", "mg", "g", "ml", "drops", "IU", "tablets", "blotters", "sprays", "capsules", "hits", "lines", "seeds", "ounces", "grams", "nanograms")

/**
 * Full-screen dialog for adding or editing a dose within a session.
 * Encapsulates substance selector, amount, ROA, stomach fullness, redose, estimate.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DoseEditDialog(
    substances: List<Substance>,
    sessionStartTime: Long,
    initialDose: Dose?,
    onDismiss: () -> Unit,
    onSave: (Dose) -> Unit,
    customUnits: List<CustomUnit> = emptyList(),
) {
    var selectedSubstanceId by remember { mutableStateOf(initialDose?.substanceId ?: "") }
    var amount by remember { mutableStateOf(initialDose?.amount?.toString() ?: "") }
    var unit by remember { mutableStateOf(initialDose?.unit ?: "mg") }
    // A unit picked by hand outranks the substance default until the substance changes.
    var unitChosen by remember { mutableStateOf(initialDose != null) }
    var roa by remember { mutableStateOf(initialDose?.routeOfAdministration ?: "Oral") }
    var isRedose by remember { mutableStateOf(initialDose?.redosing ?: false) }
    var isEstimate by remember { mutableStateOf(initialDose?.isDoseEstimate ?: false) }
    var estimateStddev by remember { mutableStateOf(initialDose?.estimatedDoseStandardDeviation?.toString() ?: "") }
    var substanceSearch by remember { mutableStateOf("") }
    var stomachFullness by remember { mutableStateOf(initialDose?.stomachFullness) }
    var expandedStomach by remember { mutableStateOf(false) }
    var expandedUnit by remember { mutableStateOf(false) }
    var expandedRoa by remember { mutableStateOf(false) }
    var doseTimestamp by remember {
        mutableStateOf(initialDose?.timestamp ?: sessionStartTime)
    }

    val filtered = remember(substanceSearch, substances) {
        // Ranked, so the exact compound comes before its analogs.
        if (substanceSearch.isBlank()) emptyList()
        else SubstanceSearch.rank(substances, substanceSearch)
    }

    val chosenSubstance = substances.find { it.id == selectedSubstanceId }
    // Bands carry the source's own unit, so a new row starts the way the substance is dosed.
    val typicalBand = chosenSubstance?.let { typicalDoseBand(it.dosageBands) }

    fun buildDose(): Dose? {
        val amt = amount.toDoubleOrNull() ?: return null
        if (!amt.isFinite() || amt < 0.0) return null
        if (selectedSubstanceId.isBlank()) return null
        val now = currentTimeMillis()
        val customUnit = customUnits.find { it.substanceId == selectedSubstanceId && it.name == unit }
        return Dose(
            id = initialDose?.id ?: "dose:${now}",
            sessionId = initialDose?.sessionId ?: "",
            substanceId = selectedSubstanceId,
            routeOfAdministration = roa,
            amount = amt,
            unit = unit,
            timestamp = doseTimestamp,
            redosing = isRedose,
            isDoseEstimate = isEstimate,
            estimatedDoseStandardDeviation = if (isEstimate) {
                estimateStddev.toDoubleOrNull()?.takeIf { it.isFinite() && it >= 0.0 }
            } else null,
            createdAt = initialDose?.createdAt ?: now,
            updatedAt = now,
            deviceOrigin = platformDeviceOrigin(),
            stomachFullness = stomachFullness,
            customUnitId = customUnit?.id
        )
    }

    val parsedAmount = amount.toDoubleOrNull()
    val amountValid = parsedAmount != null && parsedAmount.isFinite() && parsedAmount >= 0.0
    val stddevValid = !isEstimate || estimateStddev.isBlank() ||
        estimateStddev.toDoubleOrNull()?.let { it.isFinite() && it >= 0.0 } == true

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initialDose != null) "Edit Dose" else "Add Dose") },
        text = {
            val dialogScroll = rememberLazyListState()
            Box(modifier = Modifier.fillMaxWidth()) {
            LazyColumn(
                state = dialogScroll,
                modifier = Modifier.fillMaxWidth().heightIn(max = 480.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                item {
                    Text("Substance", style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.height(4.dp))
                    OutlinedTextField(
                        value = if (selectedSubstanceId.isNotEmpty())
                            substances.find { it.id == selectedSubstanceId }?.name ?: substanceSearch
                        else substanceSearch,
                        onValueChange = {
                            substanceSearch = it
                            selectedSubstanceId = ""
                        },
                        placeholder = { Text("Search substance...") },
                        trailingIcon = {
                            if (selectedSubstanceId.isNotEmpty()) {
                                IconButton(onClick = {
                                    selectedSubstanceId = ""
                                    substanceSearch = ""
                                }) {
                                    Icon(Icons.Default.Close, contentDescription = "Clear",
                                        modifier = Modifier.size(16.dp))
                                }
                            } else {
                                Icon(Icons.Default.Search, contentDescription = "Search",
                                    modifier = Modifier.size(20.dp))
                            }
                        },
                        modifier = Modifier.fillMaxWidth().testTag("dose-substance"),
                        singleLine = true
                    )
                }
                if (selectedSubstanceId.isEmpty() && substanceSearch.isNotBlank()) {
                    if (filtered.isEmpty()) {
                        item {
                            Text("No substances match",
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.padding(vertical = 6.dp))
                        }
                    } else {
                        item {
                            Card(
                                colors = CardDefaults.cardColors(
                                    containerColor = MaterialTheme.colorScheme.surface
                                ),
                                elevation = CardDefaults.cardElevation(defaultElevation = 4.dp),
                                shape = cardShape(),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                val scrollState = rememberScrollState()
                                Column(
                                    modifier = Modifier.heightIn(max = 200.dp).verticalScroll(scrollState)
                                ) {
                                    filtered.take(50).forEachIndexed { idx, sub ->
                                        Surface(
                                            onClick = {
                                                selectedSubstanceId = sub.id
                                                substanceSearch = ""
                                                unitChosen = false
                                                typicalDoseBand(sub.dosageBands)?.let { unit = it.unit }
                                            },
                                            color = Color.Transparent,
                                            modifier = Modifier.fillMaxWidth()
                                        ) {
                                            Text(
                                                sub.name,
                                                style = MaterialTheme.typography.bodyMedium,
                                                fontWeight = FontWeight.Medium,
                                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)
                                            )
                                        }
                                        if (idx < filtered.size - 1 && idx < 49) {
                                            HorizontalDivider(
                                                modifier = Modifier.padding(horizontal = 14.dp),
                                                thickness = 0.5.dp,
                                                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)
                                            )
                                        }
                                    }
                                    if (filtered.size > 50) {
                                        Text(
                                            "+ ${filtered.size - 50} more...",
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            style = MaterialTheme.typography.labelSmall,
                                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedTextField(
                            value = amount,
                            onValueChange = { amount = it },
                            label = { Text("Amount") },
                            singleLine = true,
                            modifier = Modifier.weight(1f).testTag("dose-amount")
                        )
                        ExposedDropdownMenuBox(
                            expanded = expandedUnit,
                            onExpandedChange = { expandedUnit = it },
                            modifier = Modifier.weight(1f)
                        ) {
                            OutlinedTextField(
                                value = unit,
                                onValueChange = { unit = it; unitChosen = true },
                                label = { Text("Unit") },
                                singleLine = true,
                                trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expandedUnit) },
                                modifier = Modifier.menuAnchor().fillMaxWidth().testTag("dose-unit")
                            )
                            ExposedDropdownMenu(
                                expanded = expandedUnit,
                                onDismissRequest = { expandedUnit = false }
                            ) {
                                UNIT_OPTIONS.forEach { opt ->
                                    DropdownMenuItem(
                                        text = { Text(opt) },
                                        onClick = { unit = opt; unitChosen = true; expandedUnit = false }
                                    )
                                }
                                if (customUnits.isNotEmpty()) {
                                    HorizontalDivider()
                                    val filteredCustom = customUnits.filter { it.substanceId == selectedSubstanceId }
                                    if (filteredCustom.isNotEmpty()) {
                                        DropdownMenuItem(
                                            text = { Text("Custom", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant) },
                                            onClick = {},
                                            enabled = false,
                                        )
                                        filteredCustom.forEach { cu ->
                                            DropdownMenuItem(
                                                text = { Text(cu.name) },
                                                onClick = { unit = cu.name; unitChosen = true; expandedUnit = false },
                                            )
                                        }
                                        if (customUnits.any { it.substanceId != selectedSubstanceId }) {
                                            DropdownMenuItem(
                                                text = { Text("(define in Settings)", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant) },
                                                onClick = { expandedUnit = false },
                                                enabled = false,
                                            )
                                        }
                                    } else {
                                        DropdownMenuItem(
                                            text = { Text("No custom units - add in Settings", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant) },
                                            onClick = { expandedUnit = false },
                                            enabled = false,
                                        )
                                    }
                                }
                            }
                        }
                    }
                    if (typicalBand != null) {
                        Text(
                            "Typical ${typicalBand.text}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.testTag("dose-typical").padding(top = 4.dp)
                        )
                    }
                }

                item { RoaDropdown(selected = roa, onSelect = { roa = it }, expanded = expandedRoa, onExpandedChange = { expandedRoa = it }) }

                item {
                    TimeField(
                        label = "Dose time",
                        epochMs = doseTimestamp,
                        onChanged = { doseTimestamp = it },
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                item {
                    Text("Stomach fullness", style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.height(4.dp))
                    ExposedDropdownMenuBox(
                        expanded = expandedStomach,
                        onExpandedChange = { expandedStomach = it }
                    ) {
                        OutlinedTextField(
                            value = stomachFullness?.label ?: "Not specified",
                            onValueChange = {},
                            readOnly = true,
                            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expandedStomach) },
                            modifier = Modifier.menuAnchor().fillMaxWidth(),
                            singleLine = true
                        )
                        ExposedDropdownMenu(
                            expanded = expandedStomach,
                            onDismissRequest = { expandedStomach = false }
                        ) {
                            DropdownMenuItem(
                                text = { Text("Not specified") },
                                onClick = { stomachFullness = null; expandedStomach = false }
                            )
                            StomachFullness.entries.forEach { sf ->
                                DropdownMenuItem(
                                    text = { Text(sf.label) },
                                    onClick = { stomachFullness = sf; expandedStomach = false }
                                )
                            }
                        }
                    }
                }

                item {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Checkbox(checked = isRedose, onCheckedChange = { isRedose = it })
                        Text("Redose", style = MaterialTheme.typography.bodyMedium)
                    }
                }

                item {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Checkbox(checked = isEstimate, onCheckedChange = { isEstimate = it })
                        Text("Estimated dose", style = MaterialTheme.typography.bodyMedium)
                    }
                }

                if (isEstimate) {
                    item {
                        OutlinedTextField(
                            value = estimateStddev,
                            onValueChange = { estimateStddev = it },
                            label = { Text("Std deviation (±)") },
                            placeholder = { Text("e.g. 10") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }
            DesktopScrollbar(dialogScroll)
            }
        },
        confirmButton = {
            AppTextButton(
                onClick = {
                    val dose = buildDose()
                    if (dose != null) onSave(dose)
                },
                enabled = selectedSubstanceId.isNotBlank() && amountValid && stddevValid,
                modifier = Modifier.testTag("dose-save")
            ) { Text("Save") }
        },
        dismissButton = {
            AppTextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}
