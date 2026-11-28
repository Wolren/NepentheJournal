package app.journal.ui.charts

import app.journal.data.ToleranceLevel
import app.journal.model.Dose
import app.journal.model.Substance
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The history chart replays the same kinetics the dashboard uses, one level per
 * day end. The numbers here are the model's, so a drift in either surface fails
 * both suites.
 */
class ToleranceBarsTest {

    private val dayMs = 86_400_000L
    private val here = 1_700_000_000_000L

    private fun lsd(id: String = "sub:1", name: String = "LSD") = Substance(
        id = id, createdAt = 0L, updatedAt = 0L, deviceOrigin = "test",
        name = name, substanceClass = listOf("Classical Psychedelic"),
        dosageBands = mapOf("common" to "75-150 µg"),
        crossTolerances = listOf(
            "Full tolerance: almost immediately after ingestion",
            "Zero tolerance: 5 days",
        ),
        cachedAt = 0L, sourceVersion = "test",
    )

    private val substances = mapOf("sub:1" to lsd())

    private fun dose(
        id: String,
        substanceId: String,
        timestamp: Long,
        amount: Double = 100.0,
        unit: String = "µg",
    ) = Dose(
        id = id, createdAt = 0L, updatedAt = 0L, deviceOrigin = "test",
        sessionId = "s:$id", substanceId = substanceId,
        routeOfAdministration = "Oral", amount = amount, unit = unit,
        timestamp = timestamp,
    )

    @Test
    fun noDosesYieldsNoRows() {
        assertTrue(buildToleranceRows(emptyList(), here, substances).isEmpty())
    }

    @Test
    fun aSubstanceMissingFromTheMapHasNoKinetics() {
        val rows = buildToleranceRows(listOf(dose("d:1", "sub:1", here - dayMs)), here, emptyMap())
        assertTrue(rows.isEmpty(), "without the substance there is no schedule to draw")
    }

    @Test
    fun aSingleTypicalDoseDecaysFromLow() {
        val rows = buildToleranceRows(
            listOf(dose("d:1", "sub:1", here - 5 * dayMs)),
            here,
            substances,
        )
        assertEquals(1, rows.size)
        assertEquals("LSD", rows[0].name)
        // Day 25 ends one day after the dose; the level holds LOW for three days, then fades.
        assertEquals(listOf(ToleranceSegment(25, 28, ToleranceLevel.LOW)), rows[0].segments)
    }

    @Test
    fun twoDailyDosesReadLowThenMedium() {
        val rows = buildToleranceRows(
            listOf(
                dose("d:1", "sub:1", here - 2 * dayMs),
                dose("d:2", "sub:1", here - dayMs),
            ),
            here,
            substances,
        )
        assertEquals(1, rows.size)
        assertEquals(
            listOf(
                ToleranceSegment(28, 29, ToleranceLevel.LOW),
                ToleranceSegment(29, 30, ToleranceLevel.MEDIUM),
            ),
            rows[0].segments,
        )
    }

    @Test
    fun aHeavyDoseWalksHighMediumLow() {
        val rows = buildToleranceRows(
            listOf(dose("d:1", "sub:1", here - 10 * dayMs, amount = 2_000.0)),
            here,
            substances,
            days = 90,
        )
        assertEquals(1, rows.size)
        assertEquals(
            listOf(
                ToleranceSegment(80, 81, ToleranceLevel.HIGH),
                ToleranceSegment(81, 83, ToleranceLevel.MEDIUM),
                ToleranceSegment(83, 86, ToleranceLevel.LOW),
            ),
            rows[0].segments,
        )
    }

    @Test
    fun dosesAfterTheSessionNeverCount() {
        val rows = buildToleranceRows(
            listOf(dose("d:1", "sub:1", here + 2 * dayMs)),
            here,
            substances,
        )
        assertTrue(rows.isEmpty())
    }

    @Test
    fun dosesOutsideTheLookbackAreDropped() {
        val rows = buildToleranceRows(
            listOf(dose("d:1", "sub:1", here - 200 * dayMs)),
            here,
            substances,
        )
        assertTrue(rows.isEmpty())
    }

    @Test
    fun recentMostActiveSubstanceComesFirstAndRowsAreCapped() {
        val doses = mutableListOf<Dose>()
        val map = mutableMapOf<String, Substance>()
        for (i in 1..7) {
            val id = "sub:$i"
            map[id] = lsd(id = id, name = "Sub$i")
            doses.add(dose("d:$i", id, here - i * 3 * 3_600_000L, amount = 2_000.0))
        }
        val rows = buildToleranceRows(doses, here, map)
        assertEquals(6, rows.size, "capped at six rows")
        assertEquals("Sub1", rows[0].name, "the most recent dose leads")
        assertEquals("Sub6", rows[5].name)
    }
}
