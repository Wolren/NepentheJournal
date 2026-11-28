package app.journal.data

import app.journal.model.Dose
import app.journal.model.Substance
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The tachyphylaxis model: source lines to kinetics, load shape over time, and
 * the level thresholds. LSD is the reference case because its source claims the
 * fastest onset and states a five-day zero-tolerance point.
 */
class ToleranceModelTest {

    private val hourMs = 3_600_000L
    private val now = 1_700_000_000_000L

    private fun substance(
        bands: Map<String, String> = mapOf("common" to "75-150 µg"),
        tolerance: List<String> = listOf(
            "Full tolerance: almost immediately after ingestion",
            "Zero tolerance: 5 days",
        ),
        id: String = "sub:1",
        name: String = "LSD",
    ) = Substance(
        id = id, name = name, createdAt = 0L, updatedAt = 0L, deviceOrigin = "test",
        dosageBands = bands, crossTolerances = tolerance, cachedAt = 0L, sourceVersion = "test",
    )

    private fun dose(amount: Double, unit: String, ageHours: Double) = Dose(
        id = "d:$ageHours", createdAt = 0L, updatedAt = 0L, deviceOrigin = "test",
        sessionId = "s:1", substanceId = "sub:1", routeOfAdministration = "Oral",
        amount = amount, unit = unit, timestamp = now - (ageHours * hourMs).toLong(),
    )

    private fun loadOf(amount: Double, unit: String, ageHours: Double, s: Substance = substance()): Double {
        val profile = assertNotNull(toleranceProfileOf(s))
        return toleranceLoad(listOf(dose(amount, unit, ageHours)), now, profile)
    }

    private fun levelOf(amount: Double, unit: String, ageHours: Double, s: Substance = substance()) =
        toleranceLevelOf(loadOf(amount, unit, ageHours, s))

    @Test
    fun hoursInToleranceLineReadsTheSourcesOwnTimes() {
        assertEquals(72.0, hoursInToleranceLine("3 days"))
        assertEquals(120.0, hoursInToleranceLine("3 - 7 days"), "a range averages")
        assertEquals(144.0, hoursInToleranceLine("5-7 days"))
        assertEquals(168.0, hoursInToleranceLine("1 week"))
        assertEquals(252.0, hoursInToleranceLine("1 - 2 weeks"))
        assertEquals(720.0, hoursInToleranceLine("1 month"))
        assertEquals(30.0, hoursInToleranceLine("1-1.5 days"))
        assertEquals(1.0, hoursInToleranceLine("1 hour"))
        assertEquals(48.0, hoursInToleranceLine("within a couple of days of continuous use"))
        assertEquals(96.0, hoursInToleranceLine("within several days of continuous use"))
        assertNull(hoursInToleranceLine("develops with prolonged and repeated use"), "no duration means none")
        assertNull(hoursInToleranceLine("does not appear to occur"))
    }

    @Test
    fun profileUsesTheHalfToleranceLineAndTheImmediateOnset() {
        val profile = assertNotNull(
            toleranceProfileOf(
                substance(
                    tolerance = listOf(
                        "Full tolerance: almost immediately after ingestion",
                        "Half tolerance: 3 days",
                        "Zero tolerance: 7 days",
                    )
                )
            )
        )
        assertEquals(1.0, profile.onsetHours, "immediate onset peaks within hours")
        assertEquals(72.0, profile.halfLifeHours, "the half-tolerance line is authoritative")
        assertEquals(0.1125, assertNotNull(profile.referenceMg), 0.0001, "75-150 µg midpoints to 0.1125 mg")
    }

    @Test
    fun profileFallsBackToAThirdOfTheZeroTolerance() {
        val profile = assertNotNull(
            toleranceProfileOf(substance(tolerance = listOf("Zero tolerance: 5 days")))
        )
        assertEquals(40.0, profile.halfLifeHours, "three half-lives is the source's zero point")
        assertEquals(120.0, profile.onsetHours, "no full-tolerance line claims a slow onset")
    }

    @Test
    fun aSubstanceWhoseSourceClaimsNoToleranceHasNoProfile() {
        assertNull(toleranceProfileOf(substance(tolerance = listOf("Full tolerance: does not appear to occur"))))
        assertNull(toleranceProfileOf(substance(tolerance = emptyList())), "no lines, no claim")
        assertNull(
            toleranceProfileOf(substance(tolerance = listOf("Full tolerance: within a week of continuous use"))),
            "an onset line alone names no recovery time",
        )
    }

    @Test
    fun aTypicalDoseReadsLowForDays() {
        assertEquals(ToleranceLevel.NONE, levelOf(100.0, "µg", 0.0), "no tolerance at the instant of the dose")
        assertEquals(ToleranceLevel.LOW, levelOf(100.0, "µg", 1.0))
        assertEquals(0.478, loadOf(100.0, "µg", 1.0), 0.02)
        assertEquals(ToleranceLevel.LOW, levelOf(100.0, "µg", 72.0), "three days later still low")
        assertEquals(ToleranceLevel.NONE, levelOf(100.0, "µg", 96.0), "faded inside the five-day claim")
    }

