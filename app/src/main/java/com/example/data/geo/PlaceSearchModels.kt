package com.example.data.geo

enum class ProviderStatus {
    OK,
    NO_RESULTS,
    NO_CONNECTION,
    QUOTA_EXCEEDED,
    SERVICE_DOWN,
    NO_API_KEY
}

data class PlaceCandidate(
    val displayName: String,
    val placeType: String,
    val locality: String,
    val lat: Double,
    val lon: Double,
    val source: String,
    val distanceKm: Double? = null
)

data class ProviderSearchResult(
    val places: List<PlaceCandidate>,
    val status: ProviderStatus,
    val detailMessage: String? = null
)

data class PlaceSearchOutcome(
    val places: List<PlaceCandidate>,
    val statusMessage: String? = null,
    val isError: Boolean = false
)
