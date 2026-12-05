package com.example.data.pdf

import android.content.Context
import android.graphics.*
import com.example.data.model.GpxPoint
import com.example.data.model.StageEntity
import com.example.ui.screens.TownCoordinates
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.*

/**
 * Resultado de la descarga de ortofoto satélite para los mapas del PDF.
 * Si `bitmap` es null, `errorMessage` explica el motivo para avisar al usuario sin generar mapas en blanco.
 */
data class SatelliteMapResult(
    val bitmap: Bitmap?,
    val attribution: String,
    val errorMessage: String? = null
)

class PdfSatelliteUnavailableException(message: String) : IllegalStateException(message)

object PdfSatelliteMapHelper {

    private const val EARTH_HALF_CIRCUMFERENCE = 20037508.342789244
    private const val USER_AGENT = "Ultreia/2.0 (Android)"
    private const val SEGMENT_GAP_THRESHOLD_METERS = 1500.0

    const val ATTRIBUTION_IGN_PNOA = "© Sistema Cartográfico Nacional (scne.es) · IGN PNOA (CC BY 4.0)"
    const val ATTRIBUTION_SENTINEL2 = "Sentinel-2 cloudless by EOX IT Services GmbH (CC BY 4.0)"
    const val ATTRIBUTION_OSM = "© OpenStreetMap contributors (ODbL)"

    private val memoryCache = ConcurrentHashMap<String, Bitmap>()

    fun clearMemoryCache() {
        memoryCache.values.forEach { bmp ->
            if (!bmp.isRecycled) {
                try { bmp.recycle() } catch (_: Exception) {}
            }
        }
        memoryCache.clear()
    }

    fun lonToMercatorX(lon: Double): Double {
        return lon.coerceIn(-180.0, 180.0) * EARTH_HALF_CIRCUMFERENCE / 180.0
    }

    fun latToMercatorYMeters(lat: Double): Double {
        val clamped = lat.coerceIn(-85.05112878, 85.05112878)
        val rad = Math.toRadians(clamped)
        return ln(tan(Math.PI / 4.0 + rad / 2.0)) * EARTH_HALF_CIRCUMFERENCE / Math.PI
    }

    fun isInsideSpainCoverage(minLat: Double, maxLat: Double, minLon: Double, maxLon: Double): Boolean {
        val canaryIslands = minLat >= 27.4 && maxLat <= 29.6 && minLon >= -18.5 && maxLon <= -13.2
        if (canaryIslands) return true

        val inPeninsulaBox = minLat >= 35.8 && maxLat <= 43.9 && minLon >= -9.4 && maxLon <= 4.5
        if (!inPeninsulaBox) return false

        // Excluir Portugal (Porto, Coimbra, Lisboa, Algarve) para usar Sentinel-2 global allí
        val touchesPortugal = (minLon < -7.5 && minLat < 41.85 && maxLat > 36.9 && minLon < -6.3) ||
            (minLon < -8.2 && minLat < 42.05)
        if (touchesPortugal) return false

        // Excluir sur de Francia (ej. Saint-Jean-Pied-de-Port en 43.16, -1.23)
        val touchesFrance = maxLat > 42.95 && maxLon > -1.75
        if (touchesFrance) return false

        return true
    }

