package com.example.ui.screens

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path as AndroidPath
import android.graphics.RectF
import android.graphics.drawable.BitmapDrawable
import android.location.LocationManager
import android.widget.Toast
import androidx.core.content.ContextCompat
import com.example.data.model.StageEntity
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.geometry.LatLngBounds
import org.maplibre.android.location.LocationComponentActivationOptions
import org.maplibre.android.location.modes.CameraMode
import org.maplibre.android.location.modes.RenderMode
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.Style
import org.maplibre.android.style.expressions.Expression
import org.maplibre.android.style.layers.BackgroundLayer
import org.maplibre.android.style.layers.FillLayer
import org.maplibre.android.style.layers.LineLayer
import org.maplibre.android.style.layers.Property
import org.maplibre.android.style.layers.PropertyFactory
import org.maplibre.android.style.layers.SymbolLayer
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.geojson.Feature
import org.maplibre.geojson.FeatureCollection
import org.maplibre.geojson.LineString
import org.maplibre.geojson.Point

enum class MapLayerType(val label: String, val iconDescription: String) {
    ROADMAP("Callejero", "OpenFreeMap Liberty (estilo claro)"),
    IGN_BASE("Callejero IGN", "Mapa callejero IGN España (alta fiabilidad)"),
    HYBRID("Satélite", "Satélite España (IGN), Francia (Géoplateforme) y Portugal (DGT)"),
    TERRAIN("Relieve", "OpenFreeMap con relieve y senderos")
}

data class MapLibreStageItem(
    val stage: StageEntity,
    val points: List<LatLng>,
    val hasGpx: Boolean,
    val colorHex: String,
    val caminoName: String
)

private const val SRC_SOLID_ROUTES = "ultreia-routes-solid-src"
private const val SRC_DASHED_ROUTES = "ultreia-routes-dashed-src"
private const val SRC_MARKERS = "ultreia-markers-src"
private const val LAYER_SOLID_CASING = "ultreia-routes-casing-layer"
private const val LAYER_SOLID_ROUTES = "ultreia-routes-solid-layer"
private const val LAYER_ROUTE_ARROWS = "ultreia-routes-arrows-layer"
private const val LAYER_DASHED_ROUTES = "ultreia-routes-dashed-layer"
private const val LAYER_MARKERS = "ultreia-markers-layer"
private const val IMG_DIRECTION_ARROW = "ultreia_direction_arrow"

private const val OPENFREEMAP_LIBERTY_URL = "https://tiles.openfreemap.org/styles/liberty"
private const val OPENFREEMAP_DARK_URL = "https://tiles.openfreemap.org/styles/dark"

fun isPointInSatSupportedCountries(lat: Double, lon: Double): Boolean {
    // España (península + Baleares + Canarias)
    val inSpainMain = lat in 35.8..43.9 && lon in -9.4..4.5
    val inCanarias = lat in 27.4..29.6 && lon in -18.5..-13.2
    // Francia metropolitana
    val inFrance = lat in 41.3..51.2 && lon in -5.2..9.7
    // Portugal continental
    val inPortugal = lat in 36.9..42.2 && lon in -9.6..-6.1
    return inSpainMain || inCanarias || inFrance || inPortugal
}

fun arePointsInSatSupportedCountries(points: List<LatLng>): Boolean {
    if (points.isEmpty()) return true
    return points.any { isPointInSatSupportedCountries(it.latitude, it.longitude) }
}

fun buildLocalFallbackStyle(isDarkTheme: Boolean): Style.Builder {
    val bgHex = if (isDarkTheme) "#161B22" else "#E9EEF4"
    val json = """
    {
      "version": 8,
      "name": "Ultreia Local Fallback",
      "sources": {},
      "layers": [
        {
          "id": "ultreia-local-bg",
          "type": "background",
          "paint": {
            "background-color": "$bgHex"
          }
        }
      ]
    }
    """.trimIndent()
    return Style.Builder().fromJson(json)
}

