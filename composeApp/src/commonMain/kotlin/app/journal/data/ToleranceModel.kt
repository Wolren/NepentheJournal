package app.journal.data

import androidx.compose.runtime.Immutable
import app.journal.model.Dose
import app.journal.model.Substance
import app.journal.util.doseAmountMg
import app.journal.util.typicalDoseMg
import kotlin.math.exp
import kotlin.math.ln

/**
 * Tachyphylaxis behind the tolerance level: a dose loads the receptor pool, the
 * load climbs in over hours, and it recovers by first-order kinetics.
 *
 *  - Load of one dose at [ageHours]:
 *      ceiling * (1 - exp(-doses / ceiling)) * (1 - exp(-age / onset)) * 2^(-age / halfLife)
 *  - [ceiling] is a saturation, so 2 mg of LSD loads the pool like a heroic LSD
 *    dose rather than like thirteen typical ones. Receptor occupancy saturates.
 *  - Onset and half-life come from the substance's own source lines, so a
 *    substance whose source claims no tolerance never reports one.
 *
 * Thresholds follow the sources' vocabulary: a single typical dose reads LOW for
 * a few days, two days running reads MEDIUM, and a week of daily use or a dose
 * far above the typical band reads HIGH.
 */

/** One substance's tolerance kinetics, parsed once and reused. */
@Immutable
data class ToleranceProfile(
    /** Hours a dose needs to push the pool halfway to its peak desensitisation. */
    val onsetHours: Double,
    /** Hours until the load a dose left behind has halved. */
    val halfLifeHours: Double,
    /** Typical dose in mg the load is measured against; null when the source has no mass band. */
    val referenceMg: Double?,
)

enum class ToleranceLevel {
    HIGH, MEDIUM, LOW, NONE
}

/** Load one dose can put on the pool, in typical doses. */
internal const val TOLERANCE_LOAD_CEILING = 3.0

/** Load thresholds between levels, in typical-dose units. */
internal const val HIGH_LOAD = 1.6
internal const val MEDIUM_LOAD = 0.8
internal const val LOW_LOAD = 0.2

/** Days of history kept when even a long half-life would not need it. */
private const val BASE_LOOKBACK_DAYS = 45L

/** Six half-lives leave 1.5 percent of a load, which no level can see. */
private const val LOOKBACK_HALF_LIVES = 6.0

private const val HOUR_MS = 3_600_000.0
private const val FULL_TOLERANCE = "Full tolerance:"
private const val HALF_TOLERANCE = "Half tolerance:"
private const val ZERO_TOLERANCE = "Zero tolerance:"
private const val NO_TOLERANCE = "does not appear to occur"

/** "Almost immediately after ingestion" peaks within hours. */
private const val IMMEDIATE_ONSET_HOURS = 1.0

/** No stated onset ("prolonged and repeated use"): days of use, never one dose. */
private const val DEFAULT_ONSET_HOURS = 120.0
private const val MAX_ONSET_HOURS = 720.0

private val numberPattern = Regex("""\d+(?:\.\d+)?""")

/** Hours a tolerance line names ("3 - 7 days" -> 120), or null when it names none. */
internal fun hoursInToleranceLine(text: String): Double? {
    val lower = text.lowercase()
    val unitHours = when {
        "hour" in lower -> 1.0
        "day" in lower -> 24.0
        "week" in lower -> 168.0
        "month" in lower -> 720.0
        else -> return null
    }
    val numbers = numberPattern.findAll(lower).map { it.value.toDouble() }.toList()
    val count = when {
        numbers.isNotEmpty() -> numbers.average()
        "couple" in lower -> 2.0
        "several" in lower -> 4.0
        else -> 1.0   // "a week", "an hour"
    }
    return count * unitHours
}

/**
 * Tolerance kinetics for [substance], or null when its source claims none.
 *
 * A "does not appear to occur" line means no tolerance ever (DMT). A missing
 * recovery time means the source gives nothing to model, so nothing is claimed.
 * The half-tolerance line is authoritative; a zero-tolerance line names the point
 * where tolerance is gone, which is three half-lives by the source's own use.
 */