    /**
     * Descarga en alta resolución la imagen satélite WMS para el BoundingBox exacto en EPSG:3857.
     * - En España: IGN PNOA Máxima Actualidad (WMS https://www.ign.es/wms-inspire/pnoa-ma, CC BY 4.0).
     * - Fuera de España: Sentinel-2 Cloudless 2024 (EOX WMS, CC BY 4.0).
     * Si no hay conexión o falla el servicio, devuelve bitmap = null y un mensaje de error claro.
     */
    fun fetchHighResSatelliteBitmap(
        context: Context,
        minLat: Double,
        maxLat: Double,
        minLon: Double,
        maxLon: Double,
        targetW: Int,
        targetH: Int
    ): SatelliteMapResult {
        val minX = lonToMercatorX(minLon)
        val maxX = lonToMercatorX(maxLon)
        val minY = latToMercatorYMeters(minLat)
        val maxY = latToMercatorYMeters(maxLat)

        val spanX = (maxX - minX).coerceAtLeast(100.0)
        val spanY = (maxY - minY).coerceAtLeast(100.0)
        val aspect = spanX / spanY

        val maxDim = 1500
        val reqW: Int
        val reqH: Int
        if (aspect >= 1.0) {
            reqW = maxDim.coerceAtLeast(targetW.coerceAtLeast(600)).coerceAtMost(1600)
            reqH = (reqW / aspect).roundToInt().coerceIn(300, 1600)
        } else {
            reqH = maxDim.coerceAtLeast(targetH.coerceAtLeast(600)).coerceAtMost(1600)
            reqW = (reqH * aspect).roundToInt().coerceIn(300, 1600)
        }

        val inSpain = isInsideSpainCoverage(minLat, maxLat, minLon, maxLon)
        val attribution = if (inSpain) ATTRIBUTION_IGN_PNOA else ATTRIBUTION_SENTINEL2

        val bboxStr = String.format(
            Locale.US,
            "%.2f,%.2f,%.2f,%.2f",
            minX, minY, maxX, maxY
        )

        val primaryUrl = if (inSpain) {
            "https://www.ign.es/wms-inspire/pnoa-ma?SERVICE=WMS&VERSION=1.3.0&REQUEST=GetMap" +
                "&LAYERS=OI.OrthoimageCoverage&STYLES=&FORMAT=image/jpeg" +
                "&CRS=EPSG:3857&BBOX=$bboxStr&WIDTH=$reqW&HEIGHT=$reqH"
        } else {
            "https://tiles.maps.eox.at/wms?SERVICE=WMS&VERSION=1.1.1&REQUEST=GetMap" +
                "&LAYERS=s2cloudless-2024_3857&STYLES=&FORMAT=image/jpeg" +
                "&SRS=EPSG:3857&BBOX=$bboxStr&WIDTH=$reqW&HEIGHT=$reqH"
        }

        val cacheKey = sha256Short("${if (inSpain) "pnoa" else "eox"}_${bboxStr}_${reqW}x${reqH}")
        memoryCache[cacheKey]?.let { cached ->
            if (!cached.isRecycled) return SatelliteMapResult(cached, attribution)
        }

        val cacheDir = File(context.cacheDir, "satellite_wms")
        if (!cacheDir.exists()) cacheDir.mkdirs()
        val cacheFile = File(cacheDir, "$cacheKey.jpg")
        if (cacheFile.exists() && cacheFile.length() > 1024L) {
            val bmp = BitmapFactory.decodeFile(cacheFile.absolutePath)
            if (bmp != null) {
                memoryCache[cacheKey] = bmp
                return SatelliteMapResult(bmp, attribution)
            }
        }

        val downloaded = downloadBitmapFromUrl(primaryUrl)
        if (downloaded != null) {
            val (bmp, bytes) = downloaded
            try { cacheFile.writeBytes(bytes) } catch (_: Exception) {}
            memoryCache[cacheKey] = bmp
            return SatelliteMapResult(bmp, attribution)
        }

        // Si en España falló PNOA temporalmente, intentar Sentinel-2 WMS antes de rendirse?
        // No mezclamos silenciosamente si el servicio falla: avisamos claramente para no entregar mapa en blanco.
        val serviceName = if (inSpain) "IGN PNOA" else "Sentinel-2 (EOX)"
        return SatelliteMapResult(
            bitmap = null,
            attribution = attribution,
            errorMessage = "No se pudo descargar la vista satélite ($serviceName). Comprueba tu conexión a Internet e inténtalo de nuevo."
        )
    }