fun buildMapStyleForLayer(layer: MapLayerType, isDarkTheme: Boolean = false): Style.Builder {
    return when (layer) {
        MapLayerType.ROADMAP -> Style.Builder().fromUri(OPENFREEMAP_LIBERTY_URL)
        MapLayerType.IGN_BASE -> Style.Builder().fromJson(buildIgnBaseStyleJson())
        MapLayerType.HYBRID -> Style.Builder().fromJson(buildSatelliteStyleJson())
        MapLayerType.TERRAIN -> Style.Builder().fromUri(OPENFREEMAP_LIBERTY_URL)
    }
}

fun getAttributionTextForLayer(layer: MapLayerType, isDarkTheme: Boolean = false): String {
    return when (layer) {
        MapLayerType.ROADMAP -> "Geoapify © OpenMapTiles · Datos © OpenStreetMap"
        MapLayerType.IGN_BASE -> "© Sistema Cartográfico Nacional (scne.es) · IGN Base (CC BY 4.0)"
        MapLayerType.HYBRID -> "© Sistema Cartográfico Nacional (scne.es) IGN PNOA · © IGN France Géoplateforme · © DGT/SNIG Portugal"
        MapLayerType.TERRAIN -> "© Sistema Cartográfico Nacional (scne.es) IGN MTN · Geoapify © OpenStreetMap"
    }
}

private fun buildIgnBaseStyleJson(): String {
    return """
    {
      "version": 8,
      "name": "Ultreia IGN Base España",
      "sources": {
        "ign-base-todo": {
          "type": "raster",
          "tiles": [
            "https://www.ign.es/wmts/ign-base?SERVICE=WMTS&REQUEST=GetTile&VERSION=1.0.0&LAYER=IGNBaseTodo&STYLE=default&FORMAT=image/png&TILEMATRIXSET=GoogleMapsCompatible&TILEMATRIX={z}&TILEROW={y}&TILECOL={x}"
          ],
          "tileSize": 256,
          "minzoom": 0,
          "maxzoom": 20,
          "attribution": "© Sistema Cartográfico Nacional (scne.es) · IGN Base (CC BY 4.0)"
        }
      },
      "layers": [
        {
          "id": "ign-base-bg",
          "type": "background",
          "paint": { "background-color": "#F1F3F4" }
        },
        {
          "id": "ign-base-layer",
          "type": "raster",
          "source": "ign-base-todo",
          "minzoom": 0,
          "maxzoom": 22
        }
      ]
    }
    """.trimIndent()
}

/**
 * Satélite gratuito y seguro para publicar SOLO en España (IGN PNOA), Francia (Géoplateforme) y Portugal (DGT/SNIG).
 * Las zonas se apilan con sus límites exactos para cubrir rutas transfronterizas sin huecos.
 */
