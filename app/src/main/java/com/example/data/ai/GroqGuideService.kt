package com.example.data.ai

import com.example.BuildConfig
import com.example.data.model.StageEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale
import java.util.concurrent.TimeUnit

object GroqGuideService {

    private const val GROQ_ENDPOINT = "https://api.groq.com/openai/v1/chat/completions"
    private const val GROQ_MODEL = "groq/compound"

    private val client = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(90, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .build()

    private const val SYSTEM_PROMPT_TEMPLATE = """Actúa como un guía experto del Camino de Santiago, con profundo conocimiento de las etapas, la cultura local y las experiencias reales de los peregrinos.

Genera la información para la siguiente etapa:

Origen: [ORIGEN]

Destino: [DESTINO]

Distancia: [KM] km

Desniveles: +[DESNIVEL_POSITIVO] m / -[DESNIVEL_NEGATIVO] m

INSTRUCCIÓN DE BÚSQUEDA:
Utiliza la herramienta de búsqueda web y consulta prioritariamente foros de peregrinos y bases de datos especializadas del Camino de Santiago, como Gronze, el foro de Eroski Consumer, el foro internacional del Camino (Ivar Rekve) y la comunidad de Reddit r/CaminoDeSantiago.
IDENTIFICACIÓN DE LOCALIDADES: Ten en cuenta que los nombres de "[ORIGEN]" y "[DESTINO]" pueden proceder de una ubicación aproximada, abreviada o escrita de forma imprecisa. Entiende siempre que se trata de una etapa del Camino de Santiago y busca primero cuál es la localidad, aldea o municipio exacto del Camino de Santiago al que corresponden ese origen y destino antes de redactar la guía.
IMPORTANTE: Si observas que los datos de distancia o desniveles son 0 o faltan, busca la etapa [ORIGEN] - [DESTINO] (o entre las localidades identificadas del Camino de Santiago) en Wikiloc u otras plataformas para obtener los datos reales y utilizarlos como referencia en tu redacción. Busca experiencias reales, consejos actualizados y recomendaciones de otros peregrinos.

REDACTA UN TEXTO ESTRUCTURADO CON LOS SIGUIENTES APARTADOS:

PUNTOS DE INTERÉS Y RECOMENDACIONES
Monumentos, iglesias, pueblos con encanto y lugares que no se deban perder en el recorrido. Incluye recomendaciones basadas en experiencias reales de peregrinos (costumbres locales, sellar la credencial, mejores horas para salir, advertencias sobre el terreno, etc.).

CONSEJOS DE ÚLTIMA HORA
Cualquier advertencia sobre el terreno, alojamientos, cambios recientes o recomendaciones que los peregrinos estén comentando en los foros y que sean relevantes para esta etapa.

FORMATO DE SALIDA:
Redacta el texto como una guía profesional para un peregrino, en tono cercano y útil, no como un simple listado. El resultado se insertará en un cuadro de texto editable por el usuario."""

    suspend fun generateStageGuide(stage: StageEntity): Result<String> = withContext(Dispatchers.IO) {
        val apiKey = BuildConfig.GROQ_API_KEY.trim()
        if (apiKey.isBlank()) {
            return@withContext Result.failure(
                IllegalStateException("Falta configurar GROQ_API_KEY en local.properties")
            )
        }

        val origin = stage.origin.ifBlank { "Origen sin especificar" }
        val destination = stage.destination.ifBlank { "Destino sin especificar" }
        val kmStr = if (stage.distanceKm > 0.0) String.format(Locale.US, "%.1f", stage.distanceKm) else "0"

        val systemPrompt = SYSTEM_PROMPT_TEMPLATE
            .replace("[ORIGEN]", origin)
            .replace("[DESTINO]", destination)
            .replace("[KM]", kmStr)
            .replace("[DESNIVEL_POSITIVO]", stage.elevationGainM.toString())
            .replace("[DESNIVEL_NEGATIVO]", stage.elevationLossM.toString())

        val userPrompt = "Genera la guía completa de la etapa de $origin a $destination siguiendo las instrucciones."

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

        val payload = JSONObject().apply {
            put("model", GROQ_MODEL)
            put("messages", messagesArray)
            put("temperature", 0.5)
        }.toString()

        val request = Request.Builder()
            .url(GROQ_ENDPOINT)
            .header("Authorization", "Bearer $apiKey")
            .header("Content-Type", "application/json")
            .post(payload.toRequestBody("application/json; charset=utf-8".toMediaType()))
            .build()

        try {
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
                        429 -> "Límite de peticiones de Groq alcanzado, inténtalo más tarde"
                        else -> errDetail?.takeIf { it.isNotBlank() } ?: "Error HTTP ${response.code}"
                    }
                    return@withContext Result.failure(IllegalStateException(msg))
                }

                val json = JSONObject(bodyStr)
                val choices = json.optJSONArray("choices")
                val content = choices?.optJSONObject(0)
                    ?.optJSONObject("message")
                    ?.optString("content")
                    ?.trim()

                if (content.isNullOrBlank()) {
                    return@withContext Result.failure(IllegalStateException("La IA devolvió una respuesta vacía"))
                }
                Result.success(content)
            }
        } catch (e: Exception) {
            Result.failure(IllegalStateException(e.localizedMessage ?: "Error de conexión con Groq"))
        }
    }
}
