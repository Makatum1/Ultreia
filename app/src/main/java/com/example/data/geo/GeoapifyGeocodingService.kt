package com.example.data.geo

import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

data class GeoapifyPlace(
    val displayName: String,
    val lat: Double,
    val lon: Double
)

object GeoapifyGeocodingService {

    private val client = OkHttpClient.Builder()
        .connectTimeout(5, TimeUnit.SECONDS)
        .readTimeout(5, TimeUnit.SECONDS)
        .build()

    fun searchAutocomplete(
        query: String,
        apiKey: String,
        lang: String = "es",
        limit: Int = 8
    ): List<GeoapifyPlace> {
        val cleanQuery = query.trim()
        val cleanKey = apiKey.trim()
        if (cleanQuery.length < 2 || cleanKey.isBlank()) return emptyList()

        return try {
            val encodedText = URLEncoder.encode(cleanQuery, "UTF-8")
            val safeLang = lang.take(2).lowercase().ifBlank { "es" }
            val url = "https://api.geoapify.com/v1/geocode/autocomplete" +
                "?text=$encodedText&limit=$limit&lang=$safeLang&format=json&apiKey=$cleanKey"
            val req = Request.Builder().url(url).get().build()

            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return emptyList()
                val body = resp.body?.string().orEmpty()
                val results = JSONObject(body).optJSONArray("results") ?: return emptyList()
                val out = mutableListOf<GeoapifyPlace>()
                val seen = mutableSetOf<String>()
                for (i in 0 until results.length()) {
                    val obj = results.optJSONObject(i) ?: continue
                    val lat = obj.optDouble("lat", Double.NaN)
                    val lon = obj.optDouble("lon", Double.NaN)
                    if (lat.isNaN() || lon.isNaN()) continue

                    val city = obj.optString("city").ifBlank {
                        obj.optString("town").ifBlank {
                            obj.optString("village").ifBlank {
                                obj.optString("hamlet").ifBlank { obj.optString("name") }
                            }
                        }
                    }
                    val state = obj.optString("state").ifBlank { obj.optString("county") }
                    val country = obj.optString("country")
                    val formatted = obj.optString("formatted")

                    val label = when {
                        city.isNotBlank() && state.isNotBlank() && !state.equals(city, ignoreCase = true) -> "$city, $state"
                        city.isNotBlank() && country.isNotBlank() -> "$city, $country"
                        formatted.isNotBlank() -> formatted
                        else -> continue
                    }
                    if (seen.add(label.lowercase())) {
                        out.add(GeoapifyPlace(label, lat, lon))
                    }
                }
                out
            }
        } catch (_: Exception) {
            emptyList()
        }
    }
}
