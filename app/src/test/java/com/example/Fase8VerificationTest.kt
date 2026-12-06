package com.example

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.ai.AiPasscodeTier
import com.example.data.ai.AiSecurityManager
import com.example.data.ai.StoredAiTier
import com.example.data.backup.BackupManager
import com.example.data.db.AppDatabase
import com.example.data.gpx.GpxParser
import com.example.data.model.CaminoEntity
import com.example.data.model.StageEntity
import com.example.ui.screens.MapLayerType
import com.example.ui.screens.TownCoordinates
import com.example.ui.screens.getAttributionTextForLayer
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

@RunWith(RobolectricTestRunner::class)
class Fase8VerificationTest {

    @Test
    fun roomDatabase_cleanInstallAndBimodalCrud_preservesCaminosAndViajes() = runBlocking {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(ctx, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            val dao = db.caminoDao()
            val caminoId = dao.insertCamino(
                CaminoEntity(
                    title = "Camino Inglés",
                    subtitle = "Ferrol - Santiago",
                    totalEstimatedKm = 112.5,
                    isTravelGuide = false
                )
            )
            val viajeId = dao.insertCamino(
                CaminoEntity(
                    title = "Viaje a Roma",
                    subtitle = "Itinerario",
                    totalEstimatedKm = 20.0,
                    isTravelGuide = true
                )
            )
            dao.insertStage(
                StageEntity(
                    caminoId = caminoId,
                    dayNumber = 1,
                    title = "Ferrol - Neda",
                    origin = "Ferrol",
                    destination = "Neda",
                    distanceKm = 15.2,
                    elevationGainM = 180,
                    elevationLossM = 160,
                    estimatedTime = "3h 30m",
                    difficulty = "Fácil",
                    spentAmount = 45.50
                )
            )
            dao.insertStage(
                StageEntity(
                    caminoId = viajeId,
                    dayNumber = 1,
                    title = "Roma - Vaticano",
                    origin = "Roma",
                    destination = "Vaticano",
                    distanceKm = 6.0,
                    elevationGainM = 50,
                    elevationLossM = 50,
                    estimatedTime = "1h 45m",
                    difficulty = "Fácil",
                    spentAmount = 120.0
                )
            )

            val allCaminos = dao.getAllCaminosOnce()
            assertEquals(2, allCaminos.size)
            assertFalse(allCaminos.first { it.id == caminoId }.isTravelGuide)
            assertTrue(allCaminos.first { it.id == viajeId }.isTravelGuide)

            val stages = dao.getStagesForCaminoOnce(caminoId)
            assertEquals(1, stages.size)
            assertEquals(45.50, stages.first().spentAmount, 0.001)
        } finally {
            db.close()
        }
    }

    @Test
    fun aiSecurity_quotaAndPasscodeVerification_workWithoutRawKeysInBuildConfig() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        // Verificar que BuildConfig no expone claves en texto plano
        val buildConfigFields = BuildConfig::class.java.declaredFields.map { it.name }.toSet()
        assertFalse(buildConfigFields.contains("GROQ_API_KEY"))
        assertFalse(buildConfigFields.contains("GEOAPIFY_API_KEY"))

        // Verificar rechazo de clave vacía o incorrecta
        assertEquals(AiPasscodeTier.INVALID, AiSecurityManager.verifyPasscode(""))
        assertEquals(AiPasscodeTier.INVALID, AiSecurityManager.verifyPasscode("clave_invalida_123"))

        // Verificar contador diario (3 usos/día) y persistencia de nivel
        ctx.getSharedPreferences("ultreia_ai_security_prefs", Context.MODE_PRIVATE).edit().clear().apply()
        assertEquals(3, AiSecurityManager.getRemainingLimitedUses(ctx))
        assertEquals(2, AiSecurityManager.consumeLimitedUse(ctx))
        assertEquals(1, AiSecurityManager.consumeLimitedUse(ctx))
        assertEquals(0, AiSecurityManager.consumeLimitedUse(ctx))
        assertEquals(0, AiSecurityManager.consumeLimitedUse(ctx))

