package com.example.data.pdf

import com.example.data.model.GpxPoint
import org.junit.Assert.*
import org.junit.Test

class PdfSatelliteMapHelperTest {

    @Test
    fun isInsideSpainCoverage_identifiesSpainPortugalAndFrance() {
        // Santiago de Compostela (Galicia) -> España (IGN PNOA)
        assertTrue(PdfSatelliteMapHelper.isInsideSpainCoverage(42.85, 42.91, -8.58, -8.50))
        // Pamplona (Navarra) -> España (IGN PNOA)
        assertTrue(PdfSatelliteMapHelper.isInsideSpainCoverage(42.78, 42.84, -1.68, -1.60))
        // Gran Canaria (Canarias) -> España (IGN PNOA)
        assertTrue(PdfSatelliteMapHelper.isInsideSpainCoverage(27.80, 28.15, -15.80, -15.35))

        // Porto (Portugal) -> Fuera de España (Sentinel-2)
        assertFalse(PdfSatelliteMapHelper.isInsideSpainCoverage(41.12, 41.18, -8.65, -8.58))
        // Saint-Jean-Pied-de-Port (Francia) -> Fuera de España (Sentinel-2)
        assertFalse(PdfSatelliteMapHelper.isInsideSpainCoverage(43.14, 43.18, -1.26, -1.20))
    }

    @Test
    fun mercatorProjection_returnsZeroAtOriginAndValidRangeForSantiago() {
        assertEquals(0.0, PdfSatelliteMapHelper.lonToMercatorX(0.0), 1e-6)
        assertEquals(0.0, PdfSatelliteMapHelper.latToMercatorYMeters(0.0), 1e-6)

        val sx = PdfSatelliteMapHelper.lonToMercatorX(-8.5456)
        val sy = PdfSatelliteMapHelper.latToMercatorYMeters(42.8805)
        assertTrue(sx < -900000.0 && sx > -1000000.0)
        assertTrue(sy > 5200000.0 && sy < 5400000.0)
    }

    @Test
    fun haversineMeters_detectsSegmentGapsOver1500Meters() {
        val p1 = GpxPoint(42.8805, -8.5456)
        val p2 = GpxPoint(42.8810, -8.5450) // ~70 m
        val p3 = GpxPoint(42.9200, -8.5450) // > 4 km gap
        assertTrue(PdfSatelliteMapHelper.haversineMeters(p1.lat, p1.lon, p2.lat, p2.lon) < 1500.0)
        assertTrue(PdfSatelliteMapHelper.haversineMeters(p2.lat, p2.lon, p3.lat, p3.lon) > 1500.0)
    }
}