private fun buildSatelliteStyleJson(): String {
    return """
    {
      "version": 8,
      "name": "Ultreia Satellite ES-FR-PT",
      "sources": {
        "ign-fr-geoplateforme": {
          "type": "raster",
          "tiles": [
            "https://data.geopf.fr/wmts?SERVICE=WMTS&REQUEST=GetTile&VERSION=1.0.0&LAYER=ORTHOIMAGERY.ORTHOPHOTOS&STYLE=normal&TILEMATRIXSET=PM&TILEMATRIX={z}&TILEROW={y}&TILECOL={x}&FORMAT=image/jpeg"
          ],
          "tileSize": 256,
          "minzoom": 0,
          "maxzoom": 19,
          "bounds": [-5.2, 41.3, 9.7, 51.2],
          "attribution": "© IGN France / Géoplateforme"
        },
        "dgt-pt-ortos": {
          "type": "raster",
          "tiles": [
            "https://cartografia.dgterritorio.gov.pt/wms/ortos2021?SERVICE=WMS&VERSION=1.3.0&REQUEST=GetMap&LAYERS=Ortos2021&STYLES=&FORMAT=image/jpeg&CRS=EPSG:3857&BBOX={bbox-epsg-3857}&WIDTH=256&HEIGHT=256"
          ],
          "tileSize": 256,
          "minzoom": 0,
          "maxzoom": 19,
          "bounds": [-9.6, 36.9, -6.1, 42.2],
          "attribution": "© Direção-Geral do Território (DGT/SNIG)"
        },
        "ign-es-pnoa-peninsula": {
          "type": "raster",
          "tiles": [
            "https://www.ign.es/wmts/pnoa-ma?SERVICE=WMTS&REQUEST=GetTile&VERSION=1.0.0&LAYER=OI.OrthoimageCoverage&STYLE=default&FORMAT=image/jpeg&TILEMATRIXSET=GoogleMapsCompatible&TILEMATRIX={z}&TILEROW={y}&TILECOL={x}"
          ],
          "tileSize": 256,
          "minzoom": 0,
          "maxzoom": 20,
          "bounds": [-9.4, 35.8, 4.5, 43.9],
          "attribution": "© Sistema Cartográfico Nacional (scne.es) · IGN PNOA"
        },
        "ign-es-pnoa-canarias": {
          "type": "raster",
          "tiles": [
            "https://www.ign.es/wmts/pnoa-ma?SERVICE=WMTS&REQUEST=GetTile&VERSION=1.0.0&LAYER=OI.OrthoimageCoverage&STYLE=default&FORMAT=image/jpeg&TILEMATRIXSET=GoogleMapsCompatible&TILEMATRIX={z}&TILEROW={y}&TILECOL={x}"
          ],
          "tileSize": 256,
          "minzoom": 0,
          "maxzoom": 20,
          "bounds": [-18.5, 27.4, -13.2, 29.6],
          "attribution": "© Sistema Cartográfico Nacional (scne.es) · IGN PNOA"
        }
      },
      "layers": [
        {
          "id": "sat-bg",
          "type": "background",
          "paint": { "background-color": "#1E293B" }
        },
        {
          "id": "ign-fr-layer",
          "type": "raster",
          "source": "ign-fr-geoplateforme",
          "minzoom": 0,
          "maxzoom": 22
        },
        {
          "id": "dgt-pt-layer",
          "type": "raster",
          "source": "dgt-pt-ortos",
          "minzoom": 0,
          "maxzoom": 22
        },
        {
          "id": "ign-es-peninsula-layer",
          "type": "raster",
          "source": "ign-es-pnoa-peninsula",
          "minzoom": 0,
          "maxzoom": 22
        },
        {
          "id": "ign-es-canarias-layer",
          "type": "raster",
          "source": "ign-es-pnoa-canarias",
          "minzoom": 0,
          "maxzoom": 22
        }
      ]
    }
    """.trimIndent()
}

/**
 * Personaliza el estilo OpenFreeMap (Liberty / Dark) para acercarlo al aspecto de Google Maps
 * (carreteras amarillas/blancas, parques verdes, agua azul) y aplica los interruptores de Etiquetas y Senderos.
 */
