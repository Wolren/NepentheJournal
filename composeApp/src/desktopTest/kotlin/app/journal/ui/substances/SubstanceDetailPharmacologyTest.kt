package app.journal.ui.substances

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.runComposeUiTest
import app.journal.catalog.CatalogSource
import app.journal.data.JournalRepository
import app.journal.ui.LocalJournalRepository
import kotlin.test.Test
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The startup row arrives without the heavy pharmacology blocks, so the detail screen
 * has to fetch them itself. Without that wiring the card never renders at all.
 */
@OptIn(ExperimentalTestApi::class)
class SubstanceDetailPharmacologyTest {

    @Test
    fun theDetailScreenDecodesTheHeavyBlocksOnOpen() = runComposeUiTest {
        if (System.getProperty("nepenthe.catalog") == null) return@runComposeUiTest
        val repo = JournalRepository()
        val core = CatalogSource.loadSubstances(withPayload = false).first { it.id == "cid:5761" }
        assertNull(core.pdspData, "the startup row must not carry the heavy blocks")
        repo.upsertSubstance(core)

        setContent {
            CompositionLocalProvider(LocalJournalRepository provides repo) {
                MaterialTheme {
                    SubstanceDetailScreen(repo = repo, substanceId = "cid:5761", onBack = {})
                }
            }
        }
        waitForIdle()

        // The card only exists once the payload lands; scroll until the async decode reaches it.
        var reached = false
        waitUntil(timeoutMillis = 10_000) {
            reached = runCatching {
                onNodeWithTag("screen-list").performScrollToNode(hasText("Pharmacology", substring = true))
            }.isSuccess
            reached
        }
        assertTrue(reached, "the pharmacology card never appeared, so the on-demand decode did not reach the screen")
        onNode(hasText("Pharmacology") and hasClickAction()).assertExists()
    }
}
