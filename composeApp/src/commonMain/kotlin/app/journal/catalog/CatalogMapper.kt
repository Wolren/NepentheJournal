package app.journal.catalog

import app.journal.ingest.SubstanceClassNormalizer
import app.journal.log.StartupClock
import app.journal.model.BindingdbData
import app.journal.model.Effect
import app.journal.model.Interaction
import app.journal.model.InteractionRisk
import app.journal.model.ChemblData
import app.journal.model.ChemicalProperties
import app.journal.model.IupharData
import app.journal.model.PdspData
import app.journal.model.Substance
import app.journal.model.WikipediaData
import app.journal.serde.AppJson
import kotlinx.serialization.Serializable

/**
 * Projects the catalog database into the model rows the app already uses.
 * Formatting matches the old ingest, so a migrated install renders identically.
 */
internal object CatalogMapper {

    /**
     * @param withPayload false skips the payload column entirely: the rows come back with
     * null pharmacology blocks, which [loadStartupPayloads] fills in after the gate opens
     * and [pharmacologyFor] completes per detail screen.
     */
    fun loadSubstances(now: Long, sourceVersion: String, withPayload: Boolean = true): List<Substance> {
        val queries = SubstanceCatalog.database.catalogQueries
        StartupClock.mark("catalog driver ready")
        val rows = if (withPayload) {
            queries.selectAllSubstances {
                    id, oldId, name, summary, cid, pwikiId, addiction, halfLife, tmax, _, _, payload ->
                RawSubstance(id, oldId, name, summary, cid, pwikiId, addiction, halfLife, tmax, payload)
            }.executeAsList()
        } else {
            queries.selectAllSubstancesCore {
                    id, oldId, name, summary, cid, pwikiId, addiction, halfLife, tmax ->
                RawSubstance(id, oldId, name, summary, cid, pwikiId, addiction, halfLife, tmax, null)
            }.executeAsList()
        }
        StartupClock.mark("catalog substance rows ${rows.size}")

        val aliases = queries.selectAllAliases { substanceId, alias -> substanceId to alias }
            .executeAsList().groupBy({ it.first }, { it.second })
        val classes = queries.selectAllClasses { substanceId, label -> substanceId to label }
            .executeAsList().groupBy({ it.first }, { it.second })
        val routes = queries.selectAllRoutes { substanceId, route -> substanceId to route }
            .executeAsList().groupBy({ it.first }, { it.second })
        // Tolerance lines ("Half tolerance: 3 days") feed the dashboard's kinetics.
        val crossTolerances = queries.selectAllCrossTolerances { substanceId, name -> substanceId to name }
            .executeAsList().groupBy({ it.first }, { it.second })
        val doses = queries.selectAllDoseRanges { substanceId, route, order, tier, min, max, unit ->
            substanceId to CatalogDoseRange(route, order, tier, min, max, unit)
        }.executeAsList().groupBy({ it.first }, { it.second })
        val durations = queries.selectAllDurationStages { substanceId, route, order, stage, min, max, unit ->
            substanceId to CatalogDurationStage(route, order, stage, min, max, unit)
        }.executeAsList().groupBy({ it.first }, { it.second })
        val effects = queries.selectAllEffects { substanceId, name -> substanceId to name }
            .executeAsList().groupBy({ it.first }, { it.second })
        val identifiers = queries.selectAllIdentifiers { substanceId, scheme, value ->
            Triple(substanceId, scheme, value)
        }.executeAsList().groupBy({ it.first }, { it.second to it.third })
        StartupClock.mark("catalog queries done")

        // Single-threaded on purpose: threaded shapes ran 235-270 ms against 110-125 ms; re-measure first.
        return rows.map { raw ->
            val substanceDoses = doses[raw.id].orEmpty()
            val substanceDurations = durations[raw.id].orEmpty()
            val substanceIdentifiers = identifiers[raw.id].orEmpty().toMap()
            val payload = decodePharmacology(raw.payload)
            Substance(
                id = raw.id,
                oldId = raw.oldId,
                cid = raw.cid,
                createdAt = now,
                updatedAt = now,
                deviceOrigin = "system",
                pwikiId = raw.pwikiId,
                name = raw.name,
                aliases = aliases[raw.id].orEmpty(),
                summary = raw.summary,
                substanceClass = SubstanceClassNormalizer.normalize(classes[raw.id].orEmpty()).distinct(),
                routesOfAdministration = routes[raw.id].orEmpty(),
                dosageBands = dosageBands(substanceDoses),
                durationProfile = durationProfile(substanceDurations),
                halfLifeMinutes = raw.halfLife,
                tmaxMinutes = raw.tmax,
                addictionPotential = raw.addiction,
                toxicity = emptyList(),
                crossTolerances = crossTolerances[raw.id].orEmpty(),
                effects = effects[raw.id].orEmpty(),
                interactionClasses = emptyList(),
                chemicalProperties = payload?.chemicalProperties,
                drugbankId = substanceIdentifiers["drugbank"],
                dosewikiSlug = substanceIdentifiers["dosewiki"],
                unii = substanceIdentifiers["unii"],
                atcCode = substanceIdentifiers["atc"],
                chemblData = payload?.chemblData,
                iupharData = payload?.iupharData,
                pdspData = payload?.pdspData,
                bindingdbData = payload?.bindingdbData,
                wikipediaData = payload?.wikipediaData,
                sources = listOf(sourceVersion),
                cachedAt = now,
                sourceVersion = sourceVersion,
            )
        }
    }