    private fun downloadBitmapFromUrl(urlString: String): Pair<Bitmap, ByteArray>? {
        return try {
            val conn = (URL(urlString).openConnection() as HttpURLConnection).apply {
                connectTimeout = 8000
                readTimeout = 15000
                setRequestProperty("User-Agent", USER_AGENT)
            }
            if (conn.responseCode == 200) {
                val contentType = conn.contentType?.lowercase(Locale.ROOT) ?: ""
                if (contentType.contains("xml") || contentType.contains("text")) {
                    return null
                }
                val bytes = conn.inputStream.use { it.readBytes() }
                if (bytes.size < 1024) return null
                val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return null
                bmp to bytes
            } else {
                null
            }
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Construye un Path respetando saltos entre segmentos separados (> 1,5 km entre puntos consecutivos)
     * para nunca unir en línea recta tramos desconectados del GPX.
     */
    fun buildSegmentedTrackPath(
        points: List<GpxPoint>,
        projectX: (Double) -> Float,
        projectY: (Double) -> Float
    ): Path {
        val path = Path()
        if (points.isEmpty()) return path
        for (i in points.indices) {
            val curr = points[i]
            val x = projectX(curr.lon)
            val y = projectY(curr.lat)
            if (i == 0) {
                path.moveTo(x, y)
            } else {
                val prev = points[i - 1]
                val dist = haversineMeters(prev.lat, prev.lon, curr.lat, curr.lon)
                if (dist > SEGMENT_GAP_THRESHOLD_METERS) {
                    path.moveTo(x, y)
                } else {
                    path.lineTo(x, y)
                }
            }
        }
        return path
    }

    fun haversineMeters(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val r = 6371000.0
        val dLat = Math.toRadians(lat2 - lat1)
        val dLon = Math.toRadians(lon2 - lon1)
        val a = sin(dLat / 2).pow(2.0) +
            cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) * sin(dLon / 2).pow(2.0)
        return 2 * r * asin(min(1.0, sqrt(a)))
    }

    /**
     * Selecciona y dibuja entre 5 y 8 nombres de localidades relevantes (según longitud de ruta),
     * con contraste legible sobre satélite y detección de colisiones para evitar solapamientos.
     */
    fun drawNonOverlappingSatelliteTownLabels(
        canvas: Canvas,
        bounds: RectF,
        points: List<GpxPoint>,
        stages: List<StageEntity>,
        totalKm: Double,
        occupiedRects: MutableList<RectF>,
        projectX: (Double) -> Float,
        projectY: (Double) -> Float
    ) {
        if (points.isEmpty()) return

        val targetLabels = when {
            totalKm <= 25.0 -> 5
            totalKm <= 80.0 -> 6
            totalKm <= 250.0 -> 7
            else -> 8
        }

        // Reservar zonas de brújula (arriba derecha), escala (abajo izquierda) y créditos (abajo derecha)
        occupiedRects.add(RectF(bounds.right - 38f, bounds.top, bounds.right, bounds.top + 38f))
        occupiedRects.add(RectF(bounds.left, bounds.bottom - 30f, bounds.left + 125f, bounds.bottom))
        occupiedRects.add(RectF(bounds.right - 220f, bounds.bottom - 22f, bounds.right, bounds.bottom))

        val candidates = LinkedHashMap<String, Pair<Double, Double>>()

        // 1. Pueblos de etapas intermedias (prioritarios)
        for (stg in stages) {
            if (stg.origin.isNotBlank()) {
                val c = TownCoordinates.findCoordinates(stg.origin)
                if (c != null) candidates.putIfAbsent(stg.origin.trim(), c)
            }
            if (stg.destination.isNotBlank()) {
                val c = TownCoordinates.findCoordinates(stg.destination)
                if (c != null) candidates.putIfAbsent(stg.destination.trim(), c)
            }
        }

        // 2. Pueblos cercanos al track GPX desde el diccionario local
        val nearTowns = TownCoordinates.findTownsNearPoints(points, maxDistKm = 6.0, maxCount = 20)
        for ((name, coord) in nearTowns) {
            candidates.putIfAbsent(name.trim(), coord)
        }

        // Filtrar dentro del área visible con margen
        val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = 7.2f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        val pillPaint = Paint(Paint.ANTI_ALIAS_FLAG)

        val visibleCandidates = candidates.entries.filter { (_, coord) ->
            val x = projectX(coord.second)
            val y = projectY(coord.first)
            x in (bounds.left + 18f)..(bounds.right - 18f) &&
                y in (bounds.top + 18f)..(bounds.bottom - 18f)
        }

        // Elegir muestra distribuida si hay más candidatos que targetLabels
        val ordered = if (visibleCandidates.size <= targetLabels) {
            visibleCandidates
        } else {
            val step = (visibleCandidates.size - 1).toDouble() / (targetLabels - 1).coerceAtLeast(1)
            (0 until targetLabels).map { idx ->
                visibleCandidates[(idx * step).roundToInt().coerceIn(0, visibleCandidates.lastIndex)]
            }.distinctBy { it.key }
        }

        var placed = 0
        for ((name, coord) in ordered) {
            if (placed >= targetLabels) break
            val x = projectX(coord.second)
            val y = projectY(coord.first)
            val cleanName = if (name.length > 20) name.take(18) + "…" else name
            val tw = textPaint.measureText(cleanName)
            val pillW = tw + 10f
            val pillH = 12.5f

            // Probar 4 posiciones alrededor del punto para evitar solapamientos
            val offsets = listOf(
                RectF(x + 6f, y - pillH / 2f, x + 6f + pillW, y + pillH / 2f),
                RectF(x - pillW - 6f, y - pillH / 2f, x - 6f, y + pillH / 2f),
                RectF(x - pillW / 2f, y - pillH - 6f, x + pillW / 2f, y - 6f),
                RectF(x - pillW / 2f, y + 6f, x + pillW / 2f, y + 6f + pillH)
            )

            val chosenRect = offsets.firstOrNull { candidate ->
                candidate.left >= bounds.left + 4f &&
                    candidate.right <= bounds.right - 4f &&
                    candidate.top >= bounds.top + 4f &&
                    candidate.bottom <= bounds.bottom - 4f &&
                    occupiedRects.none { RectF.intersects(it, candidate) }
            } ?: continue

            occupiedRects.add(RectF(chosenRect.left - 2f, chosenRect.top - 2f, chosenRect.right + 2f, chosenRect.bottom + 2f))

            // Punto de localidad sobre satélite
            pillPaint.style = Paint.Style.FILL
            pillPaint.color = Color.WHITE
            canvas.drawCircle(x, y, 3.3f, pillPaint)
            pillPaint.color = Color.rgb(30, 58, 138)
            canvas.drawCircle(x, y, 2.0f, pillPaint)

            // Pastilla oscura con borde blanco para máxima legibilidad sobre satélite
            pillPaint.color = Color.argb(225, 15, 23, 42)
            canvas.drawRoundRect(chosenRect, 3f, 3f, pillPaint)

            pillPaint.style = Paint.Style.STROKE
            pillPaint.strokeWidth = 0.7f
            pillPaint.color = Color.argb(200, 255, 255, 255)
            canvas.drawRoundRect(chosenRect, 3f, 3f, pillPaint)

            textPaint.color = Color.WHITE
            canvas.drawText(cleanName, chosenRect.left + 5f, chosenRect.bottom - 3.3f, textPaint)
            placed++
        }
    }

    private fun sha256Short(input: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(input.toByteArray())
        return digest.take(12).joinToString("") { "%02x".format(it) }
    }
}
