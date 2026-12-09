package com.example.ui.screens

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.location.Location
import android.location.LocationManager
import android.widget.Toast
import org.osmdroid.config.Configuration
import org.osmdroid.events.MapEventsReceiver
import org.osmdroid.tileprovider.tilesource.ITileSource
import org.osmdroid.tileprovider.tilesource.OnlineTileSourceBase
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.BoundingBox
import org.osmdroid.util.GeoPoint
import org.osmdroid.util.MapTileIndex
import org.osmdroid.views.CustomZoomButtonsController
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.MapEventsOverlay
import org.osmdroid.views.overlay.Marker
import org.osmdroid.views.overlay.Polyline
import org.osmdroid.views.overlay.mylocation.GpsMyLocationProvider
import org.osmdroid.views.overlay.mylocation.MyLocationNewOverlay
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.DirectionsWalk
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import coil.compose.AsyncImage
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.ui.CaminoViewModel
import com.example.R
import com.example.data.ai.AiSecurityManager
import com.example.data.gpx.GpxParser
import com.example.data.model.CaminoEntity
import com.example.data.model.GpxPoint
import com.example.data.model.StageEntity
import com.example.data.pdf.PdfExporter
import com.example.ui.settings.LanguageMode
import com.example.ui.theme.*
import kotlinx.coroutines.launch
import java.util.Locale

val STAGE_COLORS = listOf(
    "#2563EB", // Azul vibrante
    "#16A34A", // Verde esmeralda
    "#DC2626", // Rojo
    "#D97706", // Ámbar / Naranja
    "#9333EA", // Púrpura
    "#0891B2", // Cian
    "#EA580C", // Naranja Vivo
    "#4F46E5", // Índigo
    "#059669", // Verde bosque
    "#C026D3", // Fucsia
    "#0284C7", // Azul Cielo
    "#CA8A04"  // Mostaza
)

fun getStageColor(dayNumber: Int): String {
    val idx = (dayNumber - 1).coerceAtLeast(0) % STAGE_COLORS.size
    return STAGE_COLORS[idx]
}

fun getStageComposeColor(dayNumber: Int): Color {
    val hex = getStageColor(dayNumber)
    return try {
        Color(android.graphics.Color.parseColor(hex))
    } catch (_: Exception) {
        CaminoBlue
    }
}

/**
 * Modos de visualización del mapa: Este Camino activo o Red Total de todos los caminos
 */
enum class MapScopeMode {
    CURRENT_CAMINO, // "Este Camino"
    TOTAL           // "Total"
}

/**
 * Paleta de colores predefinida de alta visibilidad para distinguir cada Camino en la vista Total
 */
val CAMINO_PALETTE_HEX = listOf(
    "#2563EB", // Azul Real
    "#DC2626", // Rojo Carmín
    "#16A34A", // Verde Esmeralda
    "#D97706", // Ámbar / Naranja dorado
    "#9333EA", // Púrpura Intenso
    "#0891B2", // Cian / Turquesa
    "#EA580C", // Naranja Vivo
    "#4F46E5", // Índigo Profundo
    "#059669", // Verde Jade
    "#DB2777", // Rosa Fucsia
    "#0284C7", // Azul Océano
    "#CA8A04", // Mostaza
    "#7C3AED", // Violeta
    "#B45309"  // Marrón Cobrizo
)

fun getCaminoColorHex(caminoId: Long, index: Int = -1): String {
    val idx = if (index >= 0) {
        index % CAMINO_PALETTE_HEX.size
    } else {
        kotlin.math.abs(caminoId.hashCode()) % CAMINO_PALETTE_HEX.size
    }
    return CAMINO_PALETTE_HEX[idx]
}

/**
 * Convierte una fecha de inicio (ej. "15/05/2026" o "2026-05-15") en un entero yyyyMMdd
 * para ordenar cronológicamente del más antiguo al más reciente.
 */
fun parseStartDateSortable(dateStr: String): Long {
    val clean = dateStr.trim()
    if (clean.isEmpty()) return Long.MAX_VALUE
    val parts = clean.split("/", "-", ".").mapNotNull { it.trim().toLongOrNull() }
    if (parts.size == 3) {
        val (y, m, d) = if (parts[0] > 1000) {
            Triple(parts[0], parts[1], parts[2]) // yyyy-MM-dd
        } else {
            Triple(parts[2], parts[1], parts[0]) // dd/MM/yyyy
        }
        if (y in 1900..2100 && m in 1..12 && d in 1..31) {
            return y * 10000L + m * 100L + d
        }
    }
    return Long.MAX_VALUE
}

/**
 * Coordenadas de referencia para poblaciones del Camino de Santiago y principales ciudades
 */

/**
 * Generador de marcadores personalizados (chinchetas con color y número de etapa)
 */
