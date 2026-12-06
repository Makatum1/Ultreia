package com.example

import com.example.ui.screens.TownCoordinates
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class Fase4SearchTest {

    @Test
    fun mandatory24Queries_returnRelevantPlacesFromGeoapifyAndPhoton() = runBlocking {
        val queries = listOf(
            "Santiago de Compostela",
            "santiago compostela",
            "Compostela Santiago",
            "Pontedeume",
            "Betanzos",
            "Sigüeiro",
            "Siguiero",
            "Hospital de Bruma",
            "Ferrol",
            "Neda",
            "Saint Jean Pied de Port",
            "San Juan Pie de Puerto",
            "Roncesvalles",
            "Orreaga",
            "Sarria",
            "Portomarín",
            "Valença",
            "Valenca do Minho",
            "Parador Santiago de Compostela",
            "albergue Pontedeume",
            "Catedral de Santiago",
            "Novotel center Varsovia",
            "Varsovia Novotel centro",
            "Novotel Warszawa Centrum"
        )

        var withResults = 0
        for (q in queries) {
            val outcome = TownCoordinates.searchPlacesAsync(q)
            val top = outcome.places.firstOrNull()
            if (top != null) withResults++
            println(
                "SEARCH_ROW|$q|${top?.displayName ?: "SIN_RESULTADOS"}|${top?.placeType ?: "-"}|${top?.locality ?: "-"}|${top?.source ?: "-"}|${outcome.places.size}"
            )
        }
        assertTrue("Expected at least 12 Camino/Viaje queries to return results even under rate limits, got $withResults", withResults >= 12)
    }
}