fun customizeOpenFreeMapStyle(
    style: Style,
    layer: MapLayerType,
    isDarkTheme: Boolean,
    showLabels: Boolean,
    showTrails: Boolean
) {
    if (!style.isFullyLoaded) return
    val isDark = false
    try {

    for (styleLayer in style.layers) {
        val id = styleLayer.id.lowercase()
        if (id.startsWith("ultreia-")) continue

        // Etiquetas activables
        if (styleLayer is SymbolLayer) {
            styleLayer.setProperties(
                PropertyFactory.visibility(if (showLabels) Property.VISIBLE else Property.NONE)
            )
            continue
        }

        // Senderos / caminos activables y resaltados en Relieve
        if (id.contains("path") || id.contains("track") || id.contains("pedestrian") || id.contains("footway")) {
            if (styleLayer is LineLayer) {
                styleLayer.setProperties(
                    PropertyFactory.visibility(if (showTrails) Property.VISIBLE else Property.NONE)
                )
                if (layer == MapLayerType.TERRAIN) {
                    styleLayer.setProperties(
                        PropertyFactory.lineColor("#B45309"),
                        PropertyFactory.lineWidth(2.0f)
                    )
                }
            }
            continue
        }

        // Paleta cercana a Google Maps en modo claro (Callejero / Relieve)
        if (!isDark) {
            when {
                id == "background" && styleLayer is BackgroundLayer -> {
                    styleLayer.setProperties(
                        PropertyFactory.backgroundColor(if (layer == MapLayerType.TERRAIN) "#EFECE2" else "#F1F3F4")
                    )
                }
                id.contains("water") && styleLayer is FillLayer -> {
                    styleLayer.setProperties(PropertyFactory.fillColor("#93C5FD"))
                }
                (id.contains("park") || id.contains("grass") || id.contains("forest") || id.contains("wood")) && styleLayer is FillLayer -> {
                    styleLayer.setProperties(
                        PropertyFactory.fillColor(if (id.contains("forest") || id.contains("wood")) "#BBF7D0" else "#C8E6C9")
                    )
                }
                (id.contains("motorway") || id.contains("trunk")) && styleLayer is LineLayer -> {
                    styleLayer.setProperties(PropertyFactory.lineColor("#FACC15"))
                }
                (id.contains("primary") || id.contains("secondary")) && styleLayer is LineLayer -> {
                    styleLayer.setProperties(PropertyFactory.lineColor("#FDE68A"))
                }
            }
        }
    }
    } catch (_: Exception) {}
}