    /**
     * Fills the two blocks the browse surfaces read, for reference rows only: search
     * needs the formula, and the taxonomy reads the IUPHAR interactions for the KOR
     * class. The other four blocks cost 18 MB more when held for every row; they decode
     * per detail screen in [pharmacologyFor].
     */
    fun loadStartupPayloads(current: List<Substance>): List<Substance> {
        val byId = current.associateBy { it.id }
        if (byId.isEmpty()) return emptyList()
        val rows = SubstanceCatalog.database.catalogQueries.selectAllPayloads { id, payload ->
            id to payload
        }.executeAsList()
        val updates = ArrayList<Substance>(rows.size)
        for ((id, raw) in rows) {
            val substance = byId[id] ?: continue
            if (substance.deviceOrigin != "system") continue
            val payload = decodeStartupPayload(raw) ?: continue
            val chemicalProperties = payload.chemicalProperties ?: substance.chemicalProperties
            val iupharData = payload.iupharData ?: substance.iupharData
            if (chemicalProperties === substance.chemicalProperties && iupharData === substance.iupharData) continue
            updates += substance.copy(chemicalProperties = chemicalProperties, iupharData = iupharData)
        }
        return updates
    }

    /** Six-block payload for one substance, decoded when its detail screen opens. */
    @Serializable
    internal data class PharmacologyBlocks(
        val chemicalProperties: ChemicalProperties? = null,
        val chemblData: ChemblData? = null,
        val iupharData: IupharData? = null,
        val pdspData: PdspData? = null,
        val bindingdbData: BindingdbData? = null,
        val wikipediaData: WikipediaData? = null,
    )

    /** Two blocks the list screen reads; the rest of the JSON is skipped on purpose. */
    @Serializable
    private data class StartupPayload(
        val chemicalProperties: ChemicalProperties? = null,
        val iupharData: IupharData? = null,
    )

    /** One row's full payload, or null when the catalog holds none. */
    fun pharmacologyFor(id: String): PharmacologyBlocks? {
        val raw = SubstanceCatalog.database.catalogQueries.selectPayloadById(id)
            .executeAsOneOrNull()?.payload_json
        return decodePharmacology(raw)
    }

