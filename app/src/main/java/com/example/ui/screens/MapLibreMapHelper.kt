package com.example.ui.screens

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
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
    ROADMAP("Callejero", "OpenFreeMap Liberty (claro/oscuro automático)"),
    DARK("Oscuro", "OpenFreeMap Modo Oscuro"),
    HYBRID("Satélite", "Satélite IGN PNOA + Sentinel-2 + etiquetas"),
    TERRAIN("Relieve", "OpenTopoMap + Senderos Camino"),
    OSM("OpenStreetMap", "OpenStreetMap estándar")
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
private const val LAYER_SOLID_ROUTES = "ultreia-routes-solid-layer"
private const val LAYER_DASHED_ROUTES = "ultreia-routes-dashed-layer"
private const val LAYER_MARKERS = "ultreia-markers-layer"

private const val OPENFREEMAP_LIBERTY_URL = "https://tiles.openfreemap.org/styles/liberty"
private const val OPENFREEMAP_DARK_URL = "https://tiles.openfreemap.org/styles/dark"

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

fun buildMapStyleForLayer(layer: MapLayerType, isDarkTheme: Boolean): Style.Builder {
    return when (layer) {
        MapLayerType.ROADMAP -> {
            val url = if (isDarkTheme) OPENFREEMAP_DARK_URL else OPENFREEMAP_LIBERTY_URL
            Style.Builder().fromUri(url)
        }
        MapLayerType.DARK -> Style.Builder().fromUri(OPENFREEMAP_DARK_URL)
        MapLayerType.HYBRID -> Style.Builder().fromJson(buildSatelliteStyleJson())
        MapLayerType.TERRAIN -> Style.Builder().fromJson(buildTopoHikingStyleJson())
        MapLayerType.OSM -> Style.Builder().fromJson(
            buildSimpleRasterStyleJson(
                sourceId = "osm-mapnik-src",
                layerId = "osm-mapnik-layer",
                tileUrl = "https://tile.openstreetmap.org/{z}/{x}/{y}.png",
                maxZoom = 19,
                attribution = "© OpenStreetMap contributors"
            )
        )
    }
}

fun getAttributionTextForLayer(layer: MapLayerType, isDarkTheme: Boolean): String {
    return when (layer) {
        MapLayerType.ROADMAP -> if (isDarkTheme) {
            "OpenFreeMap (Oscuro) © OpenMapTiles · Datos © OpenStreetMap"
        } else {
            "OpenFreeMap © OpenMapTiles · Datos © OpenStreetMap"
        }
        MapLayerType.DARK -> "OpenFreeMap (Oscuro) © OpenMapTiles · Datos © OpenStreetMap"
        MapLayerType.HYBRID -> "© Sistema Cartográfico Nacional (scne.es) IGN PNOA · Sentinel-2 EOX (CC BY 4.0) · © CARTO · © OpenStreetMap"
        MapLayerType.TERRAIN -> "© OpenStreetMap, SRTM · © OpenTopoMap (CC BY-SA) · Waymarked Trails"
        MapLayerType.OSM -> "© OpenStreetMap contributors (ODbL)"
    }
}