fun toleranceProfileOf(substance: Substance): ToleranceProfile? {
    val lines = substance.crossTolerances
    val full = lines.firstOrNull { it.startsWith(FULL_TOLERANCE) }
        ?.removePrefix(FULL_TOLERANCE)?.trim()
    if (full != null && full.contains(NO_TOLERANCE)) return null

    val halfLifeHours = lines.firstOrNull { it.startsWith(HALF_TOLERANCE) }
        ?.removePrefix(HALF_TOLERANCE)?.let(::hoursInToleranceLine)
        ?: lines.firstOrNull { it.startsWith(ZERO_TOLERANCE) }
            ?.removePrefix(ZERO_TOLERANCE)?.let(::hoursInToleranceLine)?.div(3.0)
        ?: return null

    val onsetHours = when {
        full == null -> DEFAULT_ONSET_HOURS
        full.contains("immediately") -> IMMEDIATE_ONSET_HOURS
        else -> hoursInToleranceLine(full)
            ?.coerceIn(IMMEDIATE_ONSET_HOURS, MAX_ONSET_HOURS)
            ?: DEFAULT_ONSET_HOURS
    }

    return ToleranceProfile(
        onsetHours = onsetHours,
        halfLifeHours = halfLifeHours.coerceAtLeast(IMMEDIATE_ONSET_HOURS),
        referenceMg = typicalDoseMg(substance.dosageBands),
    )
}

/** Load one dose leaves at [ageHours], in typical-dose units. */
internal fun doseLoad(typicalDoses: Double, profile: ToleranceProfile, ageHours: Double): Double {
    if (ageHours < 0.0 || typicalDoses <= 0.0) return 0.0
    val ceiling = TOLERANCE_LOAD_CEILING * (1.0 - exp(-typicalDoses / TOLERANCE_LOAD_CEILING))
    val rise = 1.0 - exp(-ageHours / profile.onsetHours)
    val decay = exp(-ln(2.0) * ageHours / profile.halfLifeHours)
    return ceiling * rise * decay
}

/**
 * Load every [doses] entry leaves at [atMs], in typical-dose units. Doses after
 * [atMs] never count, so a past moment rebuilds exactly as it stood.
 */
fun toleranceLoad(doses: List<Dose>, atMs: Long, profile: ToleranceProfile): Double {
    var load = 0.0
    for (dose in doses) {
        if (dose.timestamp > atMs) continue
        if (!dose.amount.isFinite() || dose.amount <= 0.0) continue
        val mg = doseAmountMg(dose.amount, dose.unit)
        val reference = profile.referenceMg
        val typicalDoses = if (mg != null && reference != null && reference > 0.0) {
            mg / reference
        } else {
            1.0   // a count or volume dose still counts as one dose of unknown size
        }
        load += doseLoad(typicalDoses, profile, (atMs - dose.timestamp) / HOUR_MS)
    }
    return load
}

fun toleranceLevelOf(load: Double): ToleranceLevel = when {
    load >= HIGH_LOAD -> ToleranceLevel.HIGH
    load >= MEDIUM_LOAD -> ToleranceLevel.MEDIUM
    load >= LOW_LOAD -> ToleranceLevel.LOW
    else -> ToleranceLevel.NONE
}

/** Meter fill: the high threshold is full, so the bar shows the load itself. */
fun toleranceFractionOf(load: Double): Double = (load / HIGH_LOAD).coerceIn(0.0, 1.0)

/**
 * History worth reading for this profile: six half-lives, and never less than
 * [BASE_LOOKBACK_DAYS] so a missing or short half-life still has context.
 */
fun toleranceLookbackMs(profile: ToleranceProfile?): Long {
    val days = if (profile == null) {
        BASE_LOOKBACK_DAYS
    } else {
        maxOf(BASE_LOOKBACK_DAYS, ((LOOKBACK_HALF_LIVES * profile.halfLifeHours) / 24.0).toLong() + 1L)
    }
    return days * 86_400_000L
}
