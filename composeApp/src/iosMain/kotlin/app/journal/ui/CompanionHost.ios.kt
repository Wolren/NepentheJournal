package app.journal.ui

import androidx.compose.runtime.Composable

/** iOS releases carry no companion: no pet sheet, no settings card, no overlay. */
@Composable
actual fun CompanionOverlay(running: Boolean) = Unit

/** iOS releases carry no companion: no pet sheet, no settings card, no overlay. */
@Composable
actual fun CompanionSettingsCard() = Unit