private fun buildSatelliteStyleJson(): String {
    return """
    {
      "version": 8,
      "name": "Ultreia Satellite Hybrid",
      "sources": {
        "eox-s2cloudless": {
          "type": "raster",
          "tiles": [
            "https://tiles.maps.eox.at/wmts/1.0.0/s2cloudless-2024_3857/default/g/{z}/{y}/{x}.jpg"
          ],
          "tileSize": 256,
          "minzoom": 0,
          "maxzoom": 14,
          "attribution": "Sentinel-2 cloudless by EOX IT Services GmbH (CC BY 4.0)"
        },
        "ign-pnoa": {
          "type": "raster",
          "tiles": [
            "https://www.ign.es/wmts/pnoa-ma?SERVICE=WMTS&REQUEST=GetTile&VERSION=1.0.0&LAYER=OI.OrthoimageCoverage&STYLE=default&FORMAT=image/jpeg&TILEMATRIXSET=GoogleMapsCompatible&TILEMATRIX={z}&TILEROW={y}&TILECOL={x}"
          ],
          "tileSize": 256,
          "minzoom": 0,
          "maxzoom": 20,
          "bounds": [-18.5, 27.4, 4.5, 43.9],
          "attribution": "© Sistema Cartográfico Nacional (scne.es) · IGN PNOA (CC BY 4.0)"
        },
        "waymarked-hiking": {
          "type": "raster",
          "tiles": [
            "https://tile.waymarkedtrails.org/hiking/{z}/{x}/{y}.png"
          ],
          "tileSize": 256,
          "minzoom": 0,
          "maxzoom": 18
        },
        "carto-labels": {
          "type": "raster",
          "tiles": [
            "https://basemaps.cartocdn.com/rastertiles/voyager_only_labels/{z}/{x}/{y}.png"
          ],
          "tileSize": 256,
          "minzoom": 0,
          "maxzoom": 19
        }
      },
      "layers": [
        {
          "id": "eox-s2cloudless-layer",
          "type": "raster",
          "source": "eox-s2cloudless",
          "minzoom": 0,
          "maxzoom": 22
        },
        {
          "id": "ign-pnoa-layer",
          "type": "raster",
          "source": "ign-pnoa",
          "minzoom": 0,
          "maxzoom": 22
        },
        {
          "id": "waymarked-hiking-layer",
          "type": "raster",
          "source": "waymarked-hiking",
          "minzoom": 0,
          "maxzoom": 22
        },
        {
          "id": "carto-labels-layer",
          "type": "raster",
          "source": "carto-labels",
          "minzoom": 0,
          "maxzoom": 22
        }
      ]
    }
    """.trimIndent()
}

private fun buildTopoHikingStyleJson(): String {
    return """
    {
      "version": 8,
      "name": "Ultreia Topo Hiking",
      "sources": {
        "opentopomap-src": {
          "type": "raster",
          "tiles": ["https://tile.opentopomap.org/{z}/{x}/{y}.png"],
          "tileSize": 256,
          "minzoom": 0,
          "maxzoom": 17
        },
        "waymarked-hiking": {
          "type": "raster",
          "tiles": ["https://tile.waymarkedtrails.org/hiking/{z}/{x}/{y}.png"],
          "tileSize": 256,
          "minzoom": 0,
          "maxzoom": 18
        }
      },
      "layers": [
        {
          "id": "opentopomap-layer",
          "type": "raster",
          "source": "opentopomap-src",
          "minzoom": 0,
          "maxzoom": 22
        },
        {
          "id": "waymarked-hiking-layer",
          "type": "raster",
          "source": "waymarked-hiking",
          "minzoom": 0,
          "maxzoom": 22
        }
      ]
    }
    """.trimIndent()
}

private fun buildSimpleRasterStyleJson(
    sourceId: String,
    layerId: String,
    tileUrl: String,
    maxZoom: Int,
    attribution: String
): String {
    return """
    {
      "version": 8,
      "sources": {
        "$sourceId": {
          "type": "raster",
          "tiles": ["$tileUrl"],
          "tileSize": 256,
          "minzoom": 0,
          "maxzoom": $maxZoom,
          "attribution": "$attribution"
        }
      },
      "layers": [
        {
          "id": "$layerId",
          "type": "raster",
          "source": "$sourceId",
          "minzoom": 0,
          "maxzoom": 22
        }
      ]
    }
    """.trimIndent()
}

fun applyMapOverlaysToStyle(
    context: Context,
    style: Style,
    items: List<MapLibreStageItem>,
    strokeWidthPx: Float
) {
    if (!style.isFullyLoaded) return

    // Limpiar capas y fuentes anteriores si existen
    listOf(LAYER_MARKERS, LAYER_DASHED_ROUTES, LAYER_SOLID_ROUTES).forEach { id ->
        if (style.getLayer(id) != null) style.removeLayer(id)
    }
    listOf(SRC_MARKERS, SRC_DASHED_ROUTES, SRC_SOLID_ROUTES).forEach { id ->
        if (style.getSource(id) != null) style.removeSource(id)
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

    val solidLayer = LineLayer(LAYER_SOLID_ROUTES, SRC_SOLID_ROUTES).withProperties(
        PropertyFactory.lineColor(Expression.get("color")),
        PropertyFactory.lineWidth(strokeWidthPx),
        PropertyFactory.lineCap(Property.LINE_CAP_ROUND),
        PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND)
    )
    style.addLayer(solidLayer)

    val dashedLayer = LineLayer(LAYER_DASHED_ROUTES, SRC_DASHED_ROUTES).withProperties(
        PropertyFactory.lineColor(Expression.get("color")),
        PropertyFactory.lineWidth(3.2f),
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
