package app.journal.ui.substances

import app.journal.data.IJournalRepository
import app.journal.model.Substance
import app.journal.model.SubstancePopularity
import app.journal.model.SubstanceSearch
import app.journal.model.SubstanceTaxonomy
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlin.time.Duration.Companion.milliseconds

data class BroadOption(val id: String, val label: String, val count: Int)

data class SpecificOption(val label: String, val count: Int)

/**
 * ViewModel for [SubstanceScreen].
 *
 * Moves filtering, category selection, and search logic out of the Composable
 * so it can be tested independently of the Compose runtime.
 */
class SubstanceScreenViewModel(
    private val repo: IJournalRepository
) {
    val substances: Flow<List<Substance>> = repo.substances

    val realSubstances: Flow<List<Substance>> = substances.map { list ->
        list.filter { sub ->
            sub.routesOfAdministration.isNotEmpty() ||
            sub.effects.isNotEmpty() ||
            sub.dosageBands.isNotEmpty()
        }
    }

    /**
     * Shared taxonomy annotation: broad and specific classes are computed once
     * per substance here, so broad options, specific options, and filtered
     * results all reuse the same pass instead of mapping the taxonomy 3x per
     * keystroke.
     */
    private data class AnnotatedSubstance(
        val substance: Substance,
        val broads: Set<String>,
        val specificsByBroad: Map<String, List<String>>,
        /** Name, aliases and classes lowercased once, so a query scan allocates nothing. */
        val nameLower: String,
        val aliasesLower: List<String>,
        val classesLower: List<String>,
        /** Popularity tier, fixed per substance: only breaks a search tie. */
        val popularity: Int,
    )

    private var annotatedSource: List<Substance>? = null
    private var annotatedCache: List<AnnotatedSubstance> = emptyList()

    // Taxonomy annotation is the heaviest pass here; the repository reuses its list instance between mutations.
    private fun annotated(list: List<Substance>): List<AnnotatedSubstance> {
        if (annotatedSource === list) return annotatedCache
        val computed = list.map { sub ->
            val broads = vmBroads(sub)
            AnnotatedSubstance(
                substance = sub,
                broads = broads,
                specificsByBroad = broads.associateWith { broad -> vmSpecifics(sub, broad) },
                nameLower = sub.name.lowercase(),
                aliasesLower = sub.aliases.map { it.lowercase() },
                classesLower = sub.substanceClass.map { it.lowercase() },
                popularity = SubstancePopularity.tierOf(sub.name),
            )
        }
        annotatedSource = list
        annotatedCache = computed
        return computed
    }

    private val annotatedSubstances: Flow<List<AnnotatedSubstance>> = realSubstances
        .map { list -> annotated(list) }
        // 1675 substances through the taxonomy is the heaviest pass in this screen; keep it off the UI thread.
        .flowOn(Dispatchers.Default)

    /**
     * Level one: broad categories present in the data, in taxonomy order,
     * each with its substance count.
     */
    val broadOptions: Flow<List<BroadOption>> = annotatedSubstances.map { list ->
        val counts = mutableMapOf<String, Int>()
        list.forEach { annotated ->
            annotated.broads.forEach { id ->
                counts[id] = (counts[id] ?: 0) + 1
            }
        }
        SubstanceTaxonomy.broads.mapNotNull { broad ->
            counts[broad.id]?.let { BroadOption(broad.id, broad.label, it) }
        }
    }.flowOn(Dispatchers.Default)

    val activeBroad = MutableStateFlow<String?>(null)

    /**
     * Level two: raw class labels under the active broad, most common
     * first, each with its count within the broad.
     */
    val specificOptions: Flow<List<SpecificOption>> =
        combine(annotatedSubstances, activeBroad) { list, broad ->
            if (broad == null) return@combine emptyList()
            list.asSequence()
                .filter { broad in it.broads }
                .flatMap { it.specificsByBroad[broad].orEmpty() }
                .groupingBy { it }.eachCount()
                .map { (label, count) -> SpecificOption(label, count) }
                .sortedByDescending { it.count }
        }.flowOn(Dispatchers.Default)

    val activeSpecifics = MutableStateFlow<Set<String>>(emptySet())

    val query = MutableStateFlow("")

    val substanceDoseStats: Map<String, Pair<Int, Long>>
        get() = repo.substanceDoseStats

    @OptIn(FlowPreview::class)
    val results: Flow<List<Substance>> = combine(
        annotatedSubstances, query.debounce(250.milliseconds), activeBroad, activeSpecifics
    ) { annotated, q, broad, specs ->
        var result = annotated

        if (broad != null) {
            result = result.filter { item ->
                broad in item.broads
            }
            if (specs.isNotEmpty()) {
                result = result.filter { item ->
                    item.specificsByBroad[broad].orEmpty().any { it in specs }
                }
            }
        }

        if (q.isNotBlank()) {
            // Ranked so an exact name beats the analogs that share its letters (LSD before 1B-LSD).
            val lq = q.trim().lowercase()
            result = result
                .mapNotNull { item ->
                    SubstanceSearch
                        .scoreLower(lq, item.nameLower, item.aliasesLower, item.classesLower)
                        ?.let { item to it }
                }
                .sortedWith(
                    compareBy(
                        { (_, rank) -> rank },
                        { (item, _) -> item.popularity },
                        { (item, _) -> item.substance.name.length },
                        { (item, _) -> item.nameLower },
                    )
                )
                .map { it.first }
        }

        result.map { it.substance }
    }.flowOn(Dispatchers.Default)

    fun selectBroad(id: String?) {
        if (activeBroad.value != id) {
            activeBroad.value = id
            activeSpecifics.value = emptySet()
        }
    }

    fun toggleSpecific(label: String) {
        activeSpecifics.value = if (label in activeSpecifics.value) {
            activeSpecifics.value - label
        } else {
            activeSpecifics.value + label
        }
    }

    private fun vmBroads(sub: Substance): Set<String> =
        SubstanceTaxonomy.broadsFor(
            sub.substanceClass,
            sub.iupharData?.interactions ?: emptyList(),
            sub.name,
            sub.curatedSections,
        )

    private fun vmSpecifics(sub: Substance, broad: String): List<String> =
        SubstanceTaxonomy.specificsFor(
            broad,
            sub.substanceClass,
            sub.iupharData?.interactions ?: emptyList(),
            sub.name,
            sub.curatedSections,
        )

    fun clearFilters() {
        query.value = ""
        activeBroad.value = null
        activeSpecifics.value = emptySet()
    }

    companion object {
        fun create(repo: IJournalRepository): SubstanceScreenViewModel = SubstanceScreenViewModel(repo)
    }
}