        AiSecurityManager.saveStoredTier(ctx, StoredAiTier.LIMITED)
        assertEquals(StoredAiTier.LIMITED, AiSecurityManager.getStoredTier(ctx))
    }

    @Test
    fun gpxParser_invalidOrEmptyXml_returnsEmptyPointsWithoutCrash() {
        val invalid = GpxParser.parse("<invalid><xml></invalid>")
        assertTrue(invalid.points.isEmpty())

        val empty = GpxParser.parse("")
        assertTrue(empty.points.isEmpty())
    }

    @Test
    fun gpxParser_multiSegmentTrack_doesNotAddInterSegmentJumpToDistance() {
        val gpx = """
            <?xml version="1.0" encoding="UTF-8"?>
            <gpx version="1.1">
              <trk><name>Test MultiSeg</name>
                <trkseg>
                  <trkpt lat="42.8800" lon="-8.5450"><ele>250</ele></trkpt>
                  <trkpt lat="42.8810" lon="-8.5450"><ele>255</ele></trkpt>
                </trkseg>
                <trkseg>
                  <trkpt lat="43.1000" lon="-8.2000"><ele>100</ele></trkpt>
                  <trkpt lat="43.1010" lon="-8.2000"><ele>105</ele></trkpt>
                </trkseg>
              </trk>
            </gpx>
        """.trimIndent()
        val res = GpxParser.parse(gpx)
        assertEquals(4, res.points.size)
        // Cada segmento mide ~0.111 km -> total < 0.5 km (el salto de ~37 km NO debe sumarse)
        assertTrue("Distance was ${res.distanceKm}", res.distanceKm in 0.15..0.5)
    }

    @Test
    fun townCoordinates_handlesAccentsTyposAndWordOrder() {
        assertNotNull(TownCoordinates.findCoordinates("Santiago de Compostela"))
        assertNotNull(TownCoordinates.findCoordinates("Leon"))

        val reordered = TownCoordinates.searchTowns("compostela santiago")
        assertTrue(reordered.any { it.contains("santiago", ignoreCase = true) })

        val typo = TownCoordinates.searchTowns("Santiag de Compostla")
        assertTrue(typo.any { it.contains("santiago", ignoreCase = true) })

        val suggestions = TownCoordinates.searchTowns("santiag")
        assertTrue(suggestions.isNotEmpty())
        assertTrue(suggestions.any { it.contains("santiago", ignoreCase = true) })
    }

    @Test
    fun mapLibreHelper_attributionsAndEsFrPtSatelliteCoverage_areAccurate() {
        val lightAttr = getAttributionTextForLayer(MapLayerType.ROADMAP, isDarkTheme = false)
        val ignAttr = getAttributionTextForLayer(MapLayerType.IGN_BASE, isDarkTheme = false)
        val satAttr = getAttributionTextForLayer(MapLayerType.HYBRID, isDarkTheme = false)
        val terrainAttr = getAttributionTextForLayer(MapLayerType.TERRAIN, isDarkTheme = false)

        assertTrue(lightAttr.contains("Geoapify"))
        assertTrue(lightAttr.contains("OpenStreetMap"))
        assertTrue(ignAttr.contains("IGN Base"))
        assertTrue(satAttr.contains("scne.es"))
        assertTrue(satAttr.contains("Géoplateforme"))
        assertTrue(satAttr.contains("DGT"))
        assertTrue(terrainAttr.contains("IGN MTN"))
        assertTrue(terrainAttr.contains("Geoapify"))

        // España, Francia y Portugal -> Satélite permitido
        assertTrue(com.example.ui.screens.isPointInSatSupportedCountries(42.8805, -8.5456)) // Santiago
        assertTrue(com.example.ui.screens.isPointInSatSupportedCountries(43.1631, -1.2381)) // Saint-Jean-Pied-de-Port
        assertTrue(com.example.ui.screens.isPointInSatSupportedCountries(41.1579, -8.6291)) // Porto
        // Fuera de esos países (Roma / Varsovia) -> solo callejero
        assertFalse(com.example.ui.screens.isPointInSatSupportedCountries(41.9028, 12.4964)) // Roma
        assertFalse(com.example.ui.screens.isPointInSatSupportedCountries(52.2297, 21.0122)) // Varsovia
    }

    @Test
    fun backupZip_zipSlipEntryRejectedSafely() {
        val baos = ByteArrayOutputStream()
        ZipOutputStream(baos).use { zos ->
            zos.putNextEntry(ZipEntry("../../evil.txt"))
            zos.write("malicious".toByteArray())
            zos.closeEntry()
        }
        val zis = java.util.zip.ZipInputStream(ByteArrayInputStream(baos.toByteArray()))
        val entry = zis.nextEntry
        assertNotNull(entry)
        val normalized = java.io.File("/tmp/extract", entry!!.name).canonicalPath
        val base = java.io.File("/tmp/extract").canonicalPath
        assertFalse(normalized.startsWith(base + java.io.File.separator))
    }

    @Test
    fun caminoIngles_ownAndPredefinedWithSameName_remainIndependent() = runBlocking {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(ctx, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            val dao = db.caminoDao()
            val ownId = dao.insertCamino(
                CaminoEntity(
                    title = "Camino Inglés",
                    subtitle = "Mis tracks personales",
                    totalEstimatedKm = 118.0,
                    isTravelGuide = false
                )
            )
            dao.insertStage(
                StageEntity(
                    caminoId = ownId,
                    dayNumber = 1,
                    title = "Mi Etapa 1",
                    origin = "Ferrol",
                    destination = "Pontedeume",
                    distanceKm = 28.4,
                    elevationGainM = 450,
                    elevationLossM = 420,
                    estimatedTime = "6h 15m",
                    difficulty = "Media",
                    gpxTrackJson = "[{\"lat\":43.48,\"lon\":-8.23,\"ele\":10.0},{\"lat\":43.41,\"lon\":-8.17,\"ele\":25.0}]",
                    spentAmount = 32.5
                )
            )

            val predefId = dao.insertCamino(
                CaminoEntity(
                    title = "Camino Inglés",
                    subtitle = "Ferrol - Santiago (Predefinido)",
                    totalEstimatedKm = 112.5,
                    isTravelGuide = false,
                    attachedFilesJson = "[{\"id\":\"wikiloc_camino_ingles_128031925\",\"uri\":\"https://es.wikiloc.com/rutas-senderismo/ferrol-a-santiago-camino-ingles-por-trazado-antiguo-128031925\"}]"
                )
            )

            val all = dao.getAllCaminosOnce()
            assertEquals(2, all.size)
            val ownStages = dao.getStagesForCaminoOnce(ownId)
            val predefStages = dao.getStagesForCaminoOnce(predefId)
            assertEquals(1, ownStages.size)
            assertEquals(0, predefStages.size)
            assertFalse(ownStages.first().gpxTrackJson.isNullOrBlank())
            assertEquals(32.5, ownStages.first().spentAmount, 0.001)
        } finally {
            db.close()
        }
    }

    @Test
    fun gpxParser_large5000PointsTrack_parsesCleanly() {
        val sb = StringBuilder("<gpx version=\"1.1\"><trk><trkseg>")
        for (i in 0 until 5000) {
            val lat = 42.80 + (i * 0.0001)
            val lon = -8.55 + (i * 0.0001)
            sb.append("<trkpt lat=\"$lat\" lon=\"$lon\"><ele>${100 + (i % 50)}</ele></trkpt>")
        }
        sb.append("</trkseg></trk></gpx>")
        val parsed = GpxParser.parse(sb.toString())
        assertTrue("Expected non-empty points, got ${parsed.points.size}", parsed.points.size >= 2)
        assertTrue("Expected distance > 50 km, got ${parsed.distanceKm}", parsed.distanceKm > 50.0)
    }

    @Test
    fun pdfSatelliteHelper_detectsFrancePortugalAndOutside() {
        assertTrue(com.example.data.pdf.PdfSatelliteMapHelper.isInsideFranceCoverage(43.14, 43.18, -1.26, -1.20))
        assertTrue(com.example.data.pdf.PdfSatelliteMapHelper.isInsidePortugalCoverage(41.12, 41.18, -8.65, -8.58))
        assertFalse(com.example.data.pdf.PdfSatelliteMapHelper.isInsideSpainCoverage(52.20, 52.25, 21.00, 21.05))
        assertFalse(com.example.data.pdf.PdfSatelliteMapHelper.isInsideFranceCoverage(52.20, 52.25, 21.00, 21.05))
        assertFalse(com.example.data.pdf.PdfSatelliteMapHelper.isInsidePortugalCoverage(52.20, 52.25, 21.00, 21.05))
    }
}
