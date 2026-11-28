package app.journal.util

/**
 * Pure helpers for reading and rendering dose magnitudes.
 *
 * Four jobs, all free of Compose / repository / clock so they can be pinned
 * from commonTest:
 *  - parse the free-text dosage bands a Substance carries ("75-150 µg"),
 *  - normalise a dose unit so a band can be compared against a logged dose,
 *  - pick the unit and the text of the band that names a typical dose,
 *  - format an amount for UI text without "2400.0" noise.
 */

/** One parsed dosage band, e.g. "75-150 µg": min 75.0, max 150.0, unit "µg". */
data class ParsedDoseBand(val min: Double, val max: Double, val unit: String)

/** The band that names a typical dose, e.g. text "75-150 µg" in unit "µg". */
data class TypicalDoseBand(val text: String, val unit: String)

private val numberPattern = Regex("""\d+(?:\.\d+)?""")
private val trailingUnitPattern = Regex("""([A-Za-zµμ]+)\s*$""")

/**
 * Parse a dosage band string. Ranges ("1-2.5 mL", "0.5-1 mL") and single
 * values ("300 mg") both work; a band with no number at all yields null.
 * The unit is the trailing letter run, and is empty when the band carries
 * no unit.
 */
fun parseDoseBand(value: String): ParsedDoseBand? {
    val numbers = numberPattern.findAll(value)
        .mapNotNull { it.value.toDoubleOrNull() }
        .toList()
    if (numbers.isEmpty()) return null
    val min = numbers.first()
    val max = numbers.getOrElse(1) { min }
    val unit = trailingUnitPattern.find(value.trim())?.groupValues?.get(1) ?: ""
    return ParsedDoseBand(min, max, unit)
}

/**
 * Canonical spelling of a dose unit for comparison: "µg", "μg" and "mcg"
 * all become "ug", casing and spaces are dropped. Two doses share a unit
 * only when their normalised forms are equal - "mg" never equals "g".
 */
fun normalizeDoseUnit(unit: String): String =
    unit.trim()
        .lowercase()
        .replace('µ', 'u')   // micro sign U+00B5
        .replace('μ', 'u')   // Greek small letter mu U+03BC
        .replace("mcg", "ug")
        .replace(" ", "")

/** Keys are [normalizeDoseUnit] output; values are the spellings the app logs. */
private val canonicalUnitSpellings = mapOf(
    "ug" to "µg", "microgram" to "µg", "micrograms" to "µg",
    "mg" to "mg", "milligram" to "mg", "milligrams" to "mg",
    "g" to "g", "gram" to "g", "grams" to "g",
    "kg" to "kg", "kilogram" to "kg", "kilograms" to "kg",
    "ng" to "ng", "nanogram" to "ng", "nanograms" to "ng",
    "ml" to "ml", "millilitre" to "ml", "millilitres" to "ml",
    "milliliter" to "ml", "milliliters" to "ml",
    "iu" to "IU",
)

/**
 * Spelling a logged dose should carry, e.g. "ug" becomes "µg" and "mL" becomes
 * "ml". Rate units ("mg/kg", "mg/day") return null: a dose row holds one
 * amount, not a rate. Units the table does not know pass through trimmed.
 */
fun canonicalDoseUnit(unit: String): String? {
    val trimmed = unit.trim()
    if (trimmed.isEmpty() || '/' in trimmed) return null
    return canonicalUnitSpellings[normalizeDoseUnit(trimmed)] ?: trimmed
}

/**
 * Bands a typical dose comes from, most typical first. "Heavy" is last: it is a
 * toxicity band, and only a substance with no other band should lend it a unit.
 */
private val typicalBandOrder = listOf("common", "strong", "light", "threshold", "heavy")

/**
 * The band that best describes a typical dose, with its unit in canonical
 * spelling. The catalog keeps every tier in the source's own unit, so LSD reads
 * 75-150 µg while most substances read mg; a new dose row should start in the
 * unit the user actually doses in, not in a fixed default.
 *
 * Null when no band parses or none names a unit a dose row can hold, so callers
 * keep their own fallback.
 */
fun typicalDoseBand(bands: Map<String, String>): TypicalDoseBand? {
    for (band in typicalBandOrder) {
        val raw = bands[band]?.trim() ?: continue
        if ('/' in raw) continue   // a rate like "12-16 mg/kg" parses its unit as "kg"
        val parsed = parseDoseBand(raw) ?: continue
        if (parsed.max <= 0.0) continue
        val unit = canonicalDoseUnit(parsed.unit) ?: continue
        val text = if (parsed.min == parsed.max) {
            "${formatDoseAmount(parsed.min)} $unit"
        } else {
            "${formatDoseAmount(parsed.min)}-${formatDoseAmount(parsed.max)} $unit"
        }
        return TypicalDoseBand(text = text, unit = unit)
    }
    return null
}

private val referenceBandOrder = listOf("common", "strong", "light", "threshold")

/**
 * Mass of one dose in milligrams: mass units convert, volume and count units
 * return null so a caller can tell "100 µg" from "1 blotter".
 */
fun doseAmountMg(amount: Double, unit: String): Double? {
    if (!amount.isFinite() || amount <= 0.0) return null
    val factor = when (canonicalDoseUnit(unit)) {
        "µg" -> 0.001
        "mg" -> 1.0
        "g" -> 1_000.0
        "ng" -> 0.000001
        "kg" -> 1_000_000.0
        else -> return null
    }
    return amount * factor
}

/** Midpoint of a mass band in mg ("75-150 µg" -> 0.1125); null for other units. */
fun doseBandMidpointMg(text: String): Double? {
    val band = parseDoseBand(text) ?: return null
    return doseAmountMg((band.min + band.max) / 2.0, band.unit)
}

/** Typical dose in mg: the midpoint of the band the unit default comes from. */
fun typicalDoseMg(bands: Map<String, String>): Double? =
    typicalDoseBand(bands)?.let { doseBandMidpointMg(it.text) }

/**
 * Reference amount for a dot meter: the top of the band that best describes a
 * typical dose, but only when that band is expressed in [unit]. Returns null
 * when the substance carries no bands for this unit, so callers can fall back
 * to plain numbers instead of drawing a meter against a made-up scale.
 */
fun referenceDoseAmount(bands: Map<String, String>, unit: String): Double? {
    val wanted = normalizeDoseUnit(unit)
    if (wanted.isEmpty()) return null
    for (key in referenceBandOrder) {
        val raw = bands[key] ?: continue
        val parsed = parseDoseBand(raw) ?: continue
        if (parsed.max <= 0.0) continue
        if (normalizeDoseUnit(parsed.unit) == wanted) return parsed.max
    }
    return null
}

/**
 * Amount for display: whole numbers keep no decimals ("2400", "75"), anything
 * else keeps at most two ("2.5", "0.67"). Never emits ".0" tails.
 */
fun formatDoseAmount(amount: Double): String {
    if (amount.isNaN() || amount.isInfinite()) return ""
    val rounded = kotlin.math.round(amount * 100.0) / 100.0
    return if (rounded == kotlin.math.floor(rounded)) {
        rounded.toLong().toString()
    } else {
        rounded.toString().trimEnd('0').trimEnd('.')
    }
}