    @Test
    fun aHeroicDoseClimbsToHighWithinHours() {
        assertEquals(ToleranceLevel.NONE, levelOf(2_000.0, "µg", 0.0))
        assertEquals(ToleranceLevel.LOW, levelOf(2_000.0, "µg", 0.25))
        assertEquals(ToleranceLevel.MEDIUM, levelOf(2_000.0, "µg", 0.5))
        assertEquals(ToleranceLevel.HIGH, levelOf(2_000.0, "µg", 1.0), "one hour in, a 2 mg dose is full tolerance")
        assertEquals(1.859, loadOf(2_000.0, "µg", 1.0), 0.02)
        assertEquals(ToleranceLevel.HIGH, levelOf(2_000.0, "µg", 24.0))
        assertEquals(ToleranceLevel.MEDIUM, levelOf(2_000.0, "µg", 72.0))
        assertEquals(ToleranceLevel.LOW, levelOf(2_000.0, "µg", 96.0))
    }

    @Test
    fun theLoadSaturatesInsteadOfScalingWithDose() {
        val heroic = loadOf(2_000.0, "µg", 6.0)
        val absurd = loadOf(10_000.0, "µg", 6.0)
        assertTrue(heroic > 2.5, "a heroic dose nearly fills the pool, got $heroic")
        assertTrue(absurd - heroic < 0.15, "ten times the dose must not scale the load, got $absurd vs $heroic")
    }

    @Test
    fun repeatedDaysStackLevels() {
        val profile = assertNotNull(toleranceProfileOf(substance()))
        val twice = toleranceLoad(
            listOf(dose(100.0, "µg", 48.0), dose(100.0, "µg", 24.0)),
            now,
            profile,
        )
        assertEquals(ToleranceLevel.MEDIUM, toleranceLevelOf(twice), "two days running is medium")
        assertEquals(0.842, twice, 0.02)

        val fourDays = toleranceLoad(
            (0..3).map { dose(150.0, "µg", 73.0 - 24 * it) },
            now,
            profile,
        )
        assertEquals(ToleranceLevel.HIGH, toleranceLevelOf(fourDays), "four days running is high")
    }

    @Test
    fun aSlowOnsetSubstanceIgnoresASingleDose() {
        val speed = substance(
            bands = mapOf("common" to "15-30 mg"),
            tolerance = listOf(
                "Full tolerance: develops with prolonged and repeated use",
                "Half tolerance: 3 - 7 days",
            ),
            name = "Amphetamine",
        )
        assertEquals(ToleranceLevel.NONE, levelOf(30.0, "mg", 1.0, speed), "one dose builds nothing")
        assertEquals(ToleranceLevel.NONE, levelOf(30.0, "mg", 24.0, speed))

        val profile = assertNotNull(toleranceProfileOf(speed))
        val fortnight = toleranceLoad((0..13).map { dose(30.0, "mg", (13 - it) * 24 + 1.0) }, now, profile)
        assertEquals(ToleranceLevel.HIGH, toleranceLevelOf(fortnight), "two weeks daily is high")
    }

    @Test
    fun countAndVolumeDosesCountAsOneDoseOfUnknownSize() {
        val load = loadOf(1.0, "blotters", 1.0)
        assertEquals(0.529, load, 0.02, "a blotter is one typical dose when no mass band exists")
        assertTrue(loadOf(100.0, "µg", 1.0) < load, "a known 100 µg dose is smaller than an unknown one")
    }

    @Test
    fun emptyAndFutureDosesContributeNothing() {
        val profile = assertNotNull(toleranceProfileOf(substance()))
        assertEquals(0.0, toleranceLoad(listOf(dose(0.0, "µg", 1.0)), now, profile), "a zero amount loads nothing")
        assertEquals(0.0, toleranceLoad(listOf(dose(100.0, "µg", -1.0)), now, profile), "a future dose loads nothing")
    }

    @Test
    fun levelThresholdsAreTheDocumentedOnes() {
        assertEquals(ToleranceLevel.NONE, toleranceLevelOf(0.0))
        assertEquals(ToleranceLevel.NONE, toleranceLevelOf(LOW_LOAD - 0.01))
        assertEquals(ToleranceLevel.LOW, toleranceLevelOf(LOW_LOAD))
        assertEquals(ToleranceLevel.MEDIUM, toleranceLevelOf(MEDIUM_LOAD))
        assertEquals(ToleranceLevel.HIGH, toleranceLevelOf(HIGH_LOAD))
        assertEquals(1.0, toleranceFractionOf(HIGH_LOAD * 2), "the meter caps at full")
        assertEquals(0.5, toleranceFractionOf(HIGH_LOAD / 2), 0.0001)
    }

    @Test
    fun lookbackCoversLongHalfLivesAndKeepsTheFloor() {
        val lsd = assertNotNull(toleranceProfileOf(substance()))
        assertEquals(45L * 86_400_000L, toleranceLookbackMs(lsd), "a 40 h half-life still reads 45 days")
        val mdma = assertNotNull(
            toleranceProfileOf(substance(tolerance = listOf("Half tolerance: 1 month")))
        )
        assertEquals(181L * 86_400_000L, toleranceLookbackMs(mdma), "six half-lives of a month beat the floor")
        assertEquals(45L * 86_400_000L, toleranceLookbackMs(null), "no profile keeps the floor")
    }

    @Test
    fun absoluteLoadsStayFiniteForAbsurdInput() {
        val load = loadOf(1_000_000.0, "g", 1.0)
        assertTrue(load.isFinite() && abs(load) < 10.0, "a gram-scale typo must not overflow the model, got $load")
    }
}
