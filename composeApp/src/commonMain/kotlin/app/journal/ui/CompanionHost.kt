package app.journal.ui

import androidx.compose.runtime.Composable

/** Draws the floating companion where it ships; a phone has none, so this draws nothing. */
@Composable
expect fun CompanionOverlay(running: Boolean)

/** Draws the companion settings card where it ships; a phone has none, so this draws nothing. */
@Composable
expect fun CompanionSettingsCard()
