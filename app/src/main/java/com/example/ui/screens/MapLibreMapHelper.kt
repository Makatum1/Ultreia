package com.example.ui.screens

import com.example.data.model.StageEntity

data class LatLng(
    val latitude: Double,
    val longitude: Double
)

enum class MapLayerType(val label: String, val iconDescription: String) {
    ROADMAP("Callejero", "Mapa callejero claro"),
    IGN_BASE("Callejero IGN", "Mapa callejero IGN España"),
    HYBRID("Satélite", "Vista satélite híbrida"),
    TERRAIN("Relieve", "Mapa de relieve y terreno")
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
        MapLayerType.IGN_BASE -> "© Sistema Cartográfico Nacional (scne.es) · IGN Base (CC BY 4.0)"
        MapLayerType.HYBRID -> "© Sistema Cartográfico Nacional (scne.es) IGN PNOA · © IGN France Géoplateforme · © DGT/SNIG Portugal"
        MapLayerType.TERRAIN -> "© Sistema Cartográfico Nacional (scne.es) IGN MTN · Geoapify © OpenStreetMap"
    }
}
