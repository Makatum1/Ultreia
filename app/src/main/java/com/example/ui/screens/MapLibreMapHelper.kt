package com.example.ui.screens

import com.example.data.model.StageEntity

data class LatLng(
    val latitude: Double,
    val longitude: Double
)

enum class MapLayerType(val label: String, val iconDescription: String) {
    ROADMAP("Geoapify", "Mapa callejero claro (por defecto)"),
    OPEN_STREET_MAP("OpenStreetMap", "Mapa colaborativo OpenStreetMap"),
    HYBRID("Satélite (Esri World Imagery)", "Imágenes satélite de alta resolución"),
    TERRAIN("Relieve (OpenTopoMap)", "Mapa topográfico de relieve y senderos")
}

data class MapLibreStageItem(
    val stage: StageEntity,
    val points: List<LatLng>,
    val hasGpx: Boolean,
    val colorHex: String,
    val caminoName: String
)

fun isPointInSatSupportedCountries(lat: Double, lon: Double): Boolean {
    val inSpainMain = lat in 35.8..43.9 && lon in -9.4..4.5
    val inCanarias = lat in 27.4..29.6 && lon in -18.5..-13.2
    val inFrance = lat in 41.3..51.2 && lon in -5.2..9.7
    val inPortugal = lat in 36.9..42.2 && lon in -9.6..-6.1
    return inSpainMain || inCanarias || inFrance || inPortugal
}

fun arePointsInSatSupportedCountries(points: List<LatLng>): Boolean {
    if (points.isEmpty()) return true
    return points.any { isPointInSatSupportedCountries(it.latitude, it.longitude) }
}

fun getAttributionTextForLayer(layer: MapLayerType, isDarkTheme: Boolean = false): String {
    return when (layer) {
        MapLayerType.ROADMAP -> "Geoapify © OpenMapTiles · Datos © OpenStreetMap"
        MapLayerType.OPEN_STREET_MAP -> "OpenStreetMap · Datos © OpenStreetMap"
        MapLayerType.HYBRID -> "Satélite · Esri World Imagery"
        MapLayerType.TERRAIN -> "Relieve · OpenTopoMap (CC-BY-SA)"
    }
}