    /** Reference effects keyed exactly as the old ingest keyed them, so ids stay stable. */
    fun loadEffects(now: Long): List<Effect> {
        val rows = SubstanceCatalog.database.catalogQueries.selectAllReferenceEffects {
                substanceId, name, category, description ->
            Effect(
                id = "effect:dw:$substanceId:${name.hashCode().toLong() and 0x7FFFFFFF}",
                createdAt = now,
                updatedAt = now,
                name = name,
                description = description,
                category = category,
                substanceIds = listOf(substanceId),
            )
        }.executeAsList()
        return rows.distinctBy { it.id }
    }

    fun loadInteractions(now: Long): List<Interaction> {
        val rows = SubstanceCatalog.database.catalogQueries.selectAllReferenceInteractions {
                id, a, b, risk, description, sources ->
            Interaction(
                id = id,
                createdAt = now,
                updatedAt = now,
                substanceAId = a,
                substanceBId = b,
                riskLevel = riskOf(risk),
                description = description,
                sources = decodeSources(sources),
            )
        }.executeAsList()
        return rows
    }

    private fun riskOf(raw: String): InteractionRisk =
        InteractionRisk.entries.firstOrNull { it.name == raw } ?: InteractionRisk.UNKNOWN

    private fun decodeSources(raw: String): List<String> =
        runCatching { AppJson.json.decodeFromString<List<String>>(raw) }.getOrDefault(emptyList())

    private data class RawSubstance(
        val id: String,
        val oldId: String?,
        val name: String,
        val summary: String?,
        val cid: Long?,
        val pwikiId: String?,
        val addiction: String?,
        val halfLife: Double?,
        val tmax: Double?,
        val payload: String?,
    )

    /** One row's payload as stored: pharmacology blocks keyed by field name. */
    private fun decodePharmacology(raw: String?): PharmacologyBlocks? {
        if (raw.isNullOrBlank()) return null
        return runCatching { AppJson.json.decodeFromString<PharmacologyBlocks>(raw) }.getOrNull()
    }

    private fun decodeStartupPayload(raw: String?): StartupPayload? {
        if (raw.isNullOrBlank()) return null
        return runCatching { AppJson.json.decodeFromString<StartupPayload>(raw) }.getOrNull()
    }

    /** The primary route is oral when present, else the earliest route in the source file. */
    private fun primaryRoute(orders: List<Pair<String, Long>>): String? {
        orders.firstOrNull { it.first.equals("oral", ignoreCase = true) }?.let { return it.first }
        return orders.minByOrNull { it.second }?.first
    }

    private fun dosageBands(ranges: List<CatalogDoseRange>): Map<String, String> {
        val route = primaryRoute(ranges.map { it.route to it.routeOrder }) ?: return emptyMap()
        return buildMap {
            for (range in ranges.filter { it.route == route }) {
                format(range.min, range.max, range.unit)?.let { put(bandKey(range.tier), it) }
            }
        }
    }

    private fun durationProfile(stages: List<CatalogDurationStage>): Map<String, String> {
        val route = primaryRoute(stages.map { it.route to it.routeOrder }) ?: return emptyMap()
        return buildMap {
            for (stage in stages.filter { it.route == route }) {
                format(stage.min, stage.max, stage.unit)?.let { put(stageKey(stage.stage), it) }
            }
        }
    }

    private fun bandKey(tier: String): String = if (tier == "moderate") "common" else tier

    private fun stageKey(stage: String): String = when (stage) {
        "come_up" -> "comeup"
        "after_effects" -> "afterglow"
        "total_duration" -> "total"
        else -> stage
    }

    /** "75-150 µg" and "10 µg", the shape the old ingest wrote into the model. */
    private fun format(min: Double?, max: Double?, unit: String?): String? {
        if (min == null) return null
        val suffix = unit?.trim()?.takeIf { it.isNotBlank() }?.let { " $it" }.orEmpty()
        return if (max != null && max != min) "${number(min)}-${number(max)}$suffix"
        else "${number(min)}$suffix"
    }

    private fun number(value: Double): String =
        if (value == kotlin.math.floor(value)) value.toLong().toString() else value.toString()
}
