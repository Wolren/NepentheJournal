package app.journal.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.journal.ui.pet.CompanionCard
import app.journal.ui.pet.PetCompanion
import app.journal.ui.pet.PetCorner
import app.journal.ui.pet.PetManager
import app.journal.ui.pet.PetState

/** The desktop build ships the companion; it draws only after the user switches it on. */
@Composable
actual fun CompanionOverlay(running: Boolean) {
    val settings by PetManager.instance.settings.collectAsState()
    if (!settings.enabled) return
    Box(
        modifier = Modifier.fillMaxSize().padding(20.dp),
        contentAlignment = when (settings.corner) {
            PetCorner.TOP_START -> Alignment.TopStart
            PetCorner.TOP_END -> Alignment.TopEnd
            PetCorner.BOTTOM_START -> Alignment.BottomStart
            PetCorner.BOTTOM_END -> Alignment.BottomEnd
        }
    ) {
        PetCompanion(state = if (running) PetState.RUNNING else PetState.IDLE)
    }
}

/** The desktop settings card: pick a pet, size it, and pin it to a corner. */
@Composable
actual fun CompanionSettingsCard() {
    CompanionCard()
}
