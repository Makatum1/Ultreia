package com.example.data.ai

import android.content.Context
import android.location.Geocoder
import com.example.data.gpx.GpxParser
import com.example.data.model.AccommodationEntity
import com.example.data.model.GpxPoint
import com.example.data.model.StageEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.URLEncoder
import java.util.Locale
import java.util.concurrent.TimeUnit

object GroqGuideService {

    private const val GROQ_ENDPOINT = "https://api.groq.com/openai/v1/chat/completions"
    private val MODEL_CANDIDATES = listOf(
        "openai/gpt-oss-120b",
        "qwen/qwen3.8-27b",
        "openai/gpt-oss-20b"
    )

    private val client = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(90, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .build()

    private val searchClient = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(8, TimeUnit.SECONDS)
        .build()

    private const val SYSTEM_PROMPT_TEMPLATE = """Actúa como un guía experto del Camino de Santiago, con profundo conocimiento de las etapas, la cultura local y las experiencias reales de los peregrinos.

Genera la información para la siguiente etapa:

Camino: [CAMINO]

Origen: [ORIGEN]

Destino: [DESTINO]

Distancia: [KM] km

Desniveles: +[DESNIVEL_POSITIVO] m / -[DESNIVEL_NEGATIVO] m

INSTRUCCIÓN DE BÚSQUEDA:
Utiliza la herramienta de búsqueda web y consulta prioritariamente foros de peregrinos y bases de datos especializadas del Camino de Santiago, como Gronze, el foro de Eroski Consumer, el foro internacional del Camino (Ivar Rekve) y la comunidad de Reddit r/CaminoDeSantiago.
Asegúrate de ceñirte estrictamente al trazado y variantes del camino indicado ([CAMINO]), evitando mezclar información de otros Caminos que pasen por las mismas localidades.
[BLOQUE_UBICACION]
[BLOQUE_ALOJAMIENTOS]
IMPORTANTE: Si observas que los datos de distancia o desniveles son 0 o faltan, busca la etapa [ORIGEN] - [DESTINO] del [CAMINO] (o entre las localidades identificadas del Camino de Santiago) en Wikiloc u otras plataformas para obtener los datos reales y utilizarlos como referencia en tu redacción. Busca experiencias reales, consejos actualizados y recomendaciones de otros peregrinos.

REDACTA UN TEXTO ESTRUCTURADO CON LOS SIGUIENTES APARTADOS:

PUNTOS DE INTERÉS Y RECOMENDACIONES
Monumentos, iglesias, pueblos con encanto y lugares que no se deban perder en el recorrido. Incluye recomendaciones basadas en experiencias reales de peregrinos (costumbres locales, sellar la credencial, mejores horas para salir, advertencias sobre el terreno, etc.).

CONSEJOS DE ÚLTIMA HORA
Cualquier advertencia sobre el terreno, cambios recientes, desvíos, fuentes o recomendaciones que los peregrinos estén comentando en los foros y que sean relevantes para esta etapa.

FORMATO DE SALIDA:
Redacta el texto como una guía profesional para un peregrino, en tono cercano y útil, no como un simple listado. Mantén una extensión normal y equilibrada (aproximadamente entre 200 y 350 palabras en total): ni demasiado extensa ni demasiado corta, incluyendo únicamente la información práctica y necesaria. El resultado se insertará en un cuadro de texto editable por el usuario."""

    @Suppress("DEPRECATION")
    private fun buildGpxLocationBlock(stage: StageEntity, context: Context?): String {
        val points: List<GpxPoint> = GpxParser.deserializePoints(stage.gpxTrackJson)
        if (points.isEmpty()) {
            return "IDENTIFICACIÓN DE LOCALIDADES (sin GPX): Esta etapa no tiene track GPX. Ten en cuenta que los nombres de \"[ORIGEN]\" y \"[DESTINO]\" pueden proceder de una ubicación aproximada, abreviada o escrita de forma imprecisa. Entiende siempre que se trata de una etapa del Camino de Santiago y busca primero cuál es la localidad, aldea o municipio exacto del Camino de Santiago al que corresponden ese origen y destino antes de redactar la guía."
        }

        val indices = listOf(0.0, 0.25, 0.5, 0.75, 1.0)
            .map { frac -> ((points.size - 1) * frac).toInt().coerceIn(0, points.lastIndex) }
            .distinct()

        val geocoder = if (context != null && Geocoder.isPresent()) {
            try { Geocoder(context, Locale("es", "ES")) } catch (_: Exception) { null }
        } else null

        val waypointsDesc = indices.mapIndexed { idx, ptIdx ->
            val pt = points[ptIdx]
            val tag = when (idx) {
                0 -> "Salida"
                indices.lastIndex -> "Llegada"
                else -> "Paso ${idx}"
            }
            val coords = String.format(Locale.US, "%.4f, %.4f", pt.lat, pt.lon)
            val locality = if (geocoder != null) {
                try {
                    val addr = geocoder.getFromLocation(pt.lat, pt.lon, 1)?.firstOrNull()
                    listOfNotNull(addr?.locality, addr?.subAdminArea, addr?.adminArea)
                        .distinct()
                        .joinToString(", ")
                } catch (_: Exception) {
                    ""
                }
            } else ""
            if (locality.isNotBlank()) "$tag: $locality ($coords)" else "$tag: ($coords)"
        }

        return "TRAZADO GPX EXACTO: Esta etapa dispone de un track GPX real con las ubicaciones exactas por donde pasa la ruta (${waypointsDesc.joinToString(" | ")}). Usa estas ubicaciones reales del recorrido para identificar con precisión el tramo, los pueblos intermedios, los puntos de interés y los consejos exactos de esta etapa."
    }

    private fun buildAccommodationsBlock(accommodations: List<AccommodationEntity>): String {
        val valid = accommodations.filter { it.name.isNotBlank() }
        if (valid.isEmpty()) {
            return "ALOJAMIENTOS: NO incluyas recomendaciones ni listados de albergues, hoteles o alojamientos genéricos. Menciona únicamente algún lugar concreto si es imprescindible por algo relevante para la ruta (como sellar la credencial, punto histórico o servicio esencial)."
        }
        val listDesc = valid.joinToString("; ") { acc ->
            if (acc.address.isNotBlank()) "${acc.name} (${acc.address})" else acc.name
        }
        return "ALOJAMIENTOS DE LA ETAPA: El peregrino ha agregado únicamente estos alojamientos: $listDesc. NO recomiendes ni menciones otros albergues, hoteles ni alojamientos alternativos; si mencionas alojamiento, cíñete exclusivamente al agregado por el usuario, salvo referencia puntual a otro lugar solo si es relevante por sellos, credencial o motivo histórico."
    }

    suspend fun generateStageGuide(
        stage: StageEntity,
        caminoTitle: String = "",
        accommodations: List<AccommodationEntity> = emptyList(),
        context: Context? = null
    ): Result<String> = withContext(Dispatchers.IO) {
        val apiKey = if (context != null) AiSecurityManager.getGroqApiKey(context).orEmpty() else ""
        if (apiKey.isBlank()) {
            return@withContext Result.failure(
                IllegalStateException("Configura tu clave API de Groq en Ajustes para usar esta función.")
            )
        }

        val caminoName = caminoTitle.trim().ifBlank { "Camino de Santiago" }
        val origin = stage.origin.ifBlank { "Origen sin especificar" }
        val destination = stage.destination.ifBlank { "Destino sin especificar" }
        val kmStr = if (stage.distanceKm > 0.0) String.format(Locale.US, "%.1f", stage.distanceKm) else "0"
        val locationBlock = buildGpxLocationBlock(stage, context)
        val accommodationsBlock = buildAccommodationsBlock(accommodations)

        val systemPrompt = SYSTEM_PROMPT_TEMPLATE
            .replace("[BLOQUE_UBICACION]", locationBlock)
            .replace("[BLOQUE_ALOJAMIENTOS]", accommodationsBlock)
            .replace("[CAMINO]", caminoName)
            .replace("[ORIGEN]", origin)
            .replace("[DESTINO]", destination)
            .replace("[KM]", kmStr)
            .replace("[DESNIVEL_POSITIVO]", stage.elevationGainM.toString())
            .replace("[DESNIVEL_NEGATIVO]", stage.elevationLossM.toString())

        val webContext = fetchWebSearchContext(caminoName, origin, destination)
        val userPrompt = buildString {
            append("Genera la guía completa de la etapa de $origin a $destination del $caminoName siguiendo las instrucciones.")
            if (webContext.isNotBlank()) {
                append("\n\nResultados de búsqueda web en tiempo real para apoyar tu redacción:\n")
                append(webContext)
            }
        }

        val messagesArray = JSONArray().apply {
            put(JSONObject().apply {
                put("role", "system")
                put("content", systemPrompt)
            })
            put(JSONObject().apply {
                put("role", "user")
                put("content", userPrompt)
            })
        }

        var lastFailure: Result<String>? = null
        for (model in MODEL_CANDIDATES) {
            val attempt = callGroqModel(apiKey, model, messagesArray)
            if (attempt.isSuccess) return@withContext attempt
            lastFailure = attempt
            if (attempt.exceptionOrNull()?.message == "API Key de Groq inválida") {
                return@withContext attempt
            }
        }
        lastFailure ?: Result.failure(IllegalStateException("No se pudo obtener respuesta de Groq"))
    }

    private fun fetchWebSearchContext(caminoName: String, origin: String, destination: String): String {
        return try {
            val query = URLEncoder.encode("$caminoName $origin $destination Gronze Wikiloc", "UTF-8")
            val req = Request.Builder()
                .url("https://html.duckduckgo.com/html/?q=$query")
                .header("User-Agent", "Mozilla/5.0 (Android; Mobile)")
                .get()
                .build()
            searchClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return ""
                val html = resp.body?.string().orEmpty()
                val snippetRegex = Regex("class=\"result__snippet\"[^>]*>(.*?)</a>", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
                val tagRegex = Regex("<[^>]+>")
                val snippets = snippetRegex.findAll(html)
                    .map { match ->
                        match.groupValues[1]
                            .replace(tagRegex, " ")
                            .replace("&amp;", "&")
                            .replace("&quot;", "\"")
                            .replace("&#39;", "'")
                            .replace(Regex("\\s+"), " ")
                            .trim()
                    }
                    .filter { it.length > 20 }
                    .take(5)
                    .toList()
                snippets.joinToString("\n- ", prefix = if (snippets.isNotEmpty()) "- " else "")
            }
        } catch (_: Exception) {
            ""
        }
    }

    private fun callGroqModel(apiKey: String, model: String, messagesArray: JSONArray): Result<String> {
        val payload = JSONObject().apply {
            put("model", model)
            put("messages", messagesArray)
            put("temperature", 0.5)
            if (model.startsWith("openai/gpt-oss")) {
                put("reasoning_effort", "low")
            }
        }.toString()

        val request = Request.Builder()
            .url(GROQ_ENDPOINT)
            .header("Authorization", "Bearer $apiKey")
            .header("Content-Type", "application/json")
            .post(payload.toRequestBody("application/json; charset=utf-8".toMediaType()))
            .build()

        return try {
            client.newCall(request).execute().use { response ->
                val bodyStr = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    val errDetail = try {
                        JSONObject(bodyStr).optJSONObject("error")?.optString("message")
                    } catch (_: Exception) {
                        null
                    }
                    val msg = when (response.code) {
                        401 -> "API Key de Groq inválida"
                        429 -> "Se ha agotado el límite de uso del servicio de IA. Inténtalo más tarde."
                        else -> errDetail?.takeIf { it.isNotBlank() } ?: "Error HTTP ${response.code}"
                    }
                    return Result.failure(IllegalStateException(msg))
                }

                val json = JSONObject(bodyStr)
                val choices = json.optJSONArray("choices")
                val content = choices?.optJSONObject(0)
                    ?.optJSONObject("message")
                    ?.optString("content")
                    ?.trim()

                if (content.isNullOrBlank()) {
                    return Result.failure(IllegalStateException("La IA devolvió una respuesta vacía"))
                }
                Result.success(content)
            }
        } catch (e: IOException) {
            Result.failure(IllegalStateException(e.localizedMessage ?: "Error de conexión con Groq"))
        } catch (e: Exception) {
            Result.failure(IllegalStateException(e.localizedMessage ?: "Error al consultar Groq"))
        }
    }
}
