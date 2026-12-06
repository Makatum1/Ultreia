package com.example.data.geo

import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.InterruptedIOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.URLEncoder
import java.net.UnknownHostException
import java.util.concurrent.TimeUnit

data class GeoapifyPlace(
    val displayName: String,
    val lat: Double,
    val lon: Double
)

object GeoapifyGeocodingService {

    private val client = OkHttpClient.Builder()
        .connectTimeout(5, TimeUnit.SECONDS)
        .readTimeout(6, TimeUnit.SECONDS)
        .build()

    fun searchPlaces(
        query: String,
        apiKey: String,
        lang: String = "",
        limit: Int = 12,
        biasLat: Double? = null,
        biasLon: Double? = null
    ): ProviderSearchResult {
        val cleanQuery = query.trim()
        val cleanKey = apiKey.trim()
        if (cleanQuery.length < 2) {
            return ProviderSearchResult(emptyList(), ProviderStatus.NO_RESULTS)
        }
        if (cleanKey.isBlank()) {
            return ProviderSearchResult(emptyList(), ProviderStatus.NO_API_KEY, "Sin clave Geoapify")
        }

        return try {
            val encodedText = URLEncoder.encode(cleanQuery, "UTF-8")
            val sb = StringBuilder(
                "https://api.geoapify.com/v1/geocode/autocomplete" +
                    "?text=$encodedText&limit=$limit&format=json&apiKey=$cleanKey"
            )
            val safeLang = lang.take(2).lowercase()
            if (safeLang.isNotBlank()) {
                sb.append("&lang=$safeLang")
            }
            if (biasLat != null && biasLon != null) {
                sb.append("&bias=proximity:$biasLon,$biasLat")
            }

            val req = Request.Builder()
                .url(sb.toString())
                .header("User-Agent", "Ultreia/2.0 (Android)")
                .get()
                .build()

            client.newCall(req).execute().use { resp ->
                when {
                    resp.code == 402 || resp.code == 429 -> {
                        return ProviderSearchResult(emptyList(), ProviderStatus.QUOTA_EXCEEDED, "Cuota agotada en Geoapify")
                    }
                    resp.code == 401 || resp.code == 403 -> {
                        return ProviderSearchResult(emptyList(), ProviderStatus.NO_API_KEY, "Clave Geoapify no válida")
                    }
                    resp.code >= 500 -> {
                        return ProviderSearchResult(emptyList(), ProviderStatus.SERVICE_DOWN, "Servicio Geoapify caído (${resp.code})")
                    }
                    !resp.isSuccessful -> {
                        return ProviderSearchResult(emptyList(), ProviderStatus.SERVICE_DOWN, "Error Geoapify (${resp.code})")
                    }
                }

                val body = resp.body?.string().orEmpty()
                val results = JSONObject(body).optJSONArray("results")
                    ?: return ProviderSearchResult(emptyList(), ProviderStatus.NO_RESULTS)

                val out = mutableListOf<PlaceCandidate>()
                val seen = mutableSetOf<String>()
                for (i in 0 until results.length()) {
                    val obj = results.optJSONObject(i) ?: continue
                    val lat = obj.optDouble("lat", Double.NaN)
                    val lon = obj.optDouble("lon", Double.NaN)
                    if (lat.isNaN() || lon.isNaN()) continue

                    val name = obj.optString("name").trim()
                    val addressLine1 = obj.optString("address_line1").trim()
                    val city = obj.optString("city").ifBlank {
                        obj.optString("town").ifBlank {
                            obj.optString("village").ifBlank {
                                obj.optString("hamlet").ifBlank { obj.optString("municipality") }
                            }
                        }
                    }.trim()
                    val state = obj.optString("state").ifBlank { obj.optString("county") }.trim()
                    val country = obj.optString("country").trim()
                    val formatted = obj.optString("formatted").trim()

                    // Preservar el nombre real del lugar (ej. Parador, Albergue, Catedral, Hotel)
                    val displayName = when {
                        name.isNotBlank() -> name
                        addressLine1.isNotBlank() -> addressLine1
                        city.isNotBlank() -> city
                        formatted.isNotBlank() -> formatted.substringBefore(",").trim()
                        else -> continue
                    }

                    val localityParts = listOfNotNull(
                        city.takeIf { it.isNotBlank() && !it.equals(displayName, ignoreCase = true) },
                        state.takeIf { it.isNotBlank() && !it.equals(city, ignoreCase = true) && !it.equals(displayName, ignoreCase = true) },
                        country.takeIf { it.isNotBlank() && !it.equals(displayName, ignoreCase = true) }
                    )
                    val locality = localityParts.joinToString(", ")

                    val rawType = obj.optString("result_type").ifBlank { obj.optString("category") }
                    val placeType = translateResultType(rawType)

                    val dedupKey = "${displayName.lowercase()}|${locality.lowercase()}"
                    if (seen.add(dedupKey)) {
                        out.add(
                            PlaceCandidate(
                                displayName = displayName,
                                placeType = placeType,
                                locality = locality,
                                lat = lat,
                                lon = lon,
                                source = "Geoapify"
                            )
                        )
                    }
                }

                if (out.isEmpty()) {
                    ProviderSearchResult(emptyList(), ProviderStatus.NO_RESULTS)
                } else {
                    ProviderSearchResult(out, ProviderStatus.OK)
                }
            }
        } catch (e: UnknownHostException) {
            ProviderSearchResult(emptyList(), ProviderStatus.NO_CONNECTION, "Sin conexión a Internet")
        } catch (e: ConnectException) {
            ProviderSearchResult(emptyList(), ProviderStatus.NO_CONNECTION, "Sin conexión a Internet")
        } catch (e: SocketTimeoutException) {
            ProviderSearchResult(emptyList(), ProviderStatus.SERVICE_DOWN, "Tiempo de espera agotado en Geoapify")
        } catch (e: InterruptedIOException) {
            ProviderSearchResult(emptyList(), ProviderStatus.SERVICE_DOWN, "Búsqueda cancelada o agotada")
        } catch (e: Exception) {
            ProviderSearchResult(emptyList(), ProviderStatus.SERVICE_DOWN, e.message ?: "Error en Geoapify")
        }
    }

    fun searchAutocomplete(
        query: String,
        apiKey: String,
        lang: String = "es",
        limit: Int = 8
    ): List<GeoapifyPlace> {
        return searchPlaces(query, apiKey, lang, limit).places.map {
            val full = if (it.locality.isNotBlank()) "${it.displayName}, ${it.locality}" else it.displayName
            GeoapifyPlace(full, it.lat, it.lon)
        }
    }

    private fun translateResultType(raw: String): String {
        return when {
            raw.contains("city", ignoreCase = true) -> "Ciudad"
            raw.contains("town", ignoreCase = true) -> "Pueblo"
            raw.contains("village", ignoreCase = true) || raw.contains("suburb", ignoreCase = true) -> "Localidad"
            raw.contains("amenity", ignoreCase = true) || raw.contains("accommodation", ignoreCase = true) -> "Lugar / Alojamiento"
            raw.contains("tourism", ignoreCase = true) -> "Turismo"
            raw.contains("building", ignoreCase = true) || raw.contains("street", ignoreCase = true) -> "Dirección"
            raw.isBlank() -> "Lugar"
            else -> raw.substringAfterLast(".").replace("_", " ").replaceFirstChar { it.uppercase() }
        }
    }
}
