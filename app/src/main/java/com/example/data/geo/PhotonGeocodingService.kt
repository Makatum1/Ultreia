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

object PhotonGeocodingService {

    private val client = OkHttpClient.Builder()
        .connectTimeout(5, TimeUnit.SECONDS)
        .readTimeout(6, TimeUnit.SECONDS)
        .build()

    fun searchPlaces(
        query: String,
        lang: String = "default",
        limit: Int = 12,
        biasLat: Double? = null,
        biasLon: Double? = null
    ): ProviderSearchResult {
        val cleanQuery = query.trim()
        if (cleanQuery.length < 2) {
            return ProviderSearchResult(emptyList(), ProviderStatus.NO_RESULTS)
        }

        return try {
            val encoded = URLEncoder.encode(cleanQuery, "UTF-8")
            val sb = StringBuilder("https://photon.komoot.io/api/?q=$encoded&limit=$limit")
            // Photon soporta oficialmente default, en, de, fr, it
            val safeLang = when (lang.take(2).lowercase()) {
                "en", "de", "fr", "it" -> lang.take(2).lowercase()
                else -> "default"
            }
            sb.append("&lang=$safeLang")
            if (biasLat != null && biasLon != null) {
                sb.append("&lat=$biasLat&lon=$biasLon")
            }

            val req = Request.Builder()
                .url(sb.toString())
                .header("User-Agent", "Ultreia/2.0 (Android)")
                .get()
                .build()

            client.newCall(req).execute().use { resp ->
                when {
                    resp.code == 429 || resp.code == 402 -> {
                        return ProviderSearchResult(emptyList(), ProviderStatus.QUOTA_EXCEEDED, "Cuota agotada en Photon")
                    }
                    resp.code >= 500 -> {
                        return ProviderSearchResult(emptyList(), ProviderStatus.SERVICE_DOWN, "Servicio Photon caído (${resp.code})")
                    }
                    !resp.isSuccessful -> {
                        return ProviderSearchResult(emptyList(), ProviderStatus.SERVICE_DOWN, "Error Photon (${resp.code})")
                    }
                }

                val body = resp.body?.string().orEmpty()
                val features = JSONObject(body).optJSONArray("features")
                    ?: return ProviderSearchResult(emptyList(), ProviderStatus.NO_RESULTS)

                val out = mutableListOf<PlaceCandidate>()
                val seen = mutableSetOf<String>()
                for (i in 0 until features.length()) {
                    val feat = features.optJSONObject(i) ?: continue
                    val props = feat.optJSONObject("properties") ?: continue
                    val geom = feat.optJSONObject("geometry") ?: continue
                    val coords = geom.optJSONArray("coordinates") ?: continue
                    if (coords.length() < 2) continue

                    val lon = coords.optDouble(0, Double.NaN)
                    val lat = coords.optDouble(1, Double.NaN)
                    if (lat.isNaN() || lon.isNaN()) continue

                    val name = props.optString("name").trim()
                    val street = props.optString("street").trim()
                    val city = props.optString("city").ifBlank {
                        props.optString("town").ifBlank {
                            props.optString("village").ifBlank {
                                props.optString("municipality").ifBlank { props.optString("county") }
                            }
                        }
                    }.trim()
                    val state = props.optString("state").trim()
                    val country = props.optString("country").trim()

                    val displayName = when {
                        name.isNotBlank() -> name
                        street.isNotBlank() -> street
                        city.isNotBlank() -> city
                        else -> continue
                    }

                    val localityParts = listOfNotNull(
                        city.takeIf { it.isNotBlank() && !it.equals(displayName, ignoreCase = true) },
                        state.takeIf { it.isNotBlank() && !it.equals(city, ignoreCase = true) && !it.equals(displayName, ignoreCase = true) },
                        country.takeIf { it.isNotBlank() && !it.equals(displayName, ignoreCase = true) }
                    )
                    val locality = localityParts.joinToString(", ")

                    val rawType = props.optString("osm_value").ifBlank { props.optString("type") }
                    val placeType = translateOsmType(rawType)

                    val dedupKey = "${displayName.lowercase()}|${locality.lowercase()}"
                    if (seen.add(dedupKey)) {
                        out.add(
                            PlaceCandidate(
                                displayName = displayName,
                                placeType = placeType,
                                locality = locality,
                                lat = lat,
                                lon = lon,
                                source = "Photon"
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
            ProviderSearchResult(emptyList(), ProviderStatus.SERVICE_DOWN, "Tiempo de espera agotado en Photon")
        } catch (e: InterruptedIOException) {
            ProviderSearchResult(emptyList(), ProviderStatus.SERVICE_DOWN, "Búsqueda cancelada o agotada")
        } catch (e: Exception) {
            ProviderSearchResult(emptyList(), ProviderStatus.SERVICE_DOWN, e.message ?: "Error en Photon")
        }
    }

    private fun translateOsmType(raw: String): String {
        return when (raw.lowercase()) {
            "city" -> "Ciudad"
            "town" -> "Pueblo"
            "village", "municipality" -> "Localidad"
            "hamlet" -> "Aldea"
            "hotel", "hostel", "guest_house", "alpine_hut", "shelter" -> "Alojamiento"
            "cathedral", "church", "chapel", "place_of_worship" -> "Templo"
            "monument", "castle", "attraction", "museum" -> "Interés"
            "train_station", "station", "bus_station" -> "Estación"
            "restaurant", "cafe", "bar" -> "Restauración"
            "yes", "" -> "Lugar"
            else -> raw.replace("_", " ").replaceFirstChar { it.uppercase() }
        }
    }
}
