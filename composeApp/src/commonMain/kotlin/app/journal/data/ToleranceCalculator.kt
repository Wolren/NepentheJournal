package app.journal.data

import androidx.compose.runtime.Immutable
import app.journal.util.currentTimeMillis

/**
 * Tolerance estimate from the journal's dose history, modelled as receptor
 * desensitisation rather than recency alone: see [toleranceLoad]. A single dose
 * reads LOW for days, a heroic dose climbs to HIGH within hours, and a
 * substance whose source claims no tolerance never reads above NONE.
 *
 * Instance-based so callers (Composables) can hold a `remember`-ed instance
 * and get proper caching without static state leaking across tests.
 */
@Immutable
data class ToleranceInfo(
    val substanceName: String,
    val substanceId: String,
    val substanceClass: List<String>,
    val level: ToleranceLevel,
    val daysSinceLastDose: Double,
    val hoursSinceLastDose: Long,
    val lastDoseAmount: Double,
    val lastDoseUnit: String,
    val lastDoseRoute: String,
    val lastDoseTimestamp: Long,
    val totalDosesLast30Days: Int,
    /** Modelled load as a 0..1 meter fill; the HIGH threshold is full. */
    val fraction: Double = 0.0,
)

class ToleranceCalculator(private val repo: IJournalRepository) {

    private var cachedVersion: Int = -1
    private var cachedNowBucket: Long = Long.MIN_VALUE
    private var cachedUntil: Long = Long.MIN_VALUE
    private var cachedResult: List<ToleranceInfo> = emptyList()
    private var hasCached: Boolean = false

    /**
     * Returns tolerance info for all substances that have been ingested.
     * Sorted by most recently used first.
     * @param now Reference "now" timestamp. Defaults to the live clock so callers
     *            (UI) don't change; tests pass a fixed value for determinism.
     * @param until Optional upper bound: doses after this timestamp are ignored,
     *            so callers can reconstruct what tolerance looked like at a past
     *            moment instead of mixing in doses that hadn't happened yet.
     *            The reconstruction moment is [until] when it is in the past.
     */
    fun calculate(now: Long = currentTimeMillis(), until: Long = Long.MAX_VALUE): List<ToleranceInfo> {
        val currentVersion = repo.toleranceVersion.value
        val nowBucket = now / MINUTE_MS
        if (currentVersion == cachedVersion && hasCached &&
            nowBucket == cachedNowBucket && until == cachedUntil
        ) {
            return cachedResult
        }

        val dayMs = 86400000L
        // A past bound is the reconstruction moment, not the live clock.
        val reference = if (until < now) until else now

        val result = repo.doses.value
            .filter { it.timestamp <= until }
            .groupBy { it.substanceId }
            .mapNotNull { (substanceId, allDoses) ->
                val substance = repo.getSubstance(substanceId) ?: return@mapNotNull null
                val profile = toleranceProfileOf(substance)
                // Six half-lives is 1.5 percent of a load; a short half-life still keeps 45 days.
                val cutoff = reference - toleranceLookbackMs(profile)
                val doses = allDoses.filter { it.timestamp > cutoff }
                if (doses.isEmpty()) return@mapNotNull null

                val sorted = doses.sortedByDescending { it.timestamp }
                val mostRecent = sorted.first()

                val elapsedMs = reference - mostRecent.timestamp
                val daysSince = elapsedMs / (dayMs.toDouble())
                val hoursSince = elapsedMs / 3600000L

                val dosesLast30Days = sorted.count { reference - it.timestamp < 30L * dayMs }

                val load = if (profile != null) toleranceLoad(doses, reference, profile) else 0.0

                ToleranceInfo(
                    substanceName = substance.name,
                    substanceId = substanceId,
                    substanceClass = substance.substanceClass,
                    level = toleranceLevelOf(load),
                    daysSinceLastDose = daysSince,
                    hoursSinceLastDose = hoursSince,
                    lastDoseAmount = mostRecent.amount,
                    lastDoseUnit = mostRecent.unit,
                    lastDoseRoute = mostRecent.routeOfAdministration,
                    lastDoseTimestamp = mostRecent.timestamp,
                    totalDosesLast30Days = dosesLast30Days,
                    fraction = toleranceFractionOf(load),
                )
            }.sortedBy { it.daysSinceLastDose }

        cachedVersion = currentVersion
        cachedNowBucket = nowBucket
        cachedUntil = until
        cachedResult = result
        hasCached = true
        return result
    }

    companion object {
        /** The cache refreshes at most once per minute, so a clock tick is not cached forever. */
        private const val MINUTE_MS = 60_000L

        /**
         * Convenience for one-shot calculations (tests, quick lookups).
         * Prefer creating an instance and keeping it alive when caching matters.
         */
        fun calculate(
            repo: IJournalRepository,
            now: Long = currentTimeMillis(),
            until: Long = Long.MAX_VALUE,
        ): List<ToleranceInfo> {
            return ToleranceCalculator(repo).calculate(now = now, until = until)
        }
    }
}
