package app.journal.catalog

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Reads the catalog the build script produced. The Gradle test task passes its
 * path as nepenthe.catalog; without that file the test reports nothing to check.
 */
class SubstanceCatalogTest {

    private val available: Boolean = System.getProperty("nepenthe.catalog") != null

    @Test
    fun readsTheBuiltCatalog() {
        if (!available) return
        assertTrue(SubstanceCatalog.count() > 500, "catalog should carry the merged library")
        assertNotNull(SubstanceCatalog.contentVersion())
    }

    @Test
    fun readsSubstanceChildren() {
        if (!available) return
        val lsd = assertNotNull(SubstanceCatalog.byName("LSD"))
        assertEquals("cid:5761", lsd.id)
        assertEquals(180.0, lsd.halfLifeMinutes)
        assertTrue("oral" in lsd.routes, "LSD should carry an oral route")
        val common = lsd.doseRanges.firstOrNull { it.route == "oral" && it.tier == "common" }
        assertNotNull(common)
        assertEquals(75.0, common.min)
        assertEquals(150.0, common.max)
        assertEquals("µg", common.unit)
    }

    @Test
    fun searchesByAlias() {
        if (!available) return
        val hits = SubstanceCatalog.search("acid")
        assertTrue(hits.isNotEmpty(), "alias search should find LSD by its street name")
    }

    @Test
    fun reportsWhichSourceSuppliedEachField() {
        if (!available) return
        assertEquals(listOf("dosewiki"), CatalogSource.provenanceFor("cid:5761")["dosage"])
        assertEquals(listOf("drug-community"), CatalogSource.provenanceFor("dc:2c-ef")["dosage"])
    }

    @Test
    fun shipsEverySourceWithItsLicence() {
        if (!available) return
        val sources = CatalogSource.sources().associateBy { it.name }
        assertTrue("dosewiki" in sources, "DoseWiki rows need a source entry")
        assertTrue("drug-community" in sources, "drug.community rows need a source entry")
        assertTrue(sources.values.all { it.licence.isNotBlank() && it.url.isNotBlank() })
    }

    @Test
    fun mapsToleranceLinesIntoTheSubstanceModel() {
        if (!available) return
        val lsd = CatalogSource.loadSubstances(withPayload = false).firstOrNull { it.id == "cid:5761" }
        assertNotNull(lsd, "LSD must map out of the catalog")
        assertTrue(
            lsd.crossTolerances.any { it.startsWith("Full tolerance:") },
            "tolerance lines feed the dashboard kinetics, got ${lsd.crossTolerances}",
        )
        assertTrue(
            lsd.crossTolerances.any { it.startsWith("Zero tolerance:") },
            "the recovery time must survive the mapping too",
        )
    }

    @Test
    fun startupPayloadsCarryOnlyTheListBlocks() {
        if (!available) return
        val core = CatalogSource.loadSubstances(withPayload = false)
        val lsd = assertNotNull(
            CatalogSource.loadStartupPayloads(core).firstOrNull { it.id == "cid:5761" },
            "LSD must come back from the startup payload pass",
        )
        assertNotNull(lsd.chemicalProperties?.molecularFormula, "search reads the formula")
        assertTrue(!lsd.iupharData?.interactions.isNullOrEmpty(), "taxonomy reads the IUPHAR interactions")
        assertNull(lsd.pdspData, "the heavy blocks wait for the detail screen")
        assertNull(lsd.bindingdbData)
        assertNull(lsd.wikipediaData)
    }

    @Test
    fun theDetailPayloadIsDecodableForOneSubstance() {
        if (!available) return
        val core = CatalogSource.loadSubstances(withPayload = false).first { it.id == "cid:5761" }
        val merged = core.withPharmacology(CatalogSource.pharmacologyFor("cid:5761"))
        assertTrue((merged.pdspData?.records?.size ?: 0) > 0, "LSD carries PDSP records in the full payload")
        assertTrue((merged.chemblData?.bioactivities?.size ?: 0) > 0, "and ChEMBL bioactivities")
        assertNull(CatalogSource.pharmacologyFor("cid:does-not-exist"), "an unknown id decodes nothing")
    }

    @Test
    fun bundledDatabaseAdvertisesTheGeneratedSchemaVersion() {
        if (!available) return
        val path = System.getProperty("nepenthe.catalog")
        // A bundled file with an older user_version makes SQLDelight run a migration on first open.
        java.sql.DriverManager.getConnection("jdbc:sqlite:$path").use { connection ->
            connection.createStatement().use { statement ->
                statement.executeQuery("PRAGMA user_version").use { rows ->
                    assertTrue(rows.next(), "user_version must be readable")
                    assertEquals(app.journal.catalog.db.CatalogDatabase.Schema.version, rows.getLong(1))
                }
            }
        }
    }
}
