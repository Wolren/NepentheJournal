package app.journal.data

import app.journal.model.*
import kotlin.test.*

/**
 * The calculator around the model: which substances get a row, the clock and
 * until-bound caching, and the dose counts. The level arithmetic itself is
 * pinned in [ToleranceModelTest].
 */
class ToleranceCalculatorTest {

    private val dayMs = 86400000L
    private val hourMs = 3_600_000L
    private val now = 1_700_000_000_000L

    /** The shipped LSD schedule: immediate tolerance, gone after five days. */
    private fun lsd() = Substance(
        id = "sub:1", createdAt = 0L, updatedAt = 0L, deviceOrigin = "test",
        name = "LSD", substanceClass = listOf("Classical Psychedelic"),
        dosageBands = mapOf("light" to "50-75 µg", "common" to "75-150 µg"),
        crossTolerances = listOf(
            "Full tolerance: almost immediately after ingestion",
            "Zero tolerance: 5 days",
        ),
        cachedAt = 0L, sourceVersion = "test",
    )

    private fun makeRepoWithDoses(
        doses: List<Pair<Double, Long>>,
        substance: Substance = lsd(),
    ): JournalRepository {
        val repo = JournalRepository()
        repo.upsertSubstance(substance)
        doses.forEachIndexed { i, (amount, ts) ->
            repo.upsertDose(
                Dose(
                    id = "d:$i", createdAt = 0L, updatedAt = 0L, deviceOrigin = "test",
                    sessionId = "s:$i", substanceId = substance.id,
                    routeOfAdministration = "Oral", amount = amount, unit = "µg", timestamp = ts
                )
            )
        }
        return repo
    }

    @Test
    fun noDosesYieldsEmptyList() {
        val repo = JournalRepository()
        repo.upsertSubstance(lsd())
        assertTrue(ToleranceCalculator.calculate(repo).isEmpty())
    }

    @Test
    fun theInstantOfAHeroicDoseClaimsNoTolerance() {
        val repo = makeRepoWithDoses(listOf(2_000.0 to now))
        val info = ToleranceCalculator.calculate(repo, now).single()
        assertEquals(ToleranceLevel.NONE, info.level, "tolerance has not developed at the instant of dosing")
        assertEquals(0.0, info.fraction, 0.0001)
    }

    @Test
    fun aHeroicDoseIsHighOneHourLater() {
        val repo = makeRepoWithDoses(listOf(2_000.0 to now - hourMs))
        val info = ToleranceCalculator.calculate(repo, now).single()
        assertEquals(ToleranceLevel.HIGH, info.level)
        assertTrue(info.fraction > 0.95, "the meter fills on a 2 mg dose, got ${info.fraction}")
    }

    @Test
    fun aSingleTypicalDoseIsLowForDays() {
        val earlier = makeRepoWithDoses(listOf(100.0 to now - dayMs))
        assertEquals(ToleranceLevel.LOW, ToleranceCalculator.calculate(earlier, now).single().level)

        val fading = makeRepoWithDoses(listOf(100.0 to now - 4 * dayMs))
        assertEquals(ToleranceLevel.NONE, ToleranceCalculator.calculate(fading, now).single().level)
    }

    @Test
    fun twoDaysRunningIsMedium() {
        val repo = makeRepoWithDoses(listOf(100.0 to now - 2 * dayMs, 100.0 to now - dayMs))
        val info = ToleranceCalculator.calculate(repo, now).single()
        assertEquals(ToleranceLevel.MEDIUM, info.level)
        assertEquals(2, info.totalDosesLast30Days)
    }

    @Test
    fun aSubstanceWithoutToleranceDataReportsNone() {
        val bare = Substance(
            id = "sub:1", createdAt = 0L, updatedAt = 0L, deviceOrigin = "test",
            name = "Unknown", dosageBands = mapOf("common" to "10-20 mg"),
            cachedAt = 0L, sourceVersion = "test",
        )
        val repo = makeRepoWithDoses(listOf(20.0 to now - hourMs), bare)
        val info = ToleranceCalculator.calculate(repo, now).single()
        assertEquals(ToleranceLevel.NONE, info.level, "no schedule means no claimed kinetics")
        assertEquals(0.0, info.fraction, 0.0001)
    }

    @Test
    fun oldUseIsNone() {
        val repo = makeRepoWithDoses(listOf(100.0 to now - 20 * dayMs))
        assertEquals(ToleranceLevel.NONE, ToleranceCalculator.calculate(repo, now).single().level)
    }

