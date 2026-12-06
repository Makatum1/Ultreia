package com.example.data.pdf

import android.content.Context
import android.graphics.*
import com.example.data.ai.AiSecurityManager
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
 * Resultado de la descarga de ortofoto satélite o mapa de calles para los mapas del PDF.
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
    const val ATTRIBUTION_FR_GEOPF = "© IGN France / Géoplateforme (Licence Ouverte 2.0)"
    const val ATTRIBUTION_PT_DGT = "© Direção-Geral do Território (DGT/SNIG)"
    const val ATTRIBUTION_OUTSIDE_STREET = "Mapa de calles (satélite disponible solo en España, Francia y Portugal)"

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

        val touchesPortugal = (minLon < -7.5 && minLat < 41.85 && maxLat > 36.9 && minLon < -6.3) ||
            (minLon < -8.2 && minLat < 42.05)
        if (touchesPortugal) return false

        val touchesFrance = maxLat > 42.95 && maxLon > -1.75
        if (touchesFrance) return false

        return true
    }

    fun isInsideFranceCoverage(minLat: Double, maxLat: Double, minLon: Double, maxLon: Double): Boolean {
        return minLat >= 41.3 && maxLat <= 51.2 && minLon >= -5.2 && maxLon <= 9.7 &&
            !(maxLat < 43.0 && minLon < 3.0 && minLat < 42.3)
    }

    fun isInsidePortugalCoverage(minLat: Double, maxLat: Double, minLon: Double, maxLon: Double): Boolean {
        return minLat >= 36.9 && maxLat <= 42.2 && minLon >= -9.6 && maxLon <= -6.1 && maxLon <= -6.3
    }

    /**
     * Descarga en alta resolución la imagen satélite WMS para el BoundingBox exacto en EPSG:3857:
     * - España: IGN PNOA Máxima Actualidad (WMS https://www.ign.es/wms-inspire/pnoa-ma, CC BY 4.0).
     * - Francia: IGN Géoplateforme (WMS https://data.geopf.fr/wms-r/wms, Licence Ouverte 2.0).
     * - Portugal: DGT / SNIG (WMS https://cartografia.dgterritorio.gov.pt/wms/ortos2021).
     * - Rutas transfronterizas (ES+FR o ES+PT): combina ambas capas WMS sin huecos.
     * - Fuera de España/Francia/Portugal: mapa de calles (sin usar tiles.openstreetmap.org masivamente).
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

        val maxDim = 1000
        val reqW: Int
        val reqH: Int
        if (aspect >= 1.0) {
            reqW = maxDim.coerceAtLeast(targetW.coerceAtLeast(500)).coerceAtMost(1000)
            reqH = (reqW / aspect).roundToInt().coerceIn(280, 1000)
        } else {
            reqH = maxDim.coerceAtLeast(targetH.coerceAtLeast(500)).coerceAtMost(1000)
            reqW = (reqH * aspect).roundToInt().coerceIn(280, 1000)
        }

        val bboxStr = String.format(Locale.US, "%.2f,%.2f,%.2f,%.2f", minX, minY, maxX, maxY)

        // 1. Mapa cartográfico detallado con Geoapify (ciudades, carreteras, ríos, pueblos y relieve suave) en JPEG rápido
        val geoKey = AiSecurityManager.getEmbeddedGeoapifyApiKey()
        if (!geoKey.isNullOrBlank()) {
            val geoW = reqW.coerceAtMost(960)
            val geoH = reqH.coerceAtMost(960)
            val geoCacheKey = sha256Short("geo_bright_jpg_${bboxStr}_${geoW}x${geoH}")
            memoryCache[geoCacheKey]?.let { cached ->
                if (!cached.isRecycled) return SatelliteMapResult(cached, "Geoapify © OpenMapTiles · Datos © OpenStreetMap")
            }
            val cacheDir = File(context.cacheDir, "satellite_wms")
            if (!cacheDir.exists()) cacheDir.mkdirs()
            val geoCacheFile = File(cacheDir, "$geoCacheKey.jpg")
            if (geoCacheFile.exists() && geoCacheFile.length() > 1024L) {
                val bmp = BitmapFactory.decodeFile(geoCacheFile.absolutePath)
                if (bmp != null) {
                    memoryCache[geoCacheKey] = bmp
                    return SatelliteMapResult(bmp, "Geoapify © OpenMapTiles · Datos © OpenStreetMap")
                }
            }
            val staticUrl = String.format(
                Locale.US,
                "https://maps.geoapify.com/v1/staticmap?style=osm-bright&format=jpeg&width=%d&height=%d&area=rect:%.5f,%.5f,%.5f,%.5f&apiKey=%s",
                geoW,
                geoH,
                minLon, minLat, maxLon, maxLat,
                geoKey
            )
            val staticBmp = downloadBitmapFromUrl(staticUrl)?.first
            if (staticBmp != null) {
                try {
                    geoCacheFile.outputStream().use { out ->
                        staticBmp.compress(Bitmap.CompressFormat.JPEG, 88, out)
                    }
                } catch (_: Exception) {}
                memoryCache[geoCacheKey] = staticBmp
                return SatelliteMapResult(staticBmp, "Geoapify © OpenMapTiles · Datos © OpenStreetMap")
            }
        }

        val inSpain = isInsideSpainCoverage(minLat, maxLat, minLon, maxLon)
        val touchesSpain = (minLat <= 43.9 && maxLat >= 35.8 && minLon <= 4.5 && maxLon >= -9.4) ||
            (minLat <= 29.6 && maxLat >= 27.4 && minLon <= -13.2 && maxLon >= -18.5)
        val inFrance = !inSpain && isInsideFranceCoverage(minLat, maxLat, minLon, maxLon)
        val inPortugal = !inSpain && isInsidePortugalCoverage(minLat, maxLat, minLon, maxLon)

        val ignBaseUrl = "https://www.ign.es/wms-inspire/ign-base?SERVICE=WMS&VERSION=1.3.0&REQUEST=GetMap" +
            "&LAYERS=IGNBaseTodo&STYLES=&FORMAT=image/jpeg" +
            "&CRS=EPSG:3857&BBOX=$bboxStr&WIDTH=$reqW&HEIGHT=$reqH"
        val pnoaUrl = "https://www.ign.es/wms-inspire/pnoa-ma?SERVICE=WMS&VERSION=1.3.0&REQUEST=GetMap" +
            "&LAYERS=OI.OrthoimageCoverage&STYLES=&FORMAT=image/jpeg" +
            "&CRS=EPSG:3857&BBOX=$bboxStr&WIDTH=$reqW&HEIGHT=$reqH"
        val pnoaPngUrl = "https://www.ign.es/wms-inspire/pnoa-ma?SERVICE=WMS&VERSION=1.3.0&REQUEST=GetMap" +
            "&LAYERS=OI.OrthoimageCoverage&STYLES=&FORMAT=image/png&TRANSPARENT=TRUE" +
            "&CRS=EPSG:3857&BBOX=$bboxStr&WIDTH=$reqW&HEIGHT=$reqH"
        val frUrl = "https://data.geopf.fr/wms-r/wms?SERVICE=WMS&VERSION=1.3.0&REQUEST=GetMap" +
            "&LAYERS=ORTHOIMAGERY.ORTHOPHOTOS&STYLES=&FORMAT=image/jpeg" +
            "&CRS=EPSG:3857&BBOX=$bboxStr&WIDTH=$reqW&HEIGHT=$reqH"
        val ptUrl = "https://cartografia.dgterritorio.gov.pt/wms/ortos2021?SERVICE=WMS&VERSION=1.3.0&REQUEST=GetMap" +
            "&LAYERS=Ortos2021&STYLES=&FORMAT=image/jpeg" +
            "&CRS=EPSG:3857&BBOX=$bboxStr&WIDTH=$reqW&HEIGHT=$reqH"

        // Fuera de España, Francia y Portugal si falló Geoapify
        if (!inSpain && !inFrance && !inPortugal && !touchesSpain) {
            return SatelliteMapResult(
                bitmap = null,
                attribution = ATTRIBUTION_OUTSIDE_STREET,
                errorMessage = "No se pudo descargar el mapa de calles para el tramo fuera de España, Francia y Portugal. Comprueba tu conexión e inténtalo de nuevo."
            )
        }

        val primaryTag = when {
            inSpain -> "ign_base"
            inFrance && touchesSpain -> "fr_es"
            inPortugal && touchesSpain -> "pt_es"
            inFrance -> "fr"
            inPortugal -> "pt"
            else -> "ign_base"
        }
        val attribution = when (primaryTag) {
            "ign_base" -> "© Sistema Cartográfico Nacional (scne.es) · IGN Base (CC BY 4.0)"
            "fr" -> ATTRIBUTION_FR_GEOPF
            "pt" -> ATTRIBUTION_PT_DGT
            "fr_es" -> "$ATTRIBUTION_IGN_PNOA · $ATTRIBUTION_FR_GEOPF"
            "pt_es" -> "$ATTRIBUTION_IGN_PNOA · $ATTRIBUTION_PT_DGT"
            else -> ATTRIBUTION_IGN_PNOA
        }

        val cacheKey = sha256Short("${primaryTag}_${bboxStr}_${reqW}x${reqH}")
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

        val resultBitmap: Bitmap? = when (primaryTag) {
            "ign_base" -> downloadBitmapFromUrl(ignBaseUrl)?.first ?: downloadBitmapFromUrl(pnoaUrl)?.first
            "fr" -> downloadBitmapFromUrl(frUrl)?.first
            "pt" -> downloadBitmapFromUrl(ptUrl)?.first
            "fr_es" -> compositeBorderSatellite(frUrl, pnoaPngUrl)
            "pt_es" -> compositeBorderSatellite(ptUrl, pnoaPngUrl)
            else -> downloadBitmapFromUrl(pnoaUrl)?.first
        }

        if (resultBitmap != null) {
            try {
                cacheFile.outputStream().use { out ->
                    resultBitmap.compress(Bitmap.CompressFormat.JPEG, 92, out)
                }
            } catch (_: Exception) {}
            memoryCache[cacheKey] = resultBitmap
            return SatelliteMapResult(resultBitmap, attribution)
        }

        return SatelliteMapResult(
            bitmap = null,
            attribution = attribution,
            errorMessage = "No se pudo descargar la vista satélite ($attribution). Comprueba tu conexión a Internet e inténtalo de nuevo."
        )
    }

    private fun compositeBorderSatellite(baseUrl: String, overlayPngUrl: String): Bitmap? {
        val base = downloadBitmapFromUrl(baseUrl)?.first
        val overlay = downloadBitmapFromUrl(overlayPngUrl)?.first
        if (base == null && overlay == null) return null
        if (base == null) return overlay
        if (overlay == null) return base
        val combined = base.copy(Bitmap.Config.ARGB_8888, true)
        val c = Canvas(combined)
        c.drawBitmap(overlay, 0f, 0f, null)
        overlay.recycle()
        return combined
    }

    private fun downloadBitmapFromUrl(urlString: String): Pair<Bitmap, ByteArray>? {
        repeat(2) { attempt ->
            try {
                val conn = (URL(urlString).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 5000
                    readTimeout = 8000
                    setRequestProperty("User-Agent", USER_AGENT)
                }
                if (conn.responseCode == 200) {
                    val contentType = conn.contentType?.lowercase(Locale.ROOT) ?: ""
                    if (!contentType.contains("xml") && !contentType.contains("text")) {
                        val bytes = conn.inputStream.use { it.readBytes() }
                        if (bytes.size >= 1024) {
                            val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                            if (bmp != null) return bmp to bytes
                        }
                    }
                }
            } catch (_: Exception) {
            }
            if (attempt == 0) {
                try { Thread.sleep(250) } catch (_: Exception) {}
            }
        }
        return null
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
            totalKm <= 25.0 -> 10
            totalKm <= 80.0 -> 12
            totalKm <= 250.0 -> 14
            else -> 16
        }

        occupiedRects.add(RectF(bounds.right - 38f, bounds.top, bounds.right, bounds.top + 38f))
        occupiedRects.add(RectF(bounds.left, bounds.bottom - 30f, bounds.left + 125f, bounds.bottom))
        occupiedRects.add(RectF(bounds.right - 220f, bounds.bottom - 22f, bounds.right, bounds.bottom))

        val candidates = LinkedHashMap<String, Pair<Double, Double>>()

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

        val nearTowns = TownCoordinates.findTownsNearPoints(points, maxDistKm = 20.0, maxCount = 30)
        for ((name, coord) in nearTowns) {
            candidates.putIfAbsent(name.trim(), coord)
        }

        val minPtLat = points.minOf { it.lat } - 0.35
        val maxPtLat = points.maxOf { it.lat } + 0.35
        val minPtLon = points.minOf { it.lon } - 0.45
        val maxPtLon = points.maxOf { it.lon } + 0.45
        val areaTowns = TownCoordinates.findTownsInBounds(minPtLat, maxPtLat, minPtLon, maxPtLon, maxCount = 35)
        for ((name, coord) in areaTowns) {
            candidates.putIfAbsent(name.trim(), coord)
        }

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

            pillPaint.style = Paint.Style.FILL
            pillPaint.color = Color.WHITE
            canvas.drawCircle(x, y, 3.3f, pillPaint)
            pillPaint.color = Color.rgb(30, 58, 138)
            canvas.drawCircle(x, y, 2.0f, pillPaint)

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