fun applyMapOverlaysToStyle(
    context: Context,
    style: Style,
    items: List<MapLibreStageItem>,
    strokeWidthPx: Float
) {
    if (!style.isFullyLoaded) return

    // Limpiar capas y fuentes anteriores si existen
    listOf(
        LAYER_MARKERS,
        LAYER_ROUTE_ARROWS,
        LAYER_DASHED_ROUTES,
        LAYER_SOLID_ROUTES,
        LAYER_SOLID_CASING
    ).forEach { id ->
        if (style.getLayer(id) != null) style.removeLayer(id)
    }
    listOf(SRC_MARKERS, SRC_DASHED_ROUTES, SRC_SOLID_ROUTES).forEach { id ->
        if (style.getSource(id) != null) style.removeSource(id)
    }

    if (style.getImage(IMG_DIRECTION_ARROW) == null) {
        style.addImage(IMG_DIRECTION_ARROW, createDirectionArrowBitmap())
    }

    val solidFeatures = mutableListOf<Feature>()
    val dashedFeatures = mutableListOf<Feature>()
    val markerFeatures = mutableListOf<Feature>()

    for (item in items) {
        if (item.points.size < 2) continue

        val coords = item.points.map { Point.fromLngLat(it.longitude, it.latitude) }
        val lineFeature = Feature.fromGeometry(LineString.fromLngLats(coords)).apply {
            addNumberProperty("stageId", item.stage.id)
            addStringProperty("color", item.colorHex)
        }
        if (item.hasGpx) {
            solidFeatures.add(lineFeature)
        } else {
            dashedFeatures.add(lineFeature)
        }

        val startPt = item.points.first()
        val endPt = item.points.last()

        val startIconId = "ultreia_marker_${item.stage.dayNumber}_${item.colorHex}_start"
        val endIconId = "ultreia_marker_${item.stage.dayNumber}_${item.colorHex}_end"

        if (style.getImage(startIconId) == null) {
            drawableToBitmap(
                createStageMarkerDrawable(context, item.stage.dayNumber, item.colorHex, isDestination = false)
            )?.let { bmp -> style.addImage(startIconId, bmp) }
        }
        if (style.getImage(endIconId) == null) {
            drawableToBitmap(
                createStageMarkerDrawable(context, item.stage.dayNumber, item.colorHex, isDestination = true)
            )?.let { bmp -> style.addImage(endIconId, bmp) }
        }

        markerFeatures.add(
            Feature.fromGeometry(Point.fromLngLat(startPt.longitude, startPt.latitude)).apply {
                addNumberProperty("stageId", item.stage.id)
                addStringProperty("iconId", startIconId)
            }
        )
        markerFeatures.add(
            Feature.fromGeometry(Point.fromLngLat(endPt.longitude, endPt.latitude)).apply {
                addNumberProperty("stageId", item.stage.id)
                addStringProperty("iconId", endIconId)
            }
        )
    }

    style.addSource(GeoJsonSource(SRC_SOLID_ROUTES, FeatureCollection.fromFeatures(solidFeatures)))
    style.addSource(GeoJsonSource(SRC_DASHED_ROUTES, FeatureCollection.fromFeatures(dashedFeatures)))
    style.addSource(GeoJsonSource(SRC_MARKERS, FeatureCollection.fromFeatures(markerFeatures)))

    // Borde blanco grueso para destacar sobre callejero y satélite
    val casingLayer = LineLayer(LAYER_SOLID_CASING, SRC_SOLID_ROUTES).withProperties(
        PropertyFactory.lineColor("#FFFFFF"),
        PropertyFactory.lineWidth(strokeWidthPx + 4.0f),
        PropertyFactory.lineCap(Property.LINE_CAP_ROUND),
        PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND)
    )
    style.addLayer(casingLayer)

    val solidLayer = LineLayer(LAYER_SOLID_ROUTES, SRC_SOLID_ROUTES).withProperties(
        PropertyFactory.lineColor(Expression.get("color")),
        PropertyFactory.lineWidth(strokeWidthPx),
        PropertyFactory.lineCap(Property.LINE_CAP_ROUND),
        PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND)
    )
    style.addLayer(solidLayer)

    // Flechas de dirección a lo largo del recorrido GPX
    val arrowLayer = SymbolLayer(LAYER_ROUTE_ARROWS, SRC_SOLID_ROUTES).withProperties(
        PropertyFactory.symbolPlacement(Property.SYMBOL_PLACEMENT_LINE),
        PropertyFactory.symbolSpacing(95f),
        PropertyFactory.iconImage(IMG_DIRECTION_ARROW),
        PropertyFactory.iconSize(0.75f),
        PropertyFactory.iconAllowOverlap(false),
        PropertyFactory.iconIgnorePlacement(false)
    )
    style.addLayer(arrowLayer)

    val dashedLayer = LineLayer(LAYER_DASHED_ROUTES, SRC_DASHED_ROUTES).withProperties(
        PropertyFactory.lineColor(Expression.get("color")),
        PropertyFactory.lineWidth(3.4f),
        PropertyFactory.lineDasharray(arrayOf(2.5f, 1.8f)),
        PropertyFactory.lineCap(Property.LINE_CAP_ROUND),
        PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND)
    )
    style.addLayer(dashedLayer)

    val markerLayer = SymbolLayer(LAYER_MARKERS, SRC_MARKERS).withProperties(
        PropertyFactory.iconImage(Expression.get("iconId")),
        PropertyFactory.iconAllowOverlap(true),
        PropertyFactory.iconIgnorePlacement(true),
        PropertyFactory.iconAnchor(Property.ICON_ANCHOR_CENTER)
    )
    style.addLayer(markerLayer)
}

private fun createDirectionArrowBitmap(): Bitmap {
    val size = 28
    val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bmp)
    val path = AndroidPath().apply {
        moveTo(8f, 6f)
        lineTo(22f, 14f)
        lineTo(8f, 22f)
        lineTo(12f, 14f)
        close()
    }
    val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 3f
        color = android.graphics.Color.WHITE
    }
    val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = android.graphics.Color.rgb(15, 23, 42)
    }
    canvas.drawPath(path, strokePaint)
    canvas.drawPath(path, fillPaint)
    return bmp
}

private fun drawableToBitmap(drawable: android.graphics.drawable.Drawable): Bitmap? {
    if (drawable is BitmapDrawable && drawable.bitmap != null) {
        return drawable.bitmap
    }
    val w = drawable.intrinsicWidth.coerceAtLeast(1)
    val h = drawable.intrinsicHeight.coerceAtLeast(1)
    val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    drawable.setBounds(0, 0, canvas.width, canvas.height)
    drawable.draw(canvas)
    return bitmap
}