    @Test
    fun multipleSubstancesReturnMultipleResults() {
        val repo = makeRepoWithDoses(listOf(100.0 to now - 2 * dayMs))
        repo.upsertSubstance(
            Substance(
                id = "sub:2", createdAt = 0L, updatedAt = 0L, deviceOrigin = "test",
                name = "MDMA", substanceClass = listOf("Empathogen"),
                dosageBands = mapOf("common" to "75-125 mg"),
                crossTolerances = listOf("Half tolerance: 1 month", "Zero tolerance: 2-3 months"),
                cachedAt = 0L, sourceVersion = "test",
            )
        )
        repo.upsertDose(Dose(id = "d:2", createdAt = 0L, updatedAt = 0L, deviceOrigin = "test",
            sessionId = "s:2", substanceId = "sub:2", routeOfAdministration = "Oral",
            amount = 120.0, unit = "mg", timestamp = now - 5 * dayMs))
        val results = ToleranceCalculator.calculate(repo, now)
        assertEquals(2, results.size)
    }

    @Test
    fun dosesSortedByRecency() {
        val repo = makeRepoWithDoses(listOf(20.0 to now - 20 * dayMs, 100.0 to now - dayMs))
        val info = ToleranceCalculator.calculate(repo, now).first()
        assertTrue(info.hoursSinceLastDose < 48 * 3600)
        assertTrue(info.daysSinceLastDose < 2.0)
    }

    @Test
    fun thirtyDayDoseCountIsAccurate() {
        val repo = makeRepoWithDoses(
            listOf(
                100.0 to now - 5 * dayMs,
                100.0 to now - 10 * dayMs,
                100.0 to now - 20 * dayMs,
                100.0 to now - 35 * dayMs,  // outside 30 days, inside the lookback
            )
        )
        val info = ToleranceCalculator.calculate(repo, now).single()
        assertEquals(3, info.totalDosesLast30Days)
    }

    @Test
    fun dosesOlderThan45DaysAreExcluded() {
        val repo = makeRepoWithDoses(listOf(100.0 to now - 50 * dayMs))
        assertTrue(ToleranceCalculator.calculate(repo, now).isEmpty(), "a 50-day-old dose is beyond the floor")
    }

    @Test
    fun doseAtExact45DayBoundaryIsExcluded() {
        val repo = makeRepoWithDoses(listOf(100.0 to now - 45 * dayMs))
        assertTrue(ToleranceCalculator.calculate(repo, now).isEmpty())
    }

    @Test
    fun doseJustInside45DayWindowIsIncluded() {
        val repo = makeRepoWithDoses(listOf(100.0 to now - 44 * dayMs))
        val info = ToleranceCalculator.calculate(repo, now).single()
        assertEquals(ToleranceLevel.NONE, info.level)
        assertEquals(0, info.totalDosesLast30Days)
    }

    @Test
    fun aNewReferenceInstantIsNotServedFromTheCache() {
        // Quarter of an hour after a 100 µg dose the pool is barely loaded; an hour later it is LOW.
        val repo = makeRepoWithDoses(listOf(100.0 to now - hourMs / 4))
        val calculator = ToleranceCalculator(repo)

        val first = calculator.calculate(now = now).single()
        assertEquals(ToleranceLevel.NONE, first.level)

        val later = calculator.calculate(now = now + hourMs).single()
        assertEquals(
            ToleranceLevel.LOW,
            later.level,
            "the level must follow the reference instant, not the cached result",
        )
    }

    @Test
    fun aDifferentUntilIsNotServedFromTheCache() {
        val repo = makeRepoWithDoses(listOf(100.0 to now - 10 * dayMs, 100.0 to now - dayMs))
        val calculator = ToleranceCalculator(repo)

        val all = calculator.calculate(now = now, until = now).single()
        assertEquals(now - dayMs, all.lastDoseTimestamp)

        val past = calculator.calculate(now = now, until = now - 5 * dayMs).single()
        assertEquals(
            now - 10 * dayMs,
            past.lastDoseTimestamp,
            "a past window must not reuse the newer result",
        )
        assertEquals(1, past.totalDosesLast30Days)
    }

    @Test
    fun untilReconstructsElapsedFromTheReconstructionMoment() {
        val doseTs = now - 10 * dayMs
        val repo = makeRepoWithDoses(listOf(100.0 to doseTs))
        val calculator = ToleranceCalculator(repo)

        val past = calculator.calculate(now = now, until = doseTs + hourMs).single()

        assertTrue(
            past.daysSinceLastDose < 1.0,
            "elapsed must be measured to the reconstruction moment, got ${past.daysSinceLastDose}",
        )
        assertEquals(ToleranceLevel.LOW, past.level, "one hour after the dose the model is already rising")
    }
}