fun createStageMarkerDrawable(
    context: Context,
    number: Int,
    colorHex: String,
    isDestination: Boolean = false
): Drawable {
    val density = context.resources.displayMetrics.density
    val sizeDp = if (isDestination) 24 else 30
    val sizePx = (sizeDp * density).toInt().coerceAtLeast(1)
    val bitmap = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)

    val colorInt = try {
        android.graphics.Color.parseColor(colorHex)
    } catch (_: Exception) {
        android.graphics.Color.BLUE
    }

    val paint = Paint(Paint.ANTI_ALIAS_FLAG)

    if (isDestination) {
        // Marcador de meta: cuadrícula ajedrezada de llegada con borde blanco y aro del color de la etapa
        val center = sizePx / 2f
        val outerRadius = sizePx / 2f
        val ringStroke = 2.5f * density
        val innerRadius = (outerRadius - ringStroke - (1.2f * density)).coerceAtLeast(1f)

        paint.color = android.graphics.Color.WHITE
        paint.style = Paint.Style.FILL
        canvas.drawCircle(center, center, outerRadius, paint)

        val clipPath = android.graphics.Path().apply {
            addCircle(center, center, innerRadius, android.graphics.Path.Direction.CW)
        }
        canvas.save()
        canvas.clipPath(clipPath)

        val gridCount = 4
        val gridLeft = center - innerRadius
        val gridTop = center - innerRadius
        val cellSize = (innerRadius * 2f) / gridCount
        paint.style = Paint.Style.FILL
        for (row in 0 until gridCount) {
            for (col in 0 until gridCount) {
                paint.color = if ((row + col) % 2 == 0) {
                    android.graphics.Color.BLACK
                } else {
                    android.graphics.Color.WHITE
                }
                val left = gridLeft + col * cellSize
                val top = gridTop + row * cellSize
                canvas.drawRect(left, top, left + cellSize + 0.5f, top + cellSize + 0.5f, paint)
            }
        }
        canvas.restore()

        paint.color = colorInt
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = ringStroke
        canvas.drawCircle(center, center, outerRadius - (ringStroke / 2f), paint)
    } else {
        // Marcador de salida: Círculo con borde blanco y número de etapa centrado
        paint.color = colorInt
        paint.style = Paint.Style.FILL
        canvas.drawCircle(sizePx / 2f, sizePx / 2f, sizePx / 2f, paint)

        paint.color = android.graphics.Color.WHITE
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 2.5f * density
        canvas.drawCircle(sizePx / 2f, sizePx / 2f, (sizePx / 2f) - (1.25f * density), paint)

        paint.color = android.graphics.Color.WHITE
        paint.style = Paint.Style.FILL
        paint.textSize = 12f * density
        paint.isFakeBoldText = true
        paint.textAlign = Paint.Align.CENTER
        val yOffset = (sizePx / 2f) - ((paint.descent() + paint.ascent()) / 2f)
        canvas.drawText("$number", sizePx / 2f, yOffset, paint)
    }

    return BitmapDrawable(context.resources, bitmap)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun InteractiveMapScreen(
    camino: CaminoEntity,
    stages: List<StageEntity>,
    onStageClick: (Long) -> Unit,
    viewModel: CaminoViewModel? = null,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current

    // Datos reactivos globales de todos los caminos
    val allCaminosState = viewModel?.caminos?.collectAsStateWithLifecycle(emptyList())
    val allStagesState = viewModel?.allStages?.collectAsStateWithLifecycle(emptyList())
    val allCaminos = allCaminosState?.value?.ifEmpty { listOf(camino) } ?: listOf(camino)
    val allStages = allStagesState?.value?.ifEmpty { stages } ?: stages
    val isTravel = camino.isTravelGuide

    // Caminos o Viajes del perfil activo ordenados cronológicamente (más antiguo primero)
    val filteredCaminosChronological = remember(allCaminos, isTravel) {
        allCaminos.filter { it.isTravelGuide == isTravel }
            .sortedWith(compareBy<CaminoEntity>({ parseStartDateSortable(it.startDate) }, { it.id }))
    }
    val filteredCaminoIds = remember(filteredCaminosChronological) {
        filteredCaminosChronological.map { it.id }.toSet()
    }
    val caminoNumberMap = remember(filteredCaminosChronological) {
        filteredCaminosChronological.mapIndexed { index, c -> c.id to (index + 1) }.toMap()
    }
    val caminoColorMap = remember(filteredCaminosChronological) {
        filteredCaminosChronological.mapIndexed { index, c -> c.id to getCaminoColorHex(c.id, index) }.toMap()
    }
    val caminoMapById = remember(filteredCaminosChronological) {
        filteredCaminosChronological.associateBy { it.id }
    }
    val filteredTotalStages = remember(allStages, filteredCaminoIds, stages) {
        val base = if (allStages.isNotEmpty()) allStages else stages
        base.filter { filteredCaminoIds.contains(it.caminoId) }
    }
    // Numeración consecutiva por Camino/Viaje en vista Total ignorando etapas de 0 km
    val nonZeroStageNumberMap = remember(filteredTotalStages) {
        val map = mutableMapOf<Long, Int>()
        filteredTotalStages
            .filter { it.distanceKm > 0.0 }
            .groupBy { it.caminoId }
            .forEach { (_, list) ->
                list.sortedBy { it.dayNumber }.forEachIndexed { idx, stg ->
                    map[stg.id] = idx + 1
                }
            }
        map
    }

    // Modo de visualización: "Este Camino" / "Este Viaje" (por defecto) vs "Total Caminos" / "Total Viajes"
    var mapScopeMode by remember { mutableStateOf(MapScopeMode.CURRENT_CAMINO) }
    var showScopeDropdown by remember { mutableStateOf(false) }
    var isTotalHidden by remember { mutableStateOf(false) }
    val coroutineScope = rememberCoroutineScope()
    var isExportingPdf by remember { mutableStateOf(false) }

    fun tr(key: String, fallback: String): String = viewModel?.string(key) ?: fallback

    val isDarkTheme = isSystemInDarkTheme()
    val lifecycleOwner = LocalLifecycleOwner.current

    // Etapas ordenadas
    val sortedStages = remember(stages) {
        stages.sortedBy { it.dayNumber }
    }

    // Etapas seleccionadas / visibles
    var selectedStageIds by remember(stages) {
        mutableStateOf(stages.map { it.id }.toSet())
    }

    // Etapa seleccionada para la tarjeta flotante inferior
    var selectedDetailStage by remember {
        mutableStateOf<StageEntity?>(null)
    }

    var showStagesDropdown by remember { mutableStateOf(false) }
    var showLayersMenu by remember { mutableStateOf(false) }
    var currentLayer by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(MapLayerType.ROADMAP) }
    var showLabels by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(true) }
    var showTrails by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(true) }

    val geoapifyKey = remember { AiSecurityManager.getEmbeddedGeoapifyApiKey().orEmpty() }

    val geoapifyTileSource = remember(geoapifyKey) {
        if (geoapifyKey.isBlank()) {
            TileSourceFactory.MAPNIK
        } else {
            object : OnlineTileSourceBase(
                "GeoapifyBright2x",
                0, 20, 256, "@2x.png",
                arrayOf("https://maps.geoapify.com/v1/tile/osm-bright/")
            ) {
                override fun getTileURLString(pMapTileIndex: Long): String {
                    val zoom = MapTileIndex.getZoom(pMapTileIndex)
                    val x = MapTileIndex.getX(pMapTileIndex)
                    val y = MapTileIndex.getY(pMapTileIndex)
                    return "${baseUrl}$zoom/$x/$y@2x.png?apiKey=$geoapifyKey"
                }
            }
        }
    }

    val esriSatelliteTileSource = remember {
        object : OnlineTileSourceBase(
            "EsriWorldImagery",
            0, 19, 256, ".jpg",
            arrayOf("https://server.arcgisonline.com/ArcGIS/rest/services/World_Imagery/MapServer/tile/")
        ) {
            override fun getTileURLString(pMapTileIndex: Long): String {
                val zoom = MapTileIndex.getZoom(pMapTileIndex)
                val x = MapTileIndex.getX(pMapTileIndex)
                val y = MapTileIndex.getY(pMapTileIndex)
                return "${baseUrl}$zoom/$y/$x"
            }
        }
    }

    val openTopoMapTileSource = remember {
        object : OnlineTileSourceBase(
            "OpenTopoMap",
            0, 17, 256, ".png",
            arrayOf(
                "https://a.tile.opentopomap.org/",
                "https://b.tile.opentopomap.org/",
                "https://c.tile.opentopomap.org/"
            )
        ) {
            override fun getTileURLString(pMapTileIndex: Long): String {
                val zoom = MapTileIndex.getZoom(pMapTileIndex)
                val x = MapTileIndex.getX(pMapTileIndex)
                val y = MapTileIndex.getY(pMapTileIndex)
                return "${baseUrl}$zoom/$x/$y.png"
            }
        }
    }

    val activeTileSource: ITileSource = when (currentLayer) {
        MapLayerType.ROADMAP -> geoapifyTileSource
        MapLayerType.OPEN_STREET_MAP -> TileSourceFactory.MAPNIK
        MapLayerType.HYBRID -> esriSatelliteTileSource
        MapLayerType.TERRAIN -> openTopoMapTileSource
    }

    var osmMapViewRef by remember { mutableStateOf<MapView?>(null) }
    var myLocationOverlayRef by remember { mutableStateOf<MyLocationNewOverlay?>(null) }
    var lastFittedSignature by remember { mutableStateOf<String?>(null) }

    fun fitOsmPoints(map: MapView?, pts: List<LatLng>, animate: Boolean = true) {
        if (map == null || pts.isEmpty()) return
        val geoPoints = pts.map {
            GeoPoint(
                it.latitude.coerceIn(-85.0, 85.0),
                it.longitude.coerceIn(-180.0, 180.0)
            )
        }
        val action = Runnable {
            try {
                if (geoPoints.size == 1 || map.width <= 240 || map.height <= 240) {
                    if (animate) map.controller.animateTo(geoPoints.first(), 12.0, 450L)
                    else {
                        map.controller.setZoom(12.0)
                        map.controller.setCenter(geoPoints.first())
                    }
                } else {
                    val box = BoundingBox.fromGeoPoints(geoPoints)
                    if (box.latNorth - box.latSouth < 0.0005 && box.lonEast - box.lonWest < 0.0005) {
                        if (animate) map.controller.animateTo(geoPoints.first(), 13.0, 450L)
                        else {
                            map.controller.setZoom(13.0)
                            map.controller.setCenter(geoPoints.first())
                        }
                    } else {
                        map.zoomToBoundingBox(box, animate, 90)
                    }
                }
            } catch (_: Exception) {
                try {
                    map.controller.setZoom(10.0)
                    map.controller.setCenter(geoPoints.first())
                } catch (_: Exception) {}
            }
        }
        if (map.width > 0 && map.height > 0) action.run() else map.post(action)
    }

    fun centerOsmMapOnUser() {
        val map = osmMapViewRef ?: return
        val fineGranted = ContextCompat.checkSelfPermission(
            context, Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        val coarseGranted = ContextCompat.checkSelfPermission(
            context, Manifest.permission.ACCESS_COARSE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        if (!fineGranted && !coarseGranted) return

        val locOverlay = myLocationOverlayRef ?: MyLocationNewOverlay(GpsMyLocationProvider(context), map).also {
            it.enableMyLocation()
            myLocationOverlayRef = it
            if (!map.overlays.contains(it)) {
                map.overlays.add(it)
            }
        }
        locOverlay.enableMyLocation()
        val overlayLoc = locOverlay.myLocation
        if (overlayLoc != null) {
            map.controller.animateTo(overlayLoc, 14.5, 450L)
            return
        }
        try {
            val lm = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager
            val providers = listOf(
                LocationManager.GPS_PROVIDER,
                LocationManager.NETWORK_PROVIDER,
                LocationManager.PASSIVE_PROVIDER
            )
            val bestLoc: Location? = providers.mapNotNull { provider ->
                try { lm?.getLastKnownLocation(provider) } catch (_: SecurityException) { null }
            }.maxByOrNull { it.time }
            if (bestLoc != null) {
                map.controller.animateTo(GeoPoint(bestLoc.latitude, bestLoc.longitude), 14.5, 450L)
            } else {
                Toast.makeText(context, "Ubicación no disponible aún. Activa el GPS.", Toast.LENGTH_SHORT).show()
            }
        } catch (_: Exception) {
            Toast.makeText(context, "No se pudo obtener la ubicación.", Toast.LENGTH_SHORT).show()
        }
    }

    // Launcher de permisos de ubicación
    val locationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { perms ->
        val granted = perms[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
                perms[Manifest.permission.ACCESS_COARSE_LOCATION] == true
        if (granted) {
            centerOsmMapOnUser()
        } else {
            Toast.makeText(context, "Permiso de ubicación denegado", Toast.LENGTH_SHORT).show()
        }
    }

    // Estadísticas para la cabecera idéntica a la pantalla de Etapas
    val totalKm = remember(stages, camino) {
        if (stages.isNotEmpty()) stages.sumOf { it.distanceKm } else camino.totalEstimatedKm
    }
    val completedKm = remember(stages) {
        stages.filter { it.isCompleted }.sumOf { it.distanceKm }
    }
    val progressPercent = remember(totalKm, completedKm) {
        if (totalKm > 0) ((completedKm / totalKm) * 100).toInt() else 0
    }
    val totalKmStr = remember(totalKm) {
        String.format(Locale.US, "%.1f", totalKm)
    }
    val completedKmStr = remember(completedKm) {
        String.format(Locale.US, "%.1f", completedKm)
    }

    // Construir lista de rutas/etapas en segundo plano (Dispatchers.Default) sin inventar coordenadas
    val stageComputation by produceState(
        initialValue = Pair(emptyList<MapLibreStageItem>(), emptyList<String>()),
        selectedStageIds, sortedStages, filteredTotalStages, allCaminos, caminoColorMap, mapScopeMode, isTotalHidden
    ) {
        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
            val result = mutableListOf<MapLibreStageItem>()
            val unlocated = mutableListOf<String>()
            val unitWord = if (isTravel) "Día" else "Etapa"

            if (mapScopeMode == MapScopeMode.CURRENT_CAMINO) {
                for (stg in sortedStages) {
                    if (!selectedStageIds.contains(stg.id)) continue
                    val colorHex = getStageColor(stg.dayNumber)
                    val gpxPoints = GpxParser.deserializePoints(stg.gpxTrackJson)
                    val hasGpx = gpxPoints.size >= 2
                    val pts = if (hasGpx) {
                        gpxPoints.map { LatLng(it.lat, it.lon) }
                    } else {
                        val startCoord = TownCoordinates.findCoordinates(stg.origin, context)
                        val endCoord = TownCoordinates.findCoordinates(stg.destination, context)
                        if (startCoord != null && endCoord != null) {
                            listOf(
                                LatLng(startCoord.first, startCoord.second),
                                LatLng(endCoord.first, endCoord.second)
                            )
                        } else {
                            unlocated.add("$unitWord ${stg.dayNumber}: ${stg.origin} → ${stg.destination}")
                            emptyList()
                        }
                    }
                    if (pts.size >= 2) {
                        result.add(MapLibreStageItem(stg, pts, hasGpx, colorHex, camino.title))
                    }
                }
            } else if (!isTotalHidden) {
                val stagesToDraw = filteredTotalStages.filter { it.distanceKm > 0.0 }
                for (stg in stagesToDraw) {
                    val colorHex = caminoColorMap[stg.caminoId] ?: getCaminoColorHex(stg.caminoId)
                    val gpxPoints = GpxParser.deserializePoints(stg.gpxTrackJson)
                    val hasGpx = gpxPoints.size >= 2
                    val pts = if (hasGpx) {
                        gpxPoints.map { LatLng(it.lat, it.lon) }
                    } else {
                        val startCoord = TownCoordinates.findCoordinates(stg.origin, context)
                        val endCoord = TownCoordinates.findCoordinates(stg.destination, context)
                        if (startCoord != null && endCoord != null) {
                            listOf(
                                LatLng(startCoord.first, startCoord.second),
                                LatLng(endCoord.first, endCoord.second)
                            )
                        } else {
                            unlocated.add("$unitWord ${stg.dayNumber}: ${stg.origin} → ${stg.destination}")
                            emptyList()
                        }
                    }
                    if (pts.size >= 2) {
                        val cName = allCaminos.find { it.id == stg.caminoId }?.title ?: ""
                        result.add(MapLibreStageItem(stg, pts, hasGpx, colorHex, cName))
                    }
                }
            }
            result to unlocated
        }
    }
    val stageItems = stageComputation.first
    val unlocatedStageLabels = stageComputation.second
    val satelliteOutsideCoverage = false
    val effectiveLayer = currentLayer

    val stageSignature = remember(stageItems, mapScopeMode) {
        "${mapScopeMode.name}:" + stageItems.joinToString(",") { "${it.stage.id}:${it.points.size}" }
    }

    LaunchedEffect(osmMapViewRef, stageSignature) {
        val map = osmMapViewRef ?: return@LaunchedEffect
        if (lastFittedSignature != stageSignature) {
            lastFittedSignature = stageSignature
            val allPts = stageItems.flatMap { it.points }
            if (allPts.isNotEmpty()) {
                fitOsmPoints(map, allPts, animate = false)
            }
        }
    }

    Box(
        modifier = modifier.fillMaxSize()
    ) {
        DisposableEffect(lifecycleOwner, osmMapViewRef) {
            val mv = osmMapViewRef
            if (mv == null) {
                onDispose { }
            } else {
                val observer = LifecycleEventObserver { _, event ->
                    when (event) {
                        Lifecycle.Event.ON_RESUME -> try { mv.onResume() } catch (_: Exception) {}
                        Lifecycle.Event.ON_PAUSE -> try { mv.onPause() } catch (_: Exception) {}
                        else -> {}
                    }
                }
                lifecycleOwner.lifecycle.addObserver(observer)
                onDispose {
                    lifecycleOwner.lifecycle.removeObserver(observer)
                    try { mv.onPause() } catch (_: Exception) {}
                }
            }
        }

        // MAPA NATIVO OSMDROID (MISMA CONFIGURACIÓN QUE TRAVELCASH)
        AndroidView(
            modifier = Modifier
                .fillMaxSize()
                .testTag("osmdroid_map_view"),
            factory = { ctx ->
                val prefs = ctx.getSharedPreferences("osmdroid_prefs", Context.MODE_PRIVATE)
                Configuration.getInstance().load(ctx, prefs)
                Configuration.getInstance().userAgentValue =
                    "Mozilla/5.0 (Linux; Android 14; Mobile) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Mobile Safari/537.36 UltreiaApp/1.0"

                MapView(ctx).apply {
                    setTileSource(activeTileSource)
                    setMultiTouchControls(true)
                    isTilesScaledToDpi = true
                    try {
                        zoomController.setVisibility(CustomZoomButtonsController.Visibility.NEVER)
                    } catch (_: Exception) {}
                    controller.setZoom(7.0)
                    controller.setCenter(GeoPoint(42.88, -7.50))
                    osmMapViewRef = this
                }
            },
            update = { map ->
                if (osmMapViewRef !== map) {
                    osmMapViewRef = map
                }
                if (map.tileProvider.tileSource?.name() != activeTileSource.name()) {
                    map.setTileSource(activeTileSource)
                }

                map.overlays.clear()

                val tapOverlay = MapEventsOverlay(object : MapEventsReceiver {
                    override fun singleTapConfirmedHelper(p: GeoPoint?): Boolean {
                        if (selectedDetailStage != null) {
                            selectedDetailStage = null
                            return true
                        }
                        return false
                    }

                    override fun longPressHelper(p: GeoPoint?): Boolean = false
                })
                map.overlays.add(tapOverlay)

                val density = context.resources.displayMetrics.density
                val strokePx = (if (mapScopeMode == MapScopeMode.CURRENT_CAMINO) 5.0f else 4.0f) * density
                if (showTrails) {
                    stageItems.forEach { item ->
                        if (item.points.size >= 2) {
                            val geoPts = item.points.map { GeoPoint(it.latitude, it.longitude) }
                            val halo = Polyline(map).apply {
                                setPoints(geoPts)
                                outlinePaint.apply {
                                    color = android.graphics.Color.WHITE
                                    strokeWidth = strokePx + (3f * density)
                                    style = Paint.Style.STROKE
                                    strokeCap = Paint.Cap.ROUND
                                    strokeJoin = Paint.Join.ROUND
                                    isAntiAlias = true
                                }
                                infoWindow = null
                            }
                            map.overlays.add(halo)

                            val routeLine = Polyline(map).apply {
                                setPoints(geoPts)
                                outlinePaint.apply {
                                    color = try {
                                        android.graphics.Color.parseColor(item.colorHex)
                                    } catch (_: Exception) {
                                        android.graphics.Color.rgb(37, 99, 235)
                                    }
                                    strokeWidth = strokePx
                                    style = Paint.Style.STROKE
                                    strokeCap = Paint.Cap.ROUND
                                    strokeJoin = Paint.Join.ROUND
                                    isAntiAlias = true
                                    if (!item.hasGpx) {
                                        pathEffect = DashPathEffect(floatArrayOf(22f, 14f), 0f)
                                    }
                                }
                                infoWindow = null
                                setOnClickListener { _, _, _ ->
                                    selectedDetailStage = item.stage
                                    true
                                }
                            }
                            map.overlays.add(routeLine)
                        }
                    }
                }

                stageItems.forEach { item ->
                    val first = item.points.firstOrNull() ?: return@forEach
                    val marker = Marker(map).apply {
                        position = GeoPoint(first.latitude, first.longitude)
                        setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
                        icon = createStageMarkerDrawable(context, item.stage.dayNumber, item.colorHex)
                        if (showLabels) {
                            title = if (item.stage.title.isNotBlank()) {
                                "${item.stage.dayNumber}. ${item.stage.title}"
                            } else {
                                "Etapa ${item.stage.dayNumber}"
                            }
                        } else {
                            infoWindow = null
                        }
                        setOnMarkerClickListener { _, _ ->
                            selectedDetailStage = item.stage
                            true
                        }
                    }
                    map.overlays.add(marker)
                }

                val finishStageItems = stageItems
                    .groupBy { it.stage.caminoId }
                    .values
                    .mapNotNull { list -> list.maxByOrNull { it.stage.dayNumber } }

                finishStageItems.forEach { item ->
                    if (item.points.size >= 2) {
                        val last = item.points.last()
                        val finishMarker = Marker(map).apply {
                            position = GeoPoint(last.latitude, last.longitude)
                            setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
                            icon = createStageMarkerDrawable(
                                context = context,
                                number = item.stage.dayNumber,
                                colorHex = item.colorHex,
                                isDestination = true
                            )
                            if (showLabels) {
                                title = if (item.stage.title.isNotBlank()) {
                                    "${item.stage.dayNumber}. ${item.stage.title}"
                                } else {
                                    "Etapa ${item.stage.dayNumber}"
                                }
                            } else {
                                infoWindow = null
                            }
                            setOnMarkerClickListener { _, _ ->
                                selectedDetailStage = item.stage
                                true
                            }
                        }
                        map.overlays.add(finishMarker)
                    }
                }

                myLocationOverlayRef?.let { locOverlay ->
                    if (!map.overlays.contains(locOverlay)) {
                        map.overlays.add(locOverlay)
                    }
                }
                map.invalidate()
            }
        )

        // TARJETA DE TÍTULO SUPERIOR: Idéntica a la pantalla de Etapas (CaminoHeaderBanner)
        val mapBannerBg = if (camino.isTravelGuide) CaminoBlueDark else CaminoBlue
        Card(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 16.dp, start = 14.dp, end = 14.dp)
                .align(Alignment.TopCenter)
                .shadow(6.dp, RoundedCornerShape(18.dp)),
            shape = RoundedCornerShape(18.dp),
            colors = CardDefaults.cardColors(containerColor = mapBannerBg)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(mapBannerBg)
            ) {
                if (!camino.coverPhotoUri.isNullOrBlank()) {
                    AsyncImage(
                        model = camino.coverPhotoUri,
                        contentDescription = camino.title,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(145.dp),
                        contentScale = ContentScale.Crop
                    )
                } else {
                    Image(
                        painter = painterResource(id = R.drawable.ic_ultreia_logo),
                        contentDescription = camino.title,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(145.dp)
                            .background(mapBannerBg),
                        contentScale = ContentScale.Fit
                    )
                }

                Box(
                    modifier = Modifier
                        .matchParentSize()
                        .background(
                            Brush.verticalGradient(
                                colors = listOf(Color.Transparent, Color.Black.copy(alpha = 0.85f)),
                                startY = 25f
                            )
                        )
                )

                // Fecha o contador en la esquina superior derecha (solo texto flotante sin recuadro)
                if (mapScopeMode == MapScopeMode.CURRENT_CAMINO && camino.startDate.isNotBlank()) {
                    Text(
                        text = "📅 ${camino.startDate}",
                        fontSize = 12.sp,
                        color = Color.White,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(14.dp)
                    )
                } else if (mapScopeMode == MapScopeMode.TOTAL) {
                    val count = filteredCaminosChronological.size
                    val label = if (isTravel) tr("tab_trips", "viajes").lowercase() else tr("tab_caminos", "caminos").lowercase()
                    Text(
                        text = "🌍 $count $label",
                        fontSize = 12.sp,
                        color = Color.White,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(14.dp)
                    )

                    // Botón de exportar mapa en PDF en la esquina inferior derecha de la tarjeta superior
                    Surface(
                        onClick = {
                            if (!isExportingPdf) {
                                isExportingPdf = true
                                val lang = viewModel?.languageMode?.value ?: LanguageMode.ES
                                coroutineScope.launch {
                                    val result = PdfExporter.generateAndShareTotalMapPdf(
                                        context = context,
                                        caminosChronological = filteredCaminosChronological,
                                        stages = filteredTotalStages,
                                        isTravel = isTravel,
                                        languageMode = lang
                                    )
                                    isExportingPdf = false
                                    result.onFailure { err ->
                                        Toast.makeText(
                                            context,
                                            "Error al exportar PDF: ${err.message}",
                                            Toast.LENGTH_SHORT
                                        ).show()
                                    }
                                }
                            }
                        },
                        color = PilgrimYellow,
                        shape = CircleShape,
                        shadowElevation = 4.dp,
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(14.dp)
                            .size(36.dp)
                            .testTag("btn_map_total_export_pdf")
                    ) {
                        Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
                            if (isExportingPdf) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    strokeWidth = 2.dp,
                                    color = CaminoBlueDark
                                )
                            } else {
                                Icon(
                                    imageVector = Icons.Default.PictureAsPdf,
                                    contentDescription = "Exportar PDF",
                                    tint = CaminoBlueDark,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                    }
                }

                Column(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(
                            start = 14.dp,
                            top = 14.dp,
                            bottom = 14.dp,
                            end = if (mapScopeMode == MapScopeMode.TOTAL) 58.dp else 14.dp
                        )
                ) {
                    Surface(
                        color = PilgrimYellow,
                        shape = RoundedCornerShape(6.dp)
                    ) {
                        Text(
                            text = if (mapScopeMode == MapScopeMode.TOTAL) {
                                if (isTravel) "RED GLOBAL DE VIAJES" else "RED GLOBAL DE CAMINOS"
                            } else if (camino.isTravelGuide) {
                                "ULTREIA VIAJE"
                            } else {
                                "ULTREIA GUÍA"
                            },
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            color = CaminoBlueDark,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }

                    Spacer(Modifier.height(4.dp))

                    Text(
                        text = if (mapScopeMode == MapScopeMode.TOTAL) {
                            if (isTravel) "Red Total de Viajes" else "Red Total de Caminos"
                        } else camino.title,
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        color = Color.White,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )

                    Text(
                        text = if (mapScopeMode == MapScopeMode.TOTAL) {
                            if (isTravel) "Todos los días mostrados con colores diferenciados por viaje" else "Todas las etapas mostradas con colores diferenciados por camino"
                        } else {
                            camino.subtitle
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = Color.White.copy(alpha = 0.85f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )

                    Spacer(Modifier.height(6.dp))

                    Row(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = if (mapScopeMode == MapScopeMode.TOTAL) {
                                "${filteredTotalStages.filter { it.isCompleted }.sumOf { it.distanceKm }.toInt()} / ${filteredTotalStages.sumOf { it.distanceKm }.toInt()} km"
                            } else {
                                "${completedKmStr} / ${totalKmStr} km"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = PilgrimYellow,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "•",
                            color = Color.White.copy(alpha = 0.5f)
                        )
                        Text(
                            text = if (mapScopeMode == MapScopeMode.TOTAL) {
                                val unitLabel = if (isTravel) "días totales" else "etapas totales"
                                "${filteredTotalStages.count { it.distanceKm > 0.0 }} $unitLabel"
                            } else {
                                "${progressPercent}% completado"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.White
                        )
                    }
                }
            }
        }

        // BOTONES FLOTANTES LATERALES: Selector de Capas de Mapa y Mi Ubicación
        Column(
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .padding(end = 14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            horizontalAlignment = Alignment.End
        ) {
            // Botón Selector de Capas
            Box {
                SmallFloatingActionButton(
                    onClick = { showLayersMenu = true },
                    containerColor = MaterialTheme.colorScheme.surface,
                    contentColor = CaminoBlue,
                    modifier = Modifier
                        .shadow(4.dp, CircleShape)
                        .testTag("btn_map_layers")
                ) {
                    Icon(Icons.Default.Layers, contentDescription = "Capas del mapa")
                }

                DropdownMenu(
                    expanded = showLayersMenu,
                    onDismissRequest = { showLayersMenu = false }
                ) {
                    Text(
                        text = "Capas de Mapa",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = CaminoBlue,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp)
                    )
                    HorizontalDivider()

                    MapLayerType.values().forEach { layer ->
                        val isSelected = currentLayer == layer
                        DropdownMenuItem(
                            text = {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    RadioButton(
                                        selected = isSelected,
                                        onClick = null
                                    )
                                    Spacer(Modifier.width(8.dp))
                                    Column {
                                        Text(
                                            text = layer.label,
                                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal
                                        )
                                        Text(
                                            text = layer.iconDescription,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            },
                            onClick = {
                                currentLayer = layer
                                showLayersMenu = false
                            }
                        )
                    }
                }
            }

            // Botón "Mi Ubicación"
            SmallFloatingActionButton(
                onClick = {
                    val fineGranted = ContextCompat.checkSelfPermission(
                        context,
                        Manifest.permission.ACCESS_FINE_LOCATION
                    ) == PackageManager.PERMISSION_GRANTED
                    val coarseGranted = ContextCompat.checkSelfPermission(
                        context,
                        Manifest.permission.ACCESS_COARSE_LOCATION
                    ) == PackageManager.PERMISSION_GRANTED

                    if (fineGranted || coarseGranted) {
                        centerOsmMapOnUser()
                    } else {
                        locationPermissionLauncher.launch(
                            arrayOf(
                                Manifest.permission.ACCESS_FINE_LOCATION,
                                Manifest.permission.ACCESS_COARSE_LOCATION
                            )
                        )
                    }
                },
                containerColor = MaterialTheme.colorScheme.surface,
                contentColor = CaminoBlue,
                modifier = Modifier
                    .shadow(4.dp, CircleShape)
                    .testTag("btn_my_location")
            ) {
                Icon(Icons.Default.MyLocation, contentDescription = "Mi Ubicación")
            }

            // Botón Ajustar a la ruta completa
            SmallFloatingActionButton(
                onClick = {
                    val allPts = stageItems.flatMap { it.points }
                    if (allPts.isNotEmpty()) {
                        fitOsmPoints(osmMapViewRef, allPts, animate = true)
                    }
                },
                containerColor = MaterialTheme.colorScheme.surface,
                contentColor = CaminoBlue,
                modifier = Modifier
                    .shadow(4.dp, CircleShape)
                    .testTag("btn_fit_route")
            ) {
                Icon(Icons.Default.FitScreen, contentDescription = "Ajustar a la ruta")
            }

            // Controles de Zoom (+ / -)
            SmallFloatingActionButton(
                onClick = {
                    osmMapViewRef?.controller?.zoomIn()
                },
                containerColor = MaterialTheme.colorScheme.surface,
                contentColor = CaminoBlue,
                modifier = Modifier
                    .shadow(4.dp, CircleShape)
                    .testTag("btn_zoom_in")
            ) {
                Icon(Icons.Default.Add, contentDescription = "Acercar zoom")
            }

            SmallFloatingActionButton(
                onClick = {
                    osmMapViewRef?.controller?.zoomOut()
                },
                containerColor = MaterialTheme.colorScheme.surface,
                contentColor = CaminoBlue,
                modifier = Modifier
                    .shadow(4.dp, CircleShape)
                    .testTag("btn_zoom_out")
            ) {
                Icon(Icons.Default.Remove, contentDescription = "Alejar zoom")
            }
        }

        // Aviso ligero si hay etapas sin ubicación
        if (unlocatedStageLabels.isNotEmpty()) {
            Column(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(start = 10.dp, end = 64.dp, bottom = 108.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Surface(
                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.92f),
                    shape = RoundedCornerShape(8.dp),
                    shadowElevation = 2.dp
                ) {
                    Text(
                        text = "${unlocatedStageLabels.size} sin ubicación (sin GPX ni pueblo conocido)",
                        fontSize = 10.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
            }
        }

        // TARJETA INFERIOR INTERACTIVA: Muestra resumen de la etapa al pulsar marcador o polyline
        AnimatedVisibility(
            visible = selectedDetailStage != null,
            enter = slideInVertically(initialOffsetY = { it }) + fadeIn(),
            exit = slideOutVertically(targetOffsetY = { it }) + fadeOut(),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(start = 14.dp, end = 14.dp, bottom = 82.dp)
        ) {
            val stage = selectedDetailStage
            if (stage != null) {
                val hasGpx = !stage.gpxTrackJson.isNullOrBlank()
                val stageColor = if (mapScopeMode == MapScopeMode.TOTAL) {
                    val hex = caminoColorMap[stage.caminoId] ?: getCaminoColorHex(stage.caminoId)
                    try { Color(android.graphics.Color.parseColor(hex)) } catch (_: Exception) { CaminoBlue }
                } else {
                    getStageComposeColor(stage.dayNumber)
                }
                val stageCaminoNum = caminoNumberMap[stage.caminoId] ?: 1

                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .shadow(12.dp, RoundedCornerShape(16.dp)),
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                                Box(
                                    modifier = Modifier
                                        .size(28.dp)
                                        .background(stageColor, CircleShape),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = if (mapScopeMode == MapScopeMode.TOTAL) "$stageCaminoNum.${nonZeroStageNumberMap[stage.id] ?: stage.dayNumber}" else "${stage.dayNumber}",
                                        color = Color.White,
                                        fontSize = if (mapScopeMode == MapScopeMode.TOTAL) 9.sp else 11.sp,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 1
                                    )
                                }
                                Spacer(Modifier.width(8.dp))
                                Column {
                                    val detailParent = caminoMapById[stage.caminoId] ?: camino
                                    Text(
                                        text = if (mapScopeMode == MapScopeMode.TOTAL) {
                                            "${detailParent.title}: ${stage.origin} → ${stage.destination}"
                                        } else if (isTravel) {
                                            "${tr("day", "Día")} ${stage.dayNumber}: ${stage.origin} → ${stage.destination}"
                                        } else {
                                            "${tr("stage_prefix", "Etapa")} ${stage.dayNumber}: ${stage.origin} → ${stage.destination}"
                                        },
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold
                                    )
                                    Text(
                                        text = "${stage.distanceKm} km • +${stage.elevationGainM}m desnivel",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }

                            IconButton(
                                onClick = { selectedDetailStage = null },
                                modifier = Modifier.size(28.dp)
                            ) {
                                Icon(Icons.Default.Close, contentDescription = "Cerrar", modifier = Modifier.size(18.dp))
                            }
                        }

                        Spacer(Modifier.height(8.dp))

                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Surface(
                                color = if (hasGpx) Color(0xFFDCFCE7) else Color(0xFFF1F5F9),
                                shape = RoundedCornerShape(6.dp)
                            ) {
                                Text(
                                    text = if (hasGpx) "📍 Recorrido GPX Real" else "〰️ Trazado Estándar",
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = if (hasGpx) Color(0xFF16A34A) else CaminoBlueDark,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                )
                            }

                            Surface(
                                color = if (stage.isCompleted) CaminoBlue.copy(alpha = 0.15f) else PilgrimYellow.copy(alpha = 0.35f),
                                shape = RoundedCornerShape(6.dp)
                            ) {
                                Text(
                                    text = if (stage.isCompleted) "✓ Completada" else "Pendiente",
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = if (stage.isCompleted) CaminoBlue else PilgrimYellowDark,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                )
                            }
                        }

                        Spacer(Modifier.height(10.dp))

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Button(
                                onClick = { onStageClick(stage.id) },
                                modifier = Modifier.weight(1f),
                                colors = ButtonDefaults.buttonColors(containerColor = CaminoBlue),
                                shape = RoundedCornerShape(8.dp)
                            ) {
                                Icon(Icons.AutoMirrored.Filled.DirectionsWalk, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(tr("view_details", "Ver Detalles"), fontSize = 12.sp)
                            }

                            OutlinedButton(
                                onClick = {
                                    val points = if (hasGpx) {
                                        GpxParser.deserializePoints(stage.gpxTrackJson).map { LatLng(it.lat, it.lon) }
                                    } else {
                                        val sCoord = TownCoordinates.findCoordinates(stage.origin, context)
                                        val eCoord = TownCoordinates.findCoordinates(stage.destination, context)
                                        if (sCoord != null && eCoord != null) {
                                            listOf(LatLng(sCoord.first, sCoord.second), LatLng(eCoord.first, eCoord.second))
                                        } else emptyList()
                                    }
                                    if (points.isNotEmpty()) {
                                        fitOsmPoints(osmMapViewRef, points, animate = true)
                                    }
                                },
                                shape = RoundedCornerShape(8.dp)
                            ) {
                                Icon(Icons.Default.CenterFocusStrong, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text(tr("center_map", "Centrar"), fontSize = 12.sp)
                            }
                        }
                    }
                }
            }
        }

        // PANEL DE CONTROL INFERIOR (Los 3 botones en el orden exacto solicitado):
        // 1. Etapas (con desplegable vertical)
        // 2. Todos
        // 3. Ocultar Etapas
        Card(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 14.dp)
                .shadow(10.dp, RoundedCornerShape(16.dp)),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            shape = RoundedCornerShape(16.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                // Botón 1: "Etapas" / "Días" con menú desplegable vertical
                Box(modifier = Modifier.weight(1f)) {
                    Button(
                        onClick = { showStagesDropdown = true },
                        colors = ButtonDefaults.buttonColors(containerColor = CaminoBlue),
                        shape = RoundedCornerShape(10.dp),
                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 6.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("btn_map_control_etapas")
                    ) {
                        Icon(Icons.AutoMirrored.Filled.List, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(
                            text = if (isTravel) tr("tab_days", "Días") else tr("tab_stages", "Etapas"),
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1
                        )
                        Icon(Icons.Default.ArrowDropDown, contentDescription = null, modifier = Modifier.size(16.dp))
                    }

                    val dropdownStages = remember(mapScopeMode, filteredTotalStages, sortedStages, caminoNumberMap) {
                        if (mapScopeMode == MapScopeMode.TOTAL) {
                            filteredTotalStages
                                .filter { it.distanceKm > 0.0 }
                                .sortedWith(
                                    compareBy<StageEntity>({ caminoNumberMap[it.caminoId] ?: Int.MAX_VALUE }, { it.dayNumber })
                                )
                        } else {
                            sortedStages
                        }
                    }

                    DropdownMenu(
                        expanded = showStagesDropdown,
                        onDismissRequest = { showStagesDropdown = false },
                        modifier = Modifier
                            .fillMaxWidth(0.88f)
                            .heightIn(max = 360.dp)
                    ) {
                        dropdownStages.forEach { stg ->
                            val isChecked = if (mapScopeMode == MapScopeMode.TOTAL) {
                                selectedDetailStage?.id == stg.id
                            } else {
                                selectedStageIds.contains(stg.id)
                            }
                            val parentCamino = caminoMapById[stg.caminoId] ?: camino
                            val caminoNum = caminoNumberMap[stg.caminoId] ?: 1
                            val caminoColorHex = caminoColorMap[stg.caminoId] ?: getCaminoColorHex(stg.caminoId)
                            val indicatorColor = if (mapScopeMode == MapScopeMode.TOTAL) {
                                try {
                                    Color(android.graphics.Color.parseColor(caminoColorHex))
                                } catch (_: Exception) {
                                    CaminoBlue
                                }
                            } else {
                                getStageComposeColor(stg.dayNumber)
                            }
                            val badgeText = if (mapScopeMode == MapScopeMode.TOTAL) {
                                "$caminoNum.${nonZeroStageNumberMap[stg.id] ?: stg.dayNumber}"
                            } else {
                                "${stg.dayNumber}"
                            }
                            val itemTitle = if (mapScopeMode == MapScopeMode.TOTAL) {
                                "${parentCamino.title}: ${stg.origin} → ${stg.destination}"
                            } else if (isTravel) {
                                "${tr("day", "Día")} ${stg.dayNumber}: ${stg.origin} → ${stg.destination}"
                            } else {
                                "${tr("stage_prefix", "Etapa")} ${stg.dayNumber}: ${stg.origin} → ${stg.destination}"
                            }

                            DropdownMenuItem(
                                text = {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Box(
                                            modifier = Modifier
                                                .size(28.dp)
                                                .background(indicatorColor, CircleShape),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Text(
                                                text = badgeText,
                                                color = Color.White,
                                                fontSize = if (mapScopeMode == MapScopeMode.TOTAL) 9.sp else 11.sp,
                                                fontWeight = FontWeight.Bold,
                                                maxLines = 1
                                            )
                                        }
                                        Spacer(Modifier.width(8.dp))
                                        Column {
                                            Text(
                                                text = itemTitle,
                                                style = MaterialTheme.typography.bodySmall,
                                                fontWeight = if (isChecked) FontWeight.Bold else FontWeight.Normal,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            Text(
                                                text = "${stg.distanceKm} km",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }
                                },
                                onClick = {
                                    if (mapScopeMode == MapScopeMode.TOTAL) {
                                        selectedDetailStage = stg
                                        val pts = GpxParser.deserializePoints(stg.gpxTrackJson).map { LatLng(it.lat, it.lon) }.ifEmpty {
                                            val sCoord = TownCoordinates.findCoordinates(stg.origin, context)
                                            val eCoord = TownCoordinates.findCoordinates(stg.destination, context)
                                            if (sCoord != null && eCoord != null) {
                                                listOf(LatLng(sCoord.first, sCoord.second), LatLng(eCoord.first, eCoord.second))
                                            } else emptyList()
                                        }
                                        if (pts.isNotEmpty()) {
                                            fitOsmPoints(osmMapViewRef, pts, animate = true)
                                        }
                                    } else {
                                        selectedStageIds = setOf(stg.id)
                                        selectedDetailStage = stg
                                    }
                                    showStagesDropdown = false
                                }
                            )
                        }
                    }
                }

                // Botón 2: Menú Desplegable con opciones "Este Camino" / "Este Viaje" y "Total Caminos" / "Total Viajes"
                Box(modifier = Modifier.weight(1.1f)) {
                    val currentScopeText = if (mapScopeMode == MapScopeMode.TOTAL) {
                        if (isTravel) tr("total_trips_scope", "Total Viajes") else tr("total_caminos_scope", "Total Caminos")
                    } else {
                        if (isTravel) tr("this_trip", "Este Viaje") else tr("this_camino", "Este Camino")
                    }

                    Button(
                        onClick = { showScopeDropdown = true },
                        colors = ButtonDefaults.buttonColors(containerColor = PilgrimYellow),
                        shape = RoundedCornerShape(10.dp),
                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 6.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("btn_map_control_todos")
                    ) {
                        Icon(
                            imageVector = if (mapScopeMode == MapScopeMode.TOTAL) Icons.Default.Public else Icons.Default.SelectAll,
                            contentDescription = null,
                            tint = CaminoBlueDark,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(
                            text = currentScopeText,
                            color = CaminoBlueDark,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1
                        )
                        Icon(
                            Icons.Default.ArrowDropDown,
                            contentDescription = null,
                            tint = CaminoBlueDark,
                            modifier = Modifier.size(16.dp)
                        )
                    }

                    DropdownMenu(
                        expanded = showScopeDropdown,
                        onDismissRequest = { showScopeDropdown = false },
                        modifier = Modifier
                            .width(180.dp)
                            .background(MaterialTheme.colorScheme.surface)
                    ) {
                        DropdownMenuItem(
                            text = {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(
                                        imageVector = if (isTravel) Icons.Default.Luggage else Icons.Default.Hiking,
                                        contentDescription = null,
                                        tint = if (mapScopeMode == MapScopeMode.CURRENT_CAMINO) CaminoBlue else MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(Modifier.width(8.dp))
                                    Text(
                                        text = if (isTravel) tr("this_trip", "Este Viaje") else tr("this_camino", "Este Camino"),
                                        fontWeight = if (mapScopeMode == MapScopeMode.CURRENT_CAMINO) FontWeight.Bold else FontWeight.Normal,
                                        color = if (mapScopeMode == MapScopeMode.CURRENT_CAMINO) CaminoBlue else MaterialTheme.colorScheme.onSurface
                                    )
                                }
                            },
                            onClick = {
                                mapScopeMode = MapScopeMode.CURRENT_CAMINO
                                isTotalHidden = false
                                selectedStageIds = sortedStages.map { it.id }.toSet()
                                selectedDetailStage = null
                                showScopeDropdown = false
                            }
                        )

                        DropdownMenuItem(
                            text = {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(
                                        imageVector = Icons.Default.Public,
                                        contentDescription = null,
                                        tint = if (mapScopeMode == MapScopeMode.TOTAL) CaminoBlue else MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(Modifier.width(8.dp))
                                    Text(
                                        text = if (isTravel) tr("total_trips_scope", "Total Viajes") else tr("total_caminos_scope", "Total Caminos"),
                                        fontWeight = if (mapScopeMode == MapScopeMode.TOTAL) FontWeight.Bold else FontWeight.Normal,
                                        color = if (mapScopeMode == MapScopeMode.TOTAL) CaminoBlue else MaterialTheme.colorScheme.onSurface
                                    )
                                }
                            },
                            onClick = {
                                mapScopeMode = MapScopeMode.TOTAL
                                isTotalHidden = false
                                selectedDetailStage = null
                                showScopeDropdown = false
                            }
                        )
                    }
                }

                // Botón 3: "Ocultar" (Oculta las líneas y puntos del mapa en Este Camino/Viaje o en Total Caminos/Viajes)
                OutlinedButton(
                    onClick = {
                        if (mapScopeMode == MapScopeMode.TOTAL) {
                            isTotalHidden = true
                        } else {
                            selectedStageIds = emptySet()
                        }
                        selectedDetailStage = null
                    },
                    shape = RoundedCornerShape(10.dp),
                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 6.dp),
                    modifier = Modifier
                        .weight(1.1f)
                        .testTag("btn_map_control_ocultar")
                ) {
                    Icon(Icons.Default.VisibilityOff, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(
                        text = if (isTravel) tr("hide_days", "Ocultar Días") else tr("hide_stages", "Ocultar Etapas"),
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1
                    )
                }
            }
        }
    }
}
