package com.example

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.RectF
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import com.example.data.gpx.GpxParser
import com.example.data.model.CaminoEntity
import com.example.data.model.GpxPoint
import com.example.data.model.StageEntity
import com.example.data.pdf.PdfSatelliteMapHelper
import com.example.ui.components.TownAutoCompleteField
import com.example.ui.screens.InteractiveMapScreen
import com.example.ui.screens.MapLayerType
import com.example.ui.screens.TownCoordinates
import com.example.ui.screens.getAttributionTextForLayer
import com.example.ui.theme.UltreiaTheme
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class UltreiaRecentChangesTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun mapLayers_areExactFourAuthorizedLayersWithoutForbiddenTerms() {
        val layers = MapLayerType.values().toList()
        assertEquals(4, layers.size)
        assertEquals(
            listOf("Geoapify", "OpenStreetMap", "Satélite (Esri World Imagery)", "Relieve (OpenTopoMap)"),
            layers.map { it.label }
        )
        layers.forEach { layer ->
            val attr = getAttributionTextForLayer(layer)
            assertFalse(layer.label.contains("oficial", ignoreCase = true))
            assertFalse(layer.iconDescription.contains("oficial", ignoreCase = true))
            assertFalse(attr.contains("oficial", ignoreCase = true))
            assertFalse(attr.contains("google", ignoreCase = true))
        }
    }

    @Test
    fun townCoordinates_rememberAndFind_ignoresAccentsAndPersistsInSharedPrefs() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        TownCoordinates.rememberPlaceCoordinates(
            name = "Las Médulas, León, Castilla y León, España",
            lat = 42.4601,
            lon = -6.7623,
            context = ctx
        )
        TownCoordinates.rememberPlaceCoordinates(
            name = "Las Médulas",
            lat = 42.4601,
            lon = -6.7623,
            context = ctx
        )

        val exact = TownCoordinates.findCoordinates("Las Médulas", ctx)
        val noAccent = TownCoordinates.findCoordinates("las medulas", ctx)
        assertNotNull(exact)
        assertNotNull(noAccent)
        assertEquals(42.4601, exact!!.first, 0.0001)
        assertEquals(-6.7623, exact.second, 0.0001)
        assertEquals(42.4601, noAccent!!.first, 0.0001)
        assertEquals(-6.7623, noAccent.second, 0.0001)
    }

    @Test
    fun townCoordinates_findTownsInBounds_returnsVisibleCitiesWithoutDuplicates() {
        val towns = TownCoordinates.findTownsInBounds(
            minLat = 42.30,
            maxLat = 43.00,
            minLon = -8.70,
            maxLon = -6.50,
            maxCount = 20
        )
        assertTrue(towns.isNotEmpty())
        val uniqueNames = towns.map { it.first.lowercase() }.toSet()
        assertEquals(towns.size, uniqueNames.size)
    }

    @Test
    fun pdfMapHelper_drawNonOverlappingLabels_neverOverlapsPlacedRects() {
        val bmp = Bitmap.createBitmap(800, 500, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val bounds = RectF(0f, 0f, 800f, 500f)
        val points = listOf(
            GpxPoint(42.8805, -8.5456),
            GpxPoint(42.9000, -8.4000),
            GpxPoint(42.9150, -8.2000),
            GpxPoint(42.9300, -8.0000)
        )
        val occupied = mutableListOf<RectF>()

        PdfSatelliteMapHelper.drawNonOverlappingSatelliteTownLabels(
            canvas = canvas,
            bounds = bounds,
            points = points,
            stages = emptyList(),
            totalKm = 45.0,
            occupiedRects = occupied,
            projectX = { lon -> ((lon + 8.7) / 1.0 * 750.0).toFloat() },
            projectY = { lat -> ((43.1 - lat) / 0.5 * 450.0).toFloat() }
        )

        // Las pastillas añadidas después de las 3 reservas iniciales no deben solaparse entre sí
        val placedPills = occupied.drop(3)
        for (i in placedPills.indices) {
            for (j in i + 1 until placedPills.size) {
                assertFalse(
                    "Las etiquetas $i y $j no deben solaparse",
                    RectF.intersects(placedPills[i], placedPills[j])
                )
            }
        }
        bmp.recycle()
    }

    @Test
    fun interactiveMapScreen_rendersOsmdroidWithAuthorizedLayersAndFitRouteButton() {
        val camino = CaminoEntity(
            id = 1L,
            title = "Camino Francés",
            subtitle = "Etapas de prueba",
            isTravelGuide = false
        )
        val gpxJson = GpxParser.serializePoints(
            listOf(
                GpxPoint(42.8805, -8.5456),
                GpxPoint(42.8900, -8.5200)
            )
        )
        val stage = StageEntity(
            id = 10L,
            caminoId = 1L,
            dayNumber = 1,
            title = "Santiago",
            origin = "Arzúa",
            destination = "Santiago",
            distanceKm = 38.0,
            elevationGainM = 200,
            elevationLossM = 180,
            estimatedTime = "6h 00m",
            difficulty = "Media",
            gpxTrackJson = gpxJson
        )

        composeRule.setContent {
            UltreiaTheme {
                InteractiveMapScreen(
                    camino = camino,
                    stages = listOf(stage),
                    onStageClick = {}
                )
            }
        }

        composeRule.onNodeWithTag("osmdroid_map_view").assertIsDisplayed()
        composeRule.onNodeWithTag("btn_fit_route").assertIsDisplayed()
        composeRule.onNodeWithTag("btn_zoom_in").assertIsDisplayed()
        composeRule.onNodeWithTag("btn_zoom_out").assertIsDisplayed()
        composeRule.onNodeWithTag("btn_my_location").assertIsDisplayed()
        composeRule.onNodeWithTag("map_attribution_badge").assertDoesNotExist()

        composeRule.onNodeWithTag("btn_map_layers").performClick()
        composeRule.onNodeWithText("Geoapify").assertIsDisplayed()
        composeRule.onNodeWithText("OpenStreetMap").assertIsDisplayed()
        composeRule.onNodeWithText("Satélite (Esri World Imagery)").assertIsDisplayed()
        composeRule.onNodeWithText("Relieve (OpenTopoMap)").assertIsDisplayed()
        composeRule.onNodeWithText("Etiquetas y nombres").assertDoesNotExist()
        composeRule.onNodeWithText("Senderos y caminos").assertDoesNotExist()
    }

    @Test
    fun townAutoCompleteField_acceptsInputWithoutCommaAndRendersCleanly() {
        var currentText = ""
        composeRule.setContent {
            UltreiaTheme {
                TownAutoCompleteField(
                    value = currentText,
                    onValueChange = { currentText = it },
                    label = "Origen"
                )
            }
        }

        composeRule.onNodeWithText("Origen").performTextInput("Las Médulas")
        assertEquals("Las Médulas", currentText)
    }

    @Test
    fun townCoordinates_searchPlacesAsync_matchesAccentsAndSwappedWordOrder() = kotlinx.coroutines.runBlocking {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val swapped = TownCoordinates.searchPlacesAsync("medulas las", ctx)
        assertTrue(
            "Debe encontrar Las Médulas aunque cambien las tildes o el orden",
            swapped.places.any { it.displayName.contains("Médulas", ignoreCase = true) || it.displayName.contains("Medulas", ignoreCase = true) }
        )

        val noAccent = TownCoordinates.searchPlacesAsync("roncesvalles", ctx)
        assertTrue(
            "Debe encontrar Roncesvalles sin necesidad de coma",
            noAccent.places.any { it.displayName.equals("Roncesvalles", ignoreCase = true) }
        )
    }
}