fun findClickedStage(
    map: MapLibreMap,
    latLng: LatLng,
    stageLookup: Map<Long, StageEntity>
): StageEntity? {
    val screenPoint = map.projection.toScreenLocation(latLng)
    val hitBox = RectF(
        screenPoint.x - 28f,
        screenPoint.y - 28f,
        screenPoint.x + 28f,
        screenPoint.y + 28f
    )
    val features = map.queryRenderedFeatures(
        hitBox,
        LAYER_MARKERS,
        LAYER_SOLID_ROUTES,
        LAYER_DASHED_ROUTES
    )
    for (feature in features) {
        val prop = feature.getNumberProperty("stageId")
        if (prop != null) {
            val stg = stageLookup[prop.toLong()]
            if (stg != null) return stg
        }
    }
    return null
}

fun fitMapToPoints(
    map: MapLibreMap,
    points: List<LatLng>,
    paddingLeft: Int = 80,
    paddingTop: Int = 280,
    paddingRight: Int = 80,
    paddingBottom: Int = 220,
    animate: Boolean = true
) {
    if (points.isEmpty()) return
    if (points.size == 1) {
        val update = CameraUpdateFactory.newLatLngZoom(points.first(), 13.0)
        if (animate) map.animateCamera(update) else map.moveCamera(update)
        return
    }
    try {
        val builder = LatLngBounds.Builder()
        points.forEach { builder.include(it) }
        val bounds = builder.build()
        val update = CameraUpdateFactory.newLatLngBounds(
            bounds,
            paddingLeft,
            paddingTop,
            paddingRight,
            paddingBottom
        )
        if (animate) map.animateCamera(update, 600) else map.moveCamera(update)
    } catch (_: Exception) {
        val first = points.first()
        map.moveCamera(CameraUpdateFactory.newLatLngZoom(first, 11.0))
    }
}

fun enableMapLibreLocation(context: Context, map: MapLibreMap, style: Style) {
    val hasFine = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
    val hasCoarse = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
    if (!hasFine && !hasCoarse) return
    if (!style.isFullyLoaded) return

    try {
        val locationComponent = map.locationComponent
        if (!locationComponent.isLocationComponentActivated) {
            locationComponent.activateLocationComponent(
                LocationComponentActivationOptions.builder(context, style).build()
            )
        }
        locationComponent.isLocationComponentEnabled = true
        locationComponent.cameraMode = CameraMode.NONE
        locationComponent.renderMode = RenderMode.COMPASS
    } catch (_: SecurityException) {
        // Ignorado si se revoca el permiso en tiempo de ejecución
    } catch (_: Exception) {
        // Ignorado si el estilo aún se está cargando
    }
}

fun centerMapLibreOnUser(context: Context, map: MapLibreMap?) {
    val mapLibre = map ?: return
    try {
        val locComp = mapLibre.locationComponent
        val lastCompLoc = if (locComp.isLocationComponentActivated) locComp.lastKnownLocation else null
        if (lastCompLoc != null) {
            mapLibre.animateCamera(
                CameraUpdateFactory.newLatLngZoom(
                    LatLng(lastCompLoc.latitude, lastCompLoc.longitude),
                    15.0
                ),
                600
            )
            return
        }
        val locManager = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager
        val lastGps = locManager?.getLastKnownLocation(LocationManager.GPS_PROVIDER)
        val lastNet = locManager?.getLastKnownLocation(LocationManager.NETWORK_PROVIDER)
        val best = lastGps ?: lastNet
        if (best != null) {
            mapLibre.animateCamera(
                CameraUpdateFactory.newLatLngZoom(LatLng(best.latitude, best.longitude), 15.0),
                600
            )
        } else {
            Toast.makeText(context, "Obteniendo posición GPS...", Toast.LENGTH_SHORT).show()
        }
    } catch (_: SecurityException) {
        Toast.makeText(context, "Permiso de ubicación no disponible", Toast.LENGTH_SHORT).show()
    }
}
