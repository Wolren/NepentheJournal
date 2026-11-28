package app.journal.ui.dashboard

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.runComposeUiTest
import app.journal.data.JournalRepository
import app.journal.model.Dose
import app.journal.model.Substance
import app.journal.ui.LocalJournalRepository
import app.journal.util.currentTimeMillis
import kotlin.test.Test

/**
 * The reported bug: the dashboard read MEDIUM the moment 2 mg of LSD was logged,
 * whatever the dose. The card must now climb with the dose and the elapsed time.
 */
@OptIn(ExperimentalTestApi::class)
class DashboardToleranceCardTest {

    private val hourMs = 3_600_000L

    private fun lsd() = Substance(
        id = "cid:5761", createdAt = 0L, updatedAt = 0L, deviceOrigin = "test",
        name = "LSD", substanceClass = listOf("Classical Psychedelic"),
        dosageBands = mapOf("common" to "75-150 µg"),
        crossTolerances = listOf(
            "Full tolerance: almost immediately after ingestion",
            "Zero tolerance: 5 days",
        ),
        cachedAt = 0L, sourceVersion = "test",
    )

    private fun repoWithDose(amount: Double, ageMs: Long): JournalRepository {
        val repo = JournalRepository()
        repo.upsertSubstance(lsd())
        repo.upsertDose(
            Dose(
                id = "d:1", createdAt = 0L, updatedAt = 0L, deviceOrigin = "test",
                sessionId = "s:1", substanceId = "cid:5761",
                routeOfAdministration = "Oral", amount = amount, unit = "µg",
                timestamp = currentTimeMillis() - ageMs,
            )
        )
        return repo
    }

    @Test
    fun twoMilligramsReadHighAnHourLaterAndNeverMediumAtTheInstant() = runComposeUiTest {
        // One hour in: the card must read HIGH, the level the old rule never reached for one dose.
        val repo = repoWithDose(2_000.0, hourMs)
        setContent {
            CompositionLocalProvider(LocalJournalRepository provides repo) {
                DashboardScreen(repo = repo)
            }
        }
        onNodeWithTag("dashboard-list").performScrollToNode(hasText("Tolerance Overview"))
        // The model runs off the composition, so the card lands a dispatcher round trip later.
        waitUntil(timeoutMillis = 5_000) {
            onAllNodesWithText("HIGH").fetchSemanticsNodes().isNotEmpty()
        }
        onNodeWithText("MED").assertDoesNotExist()
    }

    @Test
    fun aTypicalDoseReadsLowNotMedium() = runComposeUiTest {
        val repo = repoWithDose(100.0, hourMs)
        setContent {
            CompositionLocalProvider(LocalJournalRepository provides repo) {
                DashboardScreen(repo = repo)
            }
        }
        onNodeWithTag("dashboard-list").performScrollToNode(hasText("Tolerance Overview"))
        waitUntil(timeoutMillis = 5_000) {
            onAllNodesWithText("LOW").fetchSemanticsNodes().isNotEmpty()
        }
        onNodeWithText("MED").assertDoesNotExist()
    }
}
