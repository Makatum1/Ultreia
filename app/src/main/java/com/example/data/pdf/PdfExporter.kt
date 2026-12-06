package com.example.data.pdf

import android.content.Context
import android.content.Intent
import android.graphics.*
import android.graphics.pdf.PdfDocument
import android.net.Uri
import androidx.core.content.FileProvider
import com.example.R
import com.example.data.gpx.GpxParser
import com.example.data.model.AccommodationEntity
import com.example.data.model.AgendaItem
import com.example.data.model.AttachedFile
import com.example.data.model.CaminoEntity
import com.example.data.model.StageEntity
import com.example.data.model.VivenciaItem
import com.example.data.repository.CaminoRepository
import com.example.data.sample.PredefinedRoutesData
import com.example.ui.settings.AppStrings
import com.example.ui.settings.LanguageMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.ConcurrentHashMap

object PdfExporter {

    private const val PAGE_WIDTH = 595 // Standard A4 width in points
    private const val PAGE_HEIGHT = 842 // Standard A4 height in points
    private const val LANDSCAPE_WIDTH = 842 // Standard A4 landscape width in points
    private const val LANDSCAPE_HEIGHT = 595 // Standard A4 landscape height in points
    private const val MARGIN = 40f

    // Official Travel Guide Luxury Editorial Palette
    private val COLOR_HEADER_BG = Color.parseColor("#1C4B64") // Azul oscuro exacto de marca
    private val COLOR_NAVY = Color.parseColor("#1C4B64")
    private val COLOR_NAVY_LIGHT = Color.rgb(38, 92, 122)
    private val COLOR_GOLD = Color.rgb(245, 178, 30)
    private val COLOR_GOLD_DARK = Color.rgb(194, 120, 3)
    private val COLOR_GOLD_LIGHT = Color.rgb(254, 243, 199)
    private val COLOR_EMERALD = Color.rgb(22, 163, 74)
    private val COLOR_EMERALD_BG = Color.rgb(240, 253, 244)
    private val COLOR_EMERALD_BORDER = Color.rgb(187, 247, 208)
    private val COLOR_AMBER = Color.rgb(217, 119, 6)
    private val COLOR_AMBER_BG = Color.rgb(255, 247, 237)
    private val COLOR_AMBER_BORDER = Color.rgb(254, 215, 170)
    private val COLOR_BLUE = Color.rgb(37, 99, 235)
    private val COLOR_BLUE_BG = Color.rgb(239, 246, 255)
    private val COLOR_BLUE_BORDER = Color.rgb(191, 219, 254)
    private val COLOR_SLATE = Color.rgb(15, 23, 42)
    private val COLOR_MUTED = Color.rgb(100, 116, 139)
    private val COLOR_CARD_BG = Color.rgb(248, 250, 252)
    private val COLOR_CARD_BORDER = Color.rgb(226, 232, 240)
    private val COLOR_DIVIDER = Color.rgb(238, 242, 246)
    private val COLOR_WARM_BG = Color.rgb(255, 253, 247)
    private val COLOR_WARM_BORDER = Color.rgb(243, 230, 200)
    private val COLOR_ORANGE = Color.rgb(249, 115, 22)
    private val COLOR_RED = Color.rgb(220, 38, 38)

    private fun tr(key: String, languageMode: LanguageMode): String = AppStrings.get(key, languageMode)

    private fun pdfTypeface(bold: Boolean = false): Typeface =
        Typeface.create(Typeface.SANS_SERIF, if (bold) Typeface.BOLD else Typeface.NORMAL)

    suspend fun generateAndSharePdf(
        context: Context,
        camino: CaminoEntity,
        stages: List<StageEntity>,
        repository: CaminoRepository,
        languageMode: LanguageMode = LanguageMode.ES
    ): File? = withContext(Dispatchers.IO) {
        val pdfDocument = PdfDocument()

        try {
            var pageNumber = 1

            // ---------------- PORTADA COMPLETA DEDICADA (PÁGINA 1) ----------------
            // Si el usuario ha seleccionado una imagen de portada, se genera como página 1
            if (!camino.coverPhotoUri.isNullOrBlank()) {
                val coverBmp = loadBitmapFromUri(context, camino.coverPhotoUri)
                if (coverBmp != null) {
                    val pageInfoCover = PdfDocument.PageInfo.Builder(PAGE_WIDTH, PAGE_HEIGHT, pageNumber).create()
                    val pageCover = pdfDocument.startPage(pageInfoCover)
                    drawFullCoverPage(context, pageCover.canvas, camino, stages, coverBmp, languageMode)
                    pdfDocument.finishPage(pageCover)
                    coverBmp.recycle()
                    pageNumber++
                }
            }

            // ---------------- RESUMEN GENERAL E ITINERARIO ----------------
            val pageInfo1 = PdfDocument.PageInfo.Builder(PAGE_WIDTH, PAGE_HEIGHT, pageNumber).create()
            val page1 = pdfDocument.startPage(pageInfo1)
            val canvas1 = page1.canvas
            val mapDrawnOnCover = drawCoverPage(context, canvas1, camino, stages, repository, pageNumber, languageMode)
            pdfDocument.finishPage(page1)
            pageNumber++

            // Si el mapa general no cupo en la portada por exceso de etapas (y hay algún GPX), crear página 2 dedicada al mapa
            val hasAnyGpxStage = stages.any { it.distanceKm > 0.0 && GpxParser.deserializePoints(it.gpxTrackJson).size >= 2 }
            if (!mapDrawnOnCover && hasAnyGpxStage) {
                val pageInfoMap = PdfDocument.PageInfo.Builder(PAGE_WIDTH, PAGE_HEIGHT, pageNumber).create()
                val pageMap = pdfDocument.startPage(pageInfoMap)
                drawFullPageMap(context, pageMap.canvas, camino, stages, pageNumber, languageMode)
                pdfDocument.finishPage(pageMap)
                pageNumber++
            }

            // ---------------- PAGES 2+: ETAPAS Y VIVENCIAS ----------------
            val allAccommodations = repository.getAllAccommodationsForCaminoOnce(camino.id)
            val accMap = allAccommodations.groupBy { it.stageId }

            for (stage in stages) {
                val accommodations = accMap[stage.id] ?: emptyList()
                pageNumber = drawStagePages(context, pdfDocument, pageNumber, camino, stage, accommodations, repository, languageMode)
                pageNumber = appendStageExpensePdfPages(context, pdfDocument, pageNumber, camino, stage, languageMode)
            }

            // Write to file
            val outputDir = File(context.cacheDir, "shared_docs")
            if (!outputDir.exists()) outputDir.mkdirs()

            val cleanTitle = camino.title.trim().replace(Regex("[\\\\/:*?\"<>|]"), "_").replace(Regex("\\s+"), " ")
            val pdfFile = File(outputDir, "Guía - $cleanTitle.pdf")
            val fos = FileOutputStream(pdfFile)
            pdfDocument.writeTo(fos)
            fos.close()
            pdfDocument.close()

            // Open share intent
            withContext(Dispatchers.Main) {
                sharePdfFile(context, pdfFile, camino.title, camino.isTravelGuide)
            }

            pdfFile
        } catch (satEx: PdfSatelliteUnavailableException) {
            withContext(Dispatchers.Main) {
                android.widget.Toast.makeText(
                    context,
                    satEx.message ?: "Sin conexión para descargar el mapa satélite.",
                    android.widget.Toast.LENGTH_LONG
                ).show()
            }
            null
        } catch (e: Exception) {
            e.printStackTrace()
            null
        } finally {
            try { pdfDocument.close() } catch (_: Exception) {}
            PdfSatelliteMapHelper.clearMemoryCache()
            tileMemoryCache.values.forEach { bmp ->
                if (!bmp.isRecycled) {
                    try { bmp.recycle() } catch (_: Exception) {}
                }
            }
            tileMemoryCache.clear()
        }
    }

    suspend fun generateAndShareStatsPdf(
        context: Context,
        isTotal: Boolean,
        camino: CaminoEntity?,
        stats: com.example.data.repository.CaminoStats,
        stages: List<StageEntity> = emptyList(),
        languageMode: LanguageMode = LanguageMode.ES,
        isTravelProfile: Boolean = false,
        completedRoutesCount: Int = 0,
        totalRoutesCount: Int = 0,
        totalExpenseEur: Double? = null,
        completedRoutesDetails: List<Pair<String, Int>> = emptyList()
    ): File? = withContext(Dispatchers.IO) {
        val pdfDocument = PdfDocument()
        try {
            val pageInfo = PdfDocument.PageInfo.Builder(PAGE_WIDTH, PAGE_HEIGHT, 1).create()
            val page = pdfDocument.startPage(pageInfo)
            val canvas = page.canvas

            val isTravel = if (isTotal) isTravelProfile else (camino?.isTravelGuide == true)
            val titleText = if (isTotal) {
                if (isTravel) tr("pdf_balance_trips", languageMode) else tr("pdf_balance_caminos", languageMode)
            } else {
                camino?.title ?: (if (isTravel) tr("new_trip", languageMode) else tr("new_camino", languageMode))
            }
            drawStatsPage(
                context = context,
                canvas = canvas,
                isTotal = isTotal,
                camino = camino,
                stats = stats,
                stages = stages,
                languageMode = languageMode,
                isTravelProfile = isTravelProfile,
                completedRoutesCount = completedRoutesCount,
                totalRoutesCount = totalRoutesCount,
                totalExpenseEur = totalExpenseEur,
                completedRoutesDetails = completedRoutesDetails
            )
            pdfDocument.finishPage(page)

            val outputDir = File(context.cacheDir, "shared_docs")
            if (!outputDir.exists()) outputDir.mkdirs()

            val safeTitle = if (isTotal) "Totales" else com.example.data.backup.BackupManager.sanitizeForFileName(camino?.title ?: "Ruta")
            val pdfFile = File(outputDir, "Ultreia_Estadisticas_${safeTitle}.pdf")
            val fos = FileOutputStream(pdfFile)
            pdfDocument.writeTo(fos)
            fos.close()
            pdfDocument.close()

            withContext(Dispatchers.Main) {
                try {
                    val uri: Uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", pdfFile)
                    val intent = Intent(Intent.ACTION_SEND).apply {
                        type = "application/pdf"
                        putExtra(Intent.EXTRA_STREAM, uri)
                        putExtra(Intent.EXTRA_SUBJECT, titleText)
                        putExtra(Intent.EXTRA_TEXT, "Comparto la estadística de viaje generada con Ultreia.")
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }
                    val chooser = Intent.createChooser(intent, "Compartir Estadística en PDF").apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                    context.startActivity(chooser)
                } catch (e: Exception) {
                    e.printStackTrace()
                }
            }
            pdfFile
        } catch (satEx: PdfSatelliteUnavailableException) {
            withContext(Dispatchers.Main) {
                android.widget.Toast.makeText(
                    context,
                    satEx.message ?: "Sin conexión para descargar el mapa satélite.",
                    android.widget.Toast.LENGTH_LONG
                ).show()
            }
            null
        } catch (e: Exception) {
            e.printStackTrace()
            null
        } finally {
            try { pdfDocument.close() } catch (_: Exception) {}
            PdfSatelliteMapHelper.clearMemoryCache()
            tileMemoryCache.values.forEach { bmp ->
                if (!bmp.isRecycled) {
                    try { bmp.recycle() } catch (_: Exception) {}
                }
            }
            tileMemoryCache.clear()
        }
    }

    private fun loadTitleIconBitmap(context: Context): Bitmap? {
        val decodeOpts = BitmapFactory.Options().apply {
            inScaled = false // Preservar resolución nativa sin downsampling por densidad
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }

        // 1. Cargar directamente recurso drawable R.drawable.icono
        try {
            val bmp = BitmapFactory.decodeResource(context.resources, R.drawable.icono, decodeOpts)
            if (bmp != null) return bmp
        } catch (_: Exception) {}

        // 2. Intentar cargar recurso drawable con nombre "icono" por identificador
        val iconoResId = context.resources.getIdentifier("icono", "drawable", context.packageName)
        if (iconoResId != 0) {
            try {
                val bmp = BitmapFactory.decodeResource(context.resources, iconoResId, decodeOpts)
                if (bmp != null) return bmp
            } catch (_: Exception) {}
        }

        // 3. Intentar cargar desde assets (icono.png, icono.jpg, etc.)
        for (name in listOf("icono.png", "icono.jpg", "icono.jpeg", "icono.webp")) {
            try {
                context.assets.open(name).use { stream ->
                    val bmp = BitmapFactory.decodeStream(stream, null, decodeOpts)
                    if (bmp != null) return bmp
                }
            } catch (_: Exception) {}
        }

        // 4. Fallback a ic_ultreia_logo de alta resolución
        return try {
            BitmapFactory.decodeResource(context.resources, R.drawable.ic_ultreia_logo, decodeOpts)
        } catch (_: Exception) {
            null
        }
    }

    private fun loadBitmapFromUri(context: Context, uriStr: String, maxWidth: Int = 1200, maxHeight: Int = 1800): Bitmap? {
        return try {
            val uri = Uri.parse(uriStr)
            val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            openInputStreamForUri(context, uri)?.use { stream ->
                BitmapFactory.decodeStream(stream, null, boundsOpts)
            }
            val origW = boundsOpts.outWidth
            val origH = boundsOpts.outHeight
            if (origW <= 0 || origH <= 0) return null

            var sampleSize = 1
            while (origW / (sampleSize * 2) >= maxWidth && origH / (sampleSize * 2) >= maxHeight) {
                sampleSize *= 2
            }

            val decodeOpts = BitmapFactory.Options().apply {
                inSampleSize = sampleSize
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            openInputStreamForUri(context, uri)?.use { stream ->
                BitmapFactory.decodeStream(stream, null, decodeOpts)
            }
        } catch (_: Exception) {
            null
        }
    }

    // ----------------------------------------------------
    // FULL COVER PAGE (PORTADA EDITORIAL EXCLUSIVA PÁGINA 1)
    // ----------------------------------------------------
    private fun drawFullCoverPage(
        context: Context,
        canvas: Canvas,
        camino: CaminoEntity,
        stages: List<StageEntity>,
        coverBitmap: Bitmap,
        languageMode: LanguageMode = LanguageMode.ES
    ) {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        val pw = PAGE_WIDTH.toFloat()
        val ph = PAGE_HEIGHT.toFloat()

        // 1. Dibujar la imagen de portada ocupando toda la página (center crop)
        canvas.save()
        canvas.clipRect(0f, 0f, pw, ph)

        val scale = maxOf(pw / coverBitmap.width.toFloat(), ph / coverBitmap.height.toFloat())
        val scaledW = coverBitmap.width * scale
        val scaledH = coverBitmap.height * scale
        val dx = (pw - scaledW) / 2f
        val dy = (ph - scaledH) / 2f
        val destRect = RectF(dx, dy, dx + scaledW, dy + scaledH)
        val bmpPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        canvas.drawBitmap(coverBitmap, null, destRect, bmpPaint)

        // 2. Degradado inferior para máxima legibilidad del título
        val bottomGradientPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                0f, ph * 0.50f, 0f, ph,
                intArrayOf(Color.TRANSPARENT, Color.argb(160, 10, 20, 30), Color.argb(235, 10, 20, 30)),
                floatArrayOf(0f, 0.45f, 1f),
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawRect(0f, ph * 0.50f, pw, ph, bottomGradientPaint)

        // 3. SOLO el título abajo a la izquierda, nada más
        paint.color = Color.WHITE
        paint.textSize = 32f
        paint.typeface = pdfTypeface(true)
        paint.setShadowLayer(6f, 0f, 2f, Color.argb(220, 0, 0, 0))

        val titleMaxWidth = pw - (MARGIN * 2) - 20f
        val titleWords = camino.title.split(" ")
        val titleLines = mutableListOf<String>()
        var currentLine = StringBuilder()

        for (word in titleWords) {
            val candidate = if (currentLine.isEmpty()) word else "$currentLine $word"
            if (paint.measureText(candidate) <= titleMaxWidth) {
                currentLine.append(if (currentLine.isEmpty()) word else " $word")
            } else {
                if (currentLine.isNotEmpty()) titleLines.add(currentLine.toString())
                currentLine = StringBuilder(word)
            }
        }
        if (currentLine.isNotEmpty()) titleLines.add(currentLine.toString())

        val lineSpacing = 38f
        val totalBlockH = titleLines.size * lineSpacing
        var currentTextY = ph - MARGIN - 20f - totalBlockH

        for (line in titleLines) {
            canvas.drawText(line, MARGIN, currentTextY, paint)
            currentTextY += lineSpacing
        }

        paint.clearShadowLayer()
        canvas.restore()
    }

    // ----------------------------------------------------
    // COVER PAGE (RESUMEN EDITORIAL E ITINERARIO)
    // ----------------------------------------------------
    private fun drawCoverPage(
        context: Context,
        canvas: Canvas,
        camino: CaminoEntity,
        stages: List<StageEntity>,
        repository: CaminoRepository,
        pageNumber: Int = 1,
        languageMode: LanguageMode = LanguageMode.ES
    ): Boolean {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        val isTravel = camino.isTravelGuide

        // 1. Imagen del título:
        // - En Caminos: siempre el icono de la aplicación (R.drawable.icono)
        // - En Viajes: si no se cambia la imagen, no se pone icono; si se cambia, se pone esa imagen respetando el tamaño (sin círculo)
        val titleIcon: Bitmap? = if (!isTravel) {
            loadTitleIconBitmap(context)
        } else if (!camino.coverPhotoUri.isNullOrBlank()) {
            loadBitmapFromUri(context, camino.coverPhotoUri)
        } else {
            null
        }

        var textLeftOffset = MARGIN
        var iconTargetW = 0f
        var iconTargetH = 0f

        if (titleIcon != null) {
            val maxH = 54f
            val maxW = 90f
            val scale = minOf(maxH / titleIcon.height.toFloat(), maxW / titleIcon.width.toFloat(), 1.0f)
            iconTargetW = titleIcon.width * scale
            iconTargetH = titleIcon.height * scale
            textLeftOffset = MARGIN + iconTargetW + 14f
        }

        // Título del Camino / Viaje con ajuste multilínea si es largo
        paint.color = Color.WHITE
        paint.textSize = 23f
        paint.typeface = pdfTypeface(true)
        val titleMaxWidth = PAGE_WIDTH - textLeftOffset - MARGIN
        val titleWords = camino.title.split(" ")
        val line1 = StringBuilder()
        val line2 = StringBuilder()
        for (word in titleWords) {
            val test = if (line1.isEmpty()) word else "$line1 $word"
            if (paint.measureText(test) <= titleMaxWidth && line2.isEmpty()) {
                line1.append(if (line1.isEmpty()) word else " $word")
            } else {
                line2.append(if (line2.isEmpty()) word else " $word")
            }
        }

        val hasLine2 = line2.isNotEmpty()
        val titleLine1Y = 54f
        val titleLine2Y = if (hasLine2) titleLine1Y + 24f else titleLine1Y
        val lastTitleY = if (hasLine2) titleLine2Y else titleLine1Y

        val subText = camino.subtitle.trim()
        val hasSub = subText.isNotBlank()
        val subY = if (hasSub) lastTitleY + 16f else lastTitleY
        val dateY = if (hasSub) subY + 16f else lastTitleY + 16f

        val bannerHeight = maxOf(dateY + 18f, iconTargetH + 42f)

        // Rectángulo de fondo de cabecera con el color exacto #1C4B64
        paint.color = COLOR_HEADER_BG
        canvas.drawRect(0f, 0f, PAGE_WIDTH.toFloat(), bannerHeight, paint)

        // Doble Franja Dorada Inferior
        paint.color = COLOR_GOLD
        canvas.drawRect(0f, bannerHeight - 5f, PAGE_WIDTH.toFloat(), bannerHeight - 2f, paint)
        paint.color = COLOR_GOLD_DARK
        canvas.drawRect(0f, bannerHeight - 1.5f, PAGE_WIDTH.toFloat(), bannerHeight, paint)

        // Dibujar Imagen del Título dentro del rectángulo azul con filtrado de alta calidad (si aplica)
        if (titleIcon != null) {
            val iconPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                isFilterBitmap = true
                isDither = true
            }
            val iconTop = 26f
            val destRect = RectF(MARGIN, iconTop, MARGIN + iconTargetW, iconTop + iconTargetH)
            canvas.drawBitmap(titleIcon, null, destRect, iconPaint)
        }

        // Marca en blanco puro para máximo contraste
        paint.color = Color.WHITE
        paint.textSize = 9.5f
        paint.typeface = pdfTypeface(true)
        val brandLabel = if (isTravel) tr("app_subtitle_trip", languageMode) else tr("app_subtitle", languageMode)
        canvas.drawText(brandLabel, textLeftOffset, 32f, paint)

        // Título del Camino en blanco puro
        paint.color = Color.WHITE
        paint.textSize = 23f
        paint.typeface = pdfTypeface(true)
        canvas.drawText(line1.toString(), textLeftOffset, titleLine1Y, paint)
        if (hasLine2) {
            canvas.drawText(line2.toString(), textLeftOffset, titleLine2Y, paint)
        }

        // Subtítulo en blanco puro
        if (hasSub) {
            paint.textSize = 10.5f
            paint.typeface = pdfTypeface(false)
            paint.color = Color.WHITE
            val truncatedSub = if (subText.length > 70) subText.take(67) + "..." else subText
            canvas.drawText(truncatedSub, textLeftOffset, subY, paint)
        }

        // Fecha en blanco puro
        paint.color = Color.WHITE
        paint.textSize = 10f
        paint.typeface = pdfTypeface(true)
        val dateValue = camino.startDate.ifBlank { "2026" }
        canvas.drawText("📅 ${tr("date", languageMode)}: $dateValue", textLeftOffset, dateY, paint)

        // 2. RESUMEN ESTADÍSTICO EN 4 TARJETAS MODULARES DE COLOR
        val stats = repository.calculateStats(stages)
        val kpiTop = bannerHeight + 14f
        val kpiHeight = 56f
        val kpiSpacing = 8f
        val kpiWidth = (PAGE_WIDTH - (MARGIN * 2) - (kpiSpacing * 3)) / 4f

        // Tarjeta 1: Distancia (Verde Esmeralda)
        drawMetricBox(
            canvas = canvas,
            x = MARGIN,
            y = kpiTop,
            w = kpiWidth,
            h = kpiHeight,
            label = tr("distance", languageMode).uppercase(),
            value = "${String.format(java.util.Locale.US, "%.1f", stats.completedKm)} km",
            sub = "de ${String.format(java.util.Locale.US, "%.1f", stats.totalKm)} km",
            accentColor = COLOR_EMERALD,
            bgColor = COLOR_EMERALD_BG,
            borderColor = COLOR_EMERALD_BORDER
        )

        // Tarjeta 2: Jornadas / Etapas (Azul Zafiro)
        drawMetricBox(
            canvas = canvas,
            x = MARGIN + kpiWidth + kpiSpacing,
            y = kpiTop,
            w = kpiWidth,
            h = kpiHeight,
            label = if (isTravel) tr("tab_days", languageMode).uppercase() else tr("tab_stages", languageMode).uppercase(),
            value = "${stats.completedStages} / ${stats.totalStages}",
            sub = if (stats.completedStages == stats.totalStages) tr("completed", languageMode) else "${stats.totalStages - stats.completedStages} ${tr("remaining_distance", languageMode)}",
            accentColor = COLOR_BLUE,
            bgColor = COLOR_BLUE_BG,
            borderColor = COLOR_BLUE_BORDER
        )

        // Tarjeta 3: Desnivel Positivo (Ámbar)
        drawMetricBox(
            canvas = canvas,
            x = MARGIN + (kpiWidth + kpiSpacing) * 2,
            y = kpiTop,
            w = kpiWidth,
            h = kpiHeight,
            label = tr("elevation_gain", languageMode).uppercase(),
            value = "+${stats.completedElevationGainM} m",
            sub = "de +${stats.totalElevationGainM} m",
            accentColor = COLOR_AMBER,
            bgColor = COLOR_AMBER_BG,
            borderColor = COLOR_AMBER_BORDER
        )

        // Tarjeta 4: Gastado Total (Dorado)
        val totalSpentCover = stages.sumOf { it.spentAmount }
        drawMetricBox(
            canvas = canvas,
            x = MARGIN + (kpiWidth + kpiSpacing) * 3,
            y = kpiTop,
            w = kpiWidth,
            h = kpiHeight,
            label = "GASTADO",
            value = String.format(java.util.Locale.US, "%.2f €", totalSpentCover),
            sub = "",
            accentColor = COLOR_GOLD_DARK,
            bgColor = COLOR_WARM_BG,
            borderColor = COLOR_WARM_BORDER
        )

        // 3. TABLA EDITORIAL DE ITINERARIO Y ETAPAS
        var tableY = kpiTop + kpiHeight + 18f
        val tableTitle = if (isTravel) "${tr("tab_days", languageMode).uppercase()} & ${tr("trip_tips", languageMode).uppercase()}" else "${tr("tab_stages", languageMode).uppercase()} & ${tr("main_routes", languageMode).uppercase()}"
        tableY = drawSectionBanner(canvas, tableY, tableTitle, COLOR_NAVY, if (isTravel) "🗺️" else "🧭")

        // Encabezado de la tabla
        val headerH = 20f
        val headerRect = RectF(MARGIN, tableY, PAGE_WIDTH - MARGIN, tableY + headerH)
        paint.color = COLOR_NAVY_LIGHT
        canvas.drawRoundRect(headerRect, 4f, 4f, paint)

        paint.color = Color.WHITE
        paint.textSize = 8.5f
        paint.typeface = pdfTypeface(true)
        canvas.drawText(if (isTravel) tr("day", languageMode).uppercase() else tr("tab_stages", languageMode).uppercase(), MARGIN + 10f, tableY + 13.5f, paint)
        canvas.drawText(tr("pdf_itinerary_header", languageMode), MARGIN + 68f, tableY + 13.5f, paint)
        canvas.drawText(tr("pdf_metrics_header", languageMode), PAGE_WIDTH - MARGIN - 170f, tableY + 13.5f, paint)
        canvas.drawText(tr("pdf_status_header", languageMode), PAGE_WIDTH - MARGIN - 50f, tableY + 13.5f, paint)

        tableY += headerH + 2f

        // Filas de etapas
        val rowH = 22f
        for (i in stages.indices) {
            if (tableY + rowH > PAGE_HEIGHT - 45f) break
            val stg = stages[i]

            // Color de fondo alterno (Zebra)
            if (i % 2 == 1) {
                paint.color = COLOR_CARD_BG
                canvas.drawRect(MARGIN, tableY, PAGE_WIDTH - MARGIN, tableY + rowH, paint)
            }

            // Píldora de Día
            val dayBadgeRect = RectF(MARGIN + 8f, tableY + 3f, MARGIN + 48f, tableY + rowH - 3f)
            paint.color = COLOR_BLUE_BG
            canvas.drawRoundRect(dayBadgeRect, 4f, 4f, paint)
            paint.color = COLOR_NAVY
            paint.textSize = 8.5f
            paint.typeface = pdfTypeface(true)
            val dayPrefix = if (isTravel) tr("day", languageMode) else tr("tab_stages", languageMode).take(3)
            canvas.drawText("$dayPrefix ${stg.dayNumber}", MARGIN + 14f, tableY + 14.5f, paint)

            // Origen → Destino
            paint.color = COLOR_SLATE
            paint.textSize = 9.5f
            paint.typeface = pdfTypeface(true)
            val routeText = "${stg.origin} → ${stg.destination}"
            val truncatedRoute = if (paint.measureText(routeText) > 200f) routeText.take(28) + "..." else routeText
            canvas.drawText(truncatedRoute, MARGIN + 68f, tableY + 14.5f, paint)

            // Métricas (Distancia, Desnivel, Tiempo)
            paint.color = COLOR_MUTED
            paint.textSize = 8.5f
            paint.typeface = pdfTypeface(false)
            val metricsText = "${stg.distanceKm} km  |  +${stg.elevationGainM}m  |  ${stg.estimatedTime}"
            canvas.drawText(metricsText, PAGE_WIDTH - MARGIN - 170f, tableY + 14.5f, paint)

            // Estado (Completada vs Planificada)
            if (stg.isCompleted) {
                val badgeRect = RectF(PAGE_WIDTH - MARGIN - 54f, tableY + 3.5f, PAGE_WIDTH - MARGIN - 6f, tableY + rowH - 3.5f)
                paint.color = COLOR_EMERALD_BG
                canvas.drawRoundRect(badgeRect, 3f, 3f, paint)
                paint.color = COLOR_EMERALD
                paint.textSize = 7.5f
                paint.typeface = pdfTypeface(true)
                canvas.drawText("✓ ${tr("pdf_completed", languageMode)}", PAGE_WIDTH - MARGIN - 48f, tableY + 14f, paint)
            } else {
                val badgeRect = RectF(PAGE_WIDTH - MARGIN - 54f, tableY + 3.5f, PAGE_WIDTH - MARGIN - 6f, tableY + rowH - 3.5f)
                paint.color = COLOR_CARD_BORDER
                canvas.drawRoundRect(badgeRect, 3f, 3f, paint)
                paint.color = COLOR_MUTED
                paint.textSize = 7.5f
                paint.typeface = pdfTypeface(false)
                canvas.drawText(tr("pdf_planned", languageMode), PAGE_WIDTH - MARGIN - 44f, tableY + 14f, paint)
            }

            // Divisor sutil
            paint.color = COLOR_DIVIDER
            canvas.drawLine(MARGIN, tableY + rowH, PAGE_WIDTH - MARGIN, tableY + rowH, paint)
            tableY += rowH
        }

        // Mapa general de la ruta (Portada del PDF) solo si hay alguna etapa/día con GPX
        val hasAnyGpxStage = stages.any { it.distanceKm > 0.0 && GpxParser.deserializePoints(it.gpxTrackJson).size >= 2 }
        val availableH = PAGE_HEIGHT - 35f - tableY
        val mapDrawnOnCover = if (!hasAnyGpxStage) {
            drawEditorialFooter(canvas, pageNumber, isTravel, camino.title, languageMode)
            if (isTravel && titleIcon != null) {
                try { titleIcon.recycle() } catch (_: Exception) {}
            }
            true
        } else if (availableH >= 120f) {
            val bannerY = drawSectionBanner(
                canvas,
                tableY + 6f,
                if (isTravel) "MAPA GENERAL DEL VIAJE (VISTA CENITAL 2D)" else "MAPA GENERAL DEL CAMINO (VISTA CENITAL 2D)",
                COLOR_NAVY,
                "🗺️"
            )
            val mapBox = RectF(MARGIN, bannerY + 4f, PAGE_WIDTH - MARGIN, PAGE_HEIGHT - 35f)
            drawMultiStageMapOnCanvas(context, canvas, stages, mapBox, isTravel)
            drawEditorialFooter(canvas, pageNumber, isTravel, camino.title, languageMode)
            if (isTravel && titleIcon != null) {
                try { titleIcon.recycle() } catch (_: Exception) {}
            }
            true
        } else {
            drawEditorialFooter(canvas, pageNumber, isTravel, camino.title, languageMode)
            if (isTravel && titleIcon != null) {
                try { titleIcon.recycle() } catch (_: Exception) {}
            }
            false
        }

        return mapDrawnOnCover
    }

    private fun drawFullPageMap(
        context: Context,
        canvas: Canvas,
        camino: CaminoEntity,
        stages: List<StageEntity>,
        pageNumber: Int,
        languageMode: LanguageMode = LanguageMode.ES
    ) {
        val isTravel = camino.isTravelGuide
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)

        // Cabecera superior
        paint.color = COLOR_HEADER_BG
        canvas.drawRect(0f, 0f, PAGE_WIDTH.toFloat(), 56f, paint)
        paint.color = COLOR_GOLD
        canvas.drawRect(0f, 53f, PAGE_WIDTH.toFloat(), 56f, paint)

        paint.color = Color.WHITE
        paint.textSize = 9.5f
        paint.typeface = pdfTypeface(true)
        val mapType = if (isTravel) tr("tab_trips", languageMode).uppercase() else tr("tab_caminos", languageMode).uppercase()
        canvas.drawText(
            "ULTREIA • ${tr("tab_map", languageMode).uppercase()} $mapType (2D)",
            MARGIN,
            24f,
            paint
        )

        paint.textSize = 15f
        canvas.drawText(camino.title, MARGIN, 44f, paint)

        val mapBox = RectF(MARGIN, 68f, PAGE_WIDTH - MARGIN, PAGE_HEIGHT - 45f)
        drawMultiStageMapOnCanvas(context, canvas, stages, mapBox, isTravel)

        drawEditorialFooter(canvas, pageNumber, isTravel, camino.title, languageMode)
    }

    // ----------------------------------------------------
    // STAGE PAGES (ETAPAS / JORNADAS DETALLADAS)
    // ----------------------------------------------------
    private fun drawStagePages(
        context: Context,
        pdfDocument: PdfDocument,
        startPageNumber: Int,
        camino: CaminoEntity,
        stage: StageEntity,
        accommodations: List<AccommodationEntity>,
        repository: CaminoRepository,
        languageMode: LanguageMode = LanguageMode.ES
    ): Int {
        val isTravel = camino.isTravelGuide
        var currentPageNumber = startPageNumber
        var pageInfo = PdfDocument.PageInfo.Builder(PAGE_WIDTH, PAGE_HEIGHT, currentPageNumber).create()
        var page = pdfDocument.startPage(pageInfo)
        var canvas = page.canvas
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)

        fun drawStageHeader(c: Canvas, isContinuation: Boolean = false, subtitleText: String = "") {
            // Fondo Azul Marino exacto #1C4B64
            paint.color = COLOR_HEADER_BG
            c.drawRect(0f, 0f, PAGE_WIDTH.toFloat(), 56f, paint)

            // Franja Dorada Inferior
            paint.color = COLOR_GOLD
            c.drawRect(0f, 53f, PAGE_WIDTH.toFloat(), 56f, paint)

            // Marca y Título del Viaje en blanco puro para máximo contraste
            paint.color = Color.WHITE
            paint.textSize = 9.5f
            paint.typeface = pdfTypeface(true)
            val brandPrefix = if (isTravel) "ULTREIA VIAJES" else "ULTREIA"
            c.drawText("$brandPrefix  •  ${camino.title.uppercase()}", MARGIN, 22f, paint)

            // Título de la Jornada
            val stageDate = if (stage.date.isNotBlank()) stage.date
            else if (camino.startDate.isNotBlank()) {
                com.example.ui.settings.AppStrings.calculateStageDate(camino.startDate, stage.dayNumber - 1)
            } else ""

            paint.color = Color.WHITE
            paint.textSize = 14f
            paint.typeface = pdfTypeface(true)
            val dateLabel = if (stageDate.isNotBlank()) "  •  $stageDate" else ""
            val contLabel = if (isContinuation) " (${subtitleText})" else ""
            val dayWord = if (isTravel) tr("day", languageMode) else tr("tab_stages", languageMode).dropLast(1)
            c.drawText("$dayWord ${stage.dayNumber}: ${stage.origin} → ${stage.destination}$dateLabel$contLabel", MARGIN, 42f, paint)

            // Badge de Estado Completada
            if (stage.isCompleted && !isContinuation) {
                paint.color = COLOR_EMERALD
                val badgeRect = RectF(PAGE_WIDTH - MARGIN - 96f, 15f, PAGE_WIDTH - MARGIN, 42f)
                c.drawRoundRect(badgeRect, 5f, 5f, paint)
                paint.color = Color.WHITE
                paint.textSize = 9.5f
                paint.typeface = pdfTypeface(true)
                c.drawText("✓ ${tr("pdf_completed", languageMode)}", PAGE_WIDTH - MARGIN - 88f, 32f, paint)
            }
        }

        fun nextSubPage(continuationSubtitle: String) {
            drawEditorialFooter(canvas, currentPageNumber, isTravel, camino.title, languageMode)
            pdfDocument.finishPage(page)
            currentPageNumber++
            pageInfo = PdfDocument.PageInfo.Builder(PAGE_WIDTH, PAGE_HEIGHT, currentPageNumber).create()
            page = pdfDocument.startPage(pageInfo)
            canvas = page.canvas
            drawStageHeader(canvas, isContinuation = true, subtitleText = continuationSubtitle)
        }

        drawStageHeader(canvas)
        var currentY = 74f

        // 1. FICHA TÉCNICA (En Viajes solo si hay GPX; en Caminos siempre)
        val points = GpxParser.deserializePoints(stage.gpxTrackJson)
        val hasGpx = !stage.gpxTrackJson.isNullOrBlank() && points.isNotEmpty()
        val showFichaTecnica = !isTravel || hasGpx

        if (showFichaTecnica) {
            currentY = drawSectionBanner(canvas, currentY, tr("pdf_technical_sheet", languageMode), COLOR_BLUE, "📊")

            // 4 Micro-tarjetas Métricas en Fila
            val cardH = 46f
            val cardSpacing = 6f
            val cardW = (PAGE_WIDTH - (MARGIN * 2) - (cardSpacing * 3)) / 4f

            // Micro 1: Distancia
            drawMetricBox(
                canvas = canvas,
                x = MARGIN,
                y = currentY,
                w = cardW,
                h = cardH,
                label = tr("distance", languageMode).uppercase(),
                value = "${stage.distanceKm} km",
                accentColor = COLOR_EMERALD,
                bgColor = COLOR_EMERALD_BG,
                borderColor = COLOR_EMERALD_BORDER
            )

            // Micro 2: Desnivel (+/-)
            drawMetricBox(
                canvas = canvas,
                x = MARGIN + cardW + cardSpacing,
                y = currentY,
                w = cardW,
                h = cardH,
                label = tr("elevation_gain", languageMode).uppercase(),
                value = "+${stage.elevationGainM} / -${stage.elevationLossM}m",
                accentColor = COLOR_AMBER,
                bgColor = COLOR_AMBER_BG,
                borderColor = COLOR_AMBER_BORDER
            )

            // Micro 3: Tiempo Estimado
            drawMetricBox(
                canvas = canvas,
                x = MARGIN + (cardW + cardSpacing) * 2,
                y = currentY,
                w = cardW,
                h = cardH,
                label = tr("est_time", languageMode).uppercase(),
                value = stage.estimatedTime.ifBlank { "—" },
                accentColor = COLOR_BLUE,
                bgColor = COLOR_BLUE_BG,
                borderColor = COLOR_BLUE_BORDER
            )

            // Micro 4: Dificultad
            val diffLower = stage.difficulty.lowercase()
            val diffColor = when {
                diffLower.contains("muy") || diffLower.contains("schwer") -> COLOR_RED
                diffLower.contains("exig") || diffLower.contains("demand") || diffLower.contains("impeg") || diffLower.contains("anspruch") -> COLOR_ORANGE
                diffLower.contains("mod") || diffLower.contains("media") -> COLOR_AMBER
                diffLower.contains("fác") || diffLower.contains("fac") || diffLower.contains("easy") -> COLOR_EMERALD
                else -> COLOR_BLUE
            }
            drawMetricBox(
                canvas = canvas,
                x = MARGIN + (cardW + cardSpacing) * 3,
                y = currentY,
                w = cardW,
                h = cardH,
                label = tr("difficulty", languageMode).uppercase(),
                value = PredefinedRoutesData.getLocalizedDifficulty(stage.difficulty, languageMode).ifBlank { "—" },
                accentColor = diffColor,
                bgColor = COLOR_CARD_BG,
                borderColor = COLOR_CARD_BORDER
            )

            currentY += cardH + 12f

            // Tarjeta de Mapa Cartográfico Profesional: solo se muestra si esta etapa/día tiene GPX cargado
            if (points.size >= 2) {
                val mapBoxH = 220f
                val chartBox = RectF(MARGIN, currentY, PAGE_WIDTH - MARGIN, currentY + mapBoxH)
                drawCardBox(canvas, chartBox.left, chartBox.top, chartBox.width(), chartBox.height(), COLOR_CARD_BG, COLOR_CARD_BORDER, COLOR_NAVY, 4f, 8f)
                drawMiniTrackOnCanvas(context, canvas, points, chartBox, stage)
                currentY += mapBoxH + 16f
            }
        }

        // 2. CONSEJOS DEL DÍA (Caminos) O RESUMEN EJECUTIVO (Viajes)
        val displayedNotes = com.example.data.sample.notes.PredefinedNotesRepository.getLocalizedNotes(
            notes = stage.stageNotes,
            origin = stage.origin,
            destination = stage.destination,
            mode = languageMode
        )
        if (displayedNotes.isNotBlank()) {
            val contentH = measureMultilineTextHeight(displayedNotes, PAGE_WIDTH - 2 * MARGIN - 28f, paint.apply { textSize = 9.5f })
            val cardH = contentH + 24f

            if (currentY + cardH + 30f > PAGE_HEIGHT - MARGIN - 35f) {
                nextSubPage(if (isTravel) tr("trip_tips", languageMode) else tr("stage_tips", languageMode))
                currentY = 74f
            }

            val secTitle = if (isTravel) tr("pdf_executive_summary", languageMode) else tr("pdf_key_tips_day", languageMode)
            val secAccent = if (isTravel) COLOR_NAVY else COLOR_AMBER
            val secIcon = if (isTravel) "📝" else "💡"
            currentY = drawSectionBanner(canvas, currentY, secTitle, secAccent, secIcon)

            val noteBg = if (isTravel) COLOR_CARD_BG else COLOR_AMBER_BG
            val noteBorder = if (isTravel) COLOR_CARD_BORDER else COLOR_AMBER_BORDER
            drawCardBox(canvas, MARGIN, currentY, PAGE_WIDTH - 2 * MARGIN, cardH, noteBg, noteBorder, secAccent, 4f, 8f)

            paint.color = COLOR_SLATE
            paint.textSize = 9.5f
            paint.typeface = pdfTypeface(false)
            drawMultilineText(canvas, displayedNotes, MARGIN + 14f, currentY + 16f, PAGE_WIDTH - 2 * MARGIN - 28f, paint)

            currentY += cardH + 16f
        }

        // 3. AGENDA DEL DÍA (Exclusivo Perfil Viajes)
        if (isTravel) {
            val agendaList = parseAgendaItems(stage.agendaJson)
            if (agendaList.isNotEmpty()) {
                if (currentY + 50f > PAGE_HEIGHT - MARGIN - 35f) {
                    nextSubPage("Agenda")
                    currentY = 74f
                }

                currentY = drawSectionBanner(canvas, currentY, "AGENDA Y ACTIVIDADES PROGRAMADAS", COLOR_BLUE, "🗓️")

                for (event in agendaList) {
                    val (imageFiles, docFiles) = event.files.partition { isImageAttachedFile(context, it) }
                    val descHeight = if (event.description.isNotBlank()) {
                        measureMultilineTextHeight(event.description, PAGE_WIDTH - 2 * MARGIN - 28f, paint.apply { textSize = 9f })
                    } else 0f
                    val docsHeight = docFiles.size * 28f
                    val eventBaseH = 34f + descHeight + docsHeight

                    if (currentY + eventBaseH > PAGE_HEIGHT - MARGIN - 35f) {
                        nextSubPage("Agenda")
                        currentY = 74f
                    }

                    // Tarjeta de Actividad de Agenda
                    val eventCardTop = currentY
                    drawCardBox(canvas, MARGIN, eventCardTop, PAGE_WIDTH - 2 * MARGIN, eventBaseH, Color.WHITE, COLOR_CARD_BORDER, COLOR_BLUE, 4f, 6f)

                    // Píldora de Horario
                    val timePillRect = RectF(MARGIN + 12f, eventCardTop + 8f, MARGIN + 68f, eventCardTop + 26f)
                    paint.color = COLOR_NAVY
                    canvas.drawRoundRect(timePillRect, 4f, 4f, paint)
                    paint.color = Color.WHITE
                    paint.textSize = 9f
                    paint.typeface = pdfTypeface(true)
                    canvas.drawText("⏰ ${event.time}", MARGIN + 18f, eventCardTop + 20.5f, paint)

                    // Título de la Actividad
                    paint.color = COLOR_SLATE
                    paint.textSize = 10.5f
                    paint.typeface = pdfTypeface(true)
                    canvas.drawText(event.title, MARGIN + 76f, eventCardTop + 20.5f, paint)

                    var innerY = eventCardTop + 36f

                    // Descripción
                    if (event.description.isNotBlank()) {
                        paint.color = Color.rgb(55, 65, 81)
                        paint.textSize = 9f
                        paint.typeface = pdfTypeface(false)
                        innerY = drawMultilineText(canvas, event.description, MARGIN + 14f, innerY, PAGE_WIDTH - 2 * MARGIN - 28f, paint)
                        innerY += 4f
                    }

                    // A. Documentos no-imagen en píldoras estilizadas
                    for (doc in docFiles) {
                        val docName = doc.name.ifBlank { extractFileName(doc.uri) }
                        innerY = drawDocumentChip(canvas, MARGIN + 14f, innerY, PAGE_WIDTH - 2 * MARGIN - 28f, docName)
                    }

                    currentY = eventCardTop + eventBaseH + 8f

                    // B. Imágenes adjuntas adaptadas en tarjeta enmarcada
                    for (photo in imageFiles) {
                        val neededH = estimateImageHeight(context, photo.uri, PAGE_WIDTH - 2 * MARGIN - 28f, 220f)
                        if (currentY + neededH + 12f > PAGE_HEIGHT - MARGIN - 35f) {
                            nextSubPage("Agenda - Fotos")
                            currentY = 74f
                        }
                        val drawnH = drawImageFromUri(context, canvas, photo.uri, MARGIN + 14f, currentY, PAGE_WIDTH - 2 * MARGIN - 28f, 220f)
                        if (drawnH > 0f) {
                            currentY += drawnH + 8f
                        }
                    }
                    currentY += 4f
                }
                currentY += 8f
            }
        }

        // 4. ALOJAMIENTOS Y HOSPEDAJE
        if (accommodations.isNotEmpty() || !isTravel) {
            if (currentY + 50f > PAGE_HEIGHT - MARGIN - 35f) {
                nextSubPage("Alojamientos")
                currentY = 74f
            }

            val accTitle = tr("accommodations", languageMode).uppercase()
            currentY = drawSectionBanner(canvas, currentY, accTitle, COLOR_EMERALD, "🏨")

            if (accommodations.isEmpty()) {
                val emptyH = 34f
                drawCardBox(canvas, MARGIN, currentY, PAGE_WIDTH - 2 * MARGIN, emptyH, COLOR_CARD_BG, COLOR_CARD_BORDER, null, 0f, 6f)
                paint.color = COLOR_MUTED
                paint.textSize = 9f
                paint.typeface = pdfTypeface(false)
                canvas.drawText(tr("pdf_no_accommodations", languageMode), MARGIN + 14f, currentY + 21f, paint)
                currentY += emptyH + 12f
            } else {
                for (acc in accommodations) {
                    val roomOptions = repository.parseRoomOptions(acc.roomOptionsJson)
                    val baseH = 26f + (if (acc.address.isNotBlank()) 14f else 0f) + (if (roomOptions.isNotEmpty()) 18f else 0f) + 8f

                    if (currentY + baseH > PAGE_HEIGHT - MARGIN - 35f) {
                        nextSubPage("Alojamientos")
                        currentY = 74f
                    }

                    drawCardBox(canvas, MARGIN, currentY, PAGE_WIDTH - 2 * MARGIN, baseH, COLOR_CARD_BG, COLOR_CARD_BORDER, COLOR_EMERALD, 4f, 6f)

                    // Nombre y Teléfono
                    paint.color = COLOR_SLATE
                    paint.textSize = 10f
                    paint.typeface = pdfTypeface(true)
                    val phoneTag = if (acc.phone.isNotBlank()) "  •  📞 ${acc.phone}" else ""
                    canvas.drawText("${acc.name}$phoneTag", MARGIN + 14f, currentY + 18f, paint)

                    // Badge de reserva si aplica
                    if (acc.isBooked) {
                        val bookRect = RectF(PAGE_WIDTH - MARGIN - 72f, currentY + 6f, PAGE_WIDTH - MARGIN - 10f, currentY + 22f)
                        paint.color = COLOR_EMERALD_BG
                        canvas.drawRoundRect(bookRect, 3f, 3f, paint)
                        paint.color = COLOR_EMERALD
                        paint.textSize = 7.5f
                        paint.typeface = pdfTypeface(true)
                        canvas.drawText(tr("pdf_reserved", languageMode), PAGE_WIDTH - MARGIN - 66f, currentY + 17f, paint)
                    }

                    var innerAccY = currentY + 30f

                    // Dirección
                    if (acc.address.isNotBlank()) {
                        paint.color = COLOR_MUTED
                        paint.textSize = 8.5f
                        paint.typeface = pdfTypeface(false)
                        canvas.drawText("📍 ${acc.address}", MARGIN + 14f, innerAccY, paint)
                        innerAccY += 14f
                    }

                    // Píldoras de Precios por Habitación
                    if (roomOptions.isNotEmpty()) {
                        var chipX = MARGIN + 14f
                        for (opt in roomOptions) {
                            val pillText = "${opt.roomType}: ${opt.priceEur}€"
                            paint.textSize = 8f
                            paint.typeface = pdfTypeface(true)
                            val pillW = paint.measureText(pillText) + 12f
                            val pillRect = RectF(chipX, innerAccY - 9f, chipX + pillW, innerAccY + 7f)
                            paint.color = COLOR_EMERALD_BG
                            canvas.drawRoundRect(pillRect, 3f, 3f, paint)
                            paint.color = COLOR_EMERALD
                            canvas.drawText(pillText, chipX + 6f, innerAccY + 3f, paint)
                            chipX += pillW + 6f
                        }
                    }

                    currentY += baseH + 8f
                }
                currentY += 6f
            }
        }

        // 5. VIVENCIAS / DIARIO PERSONAL (Estilo Bitácora de Viajero)
        val vivenciasList = parseVivencias(stage.vivenciasJson, stage.diaryNotes, stage.diaryPhotoUri)
        if (vivenciasList.isNotEmpty() || !isTravel) {
            if (currentY + 50f > PAGE_HEIGHT - MARGIN - 35f) {
                nextSubPage(if (isTravel) "Notas" else "Vivencias")
                currentY = 74f
            }

            val vivTitle = if (isTravel) "CUADERNO DE BITÁCORA & NOTAS PERSONALES" else "VIVENCIAS & BITÁCORA DEL PEREGRINO"
            currentY = drawSectionBanner(canvas, currentY, vivTitle, COLOR_GOLD_DARK, "📖")

            if (vivenciasList.isEmpty()) {
                val emptyH = 34f
                drawCardBox(canvas, MARGIN, currentY, PAGE_WIDTH - 2 * MARGIN, emptyH, COLOR_WARM_BG, COLOR_WARM_BORDER, null, 0f, 6f)
                paint.color = Color.rgb(130, 115, 90)
                paint.textSize = 9f
                paint.typeface = pdfTypeface(false)
                canvas.drawText("Sin notas de vivencias registradas aún para este día.", MARGIN + 14f, currentY + 21f, paint)
                currentY += emptyH + 12f
            } else {
                for (vivencia in vivenciasList) {
                    val textH = if (vivencia.note.isNotBlank()) {
                        measureMultilineTextHeight(vivencia.note, PAGE_WIDTH - 2 * MARGIN - 28f, paint.apply { textSize = 9.5f })
                    } else 0f
                    val dateH = if (vivencia.dateStr.isNotBlank()) 16f else 0f
                    val isDoc = !vivencia.photoUri.isNullOrBlank() && !checkIsImage(context, null, extractFileName(vivencia.photoUri), vivencia.photoUri)
                    val docChipH = if (isDoc) 28f else 0f
                    val vivCardH = textH + dateH + docChipH + 20f

                    if (currentY + vivCardH > PAGE_HEIGHT - MARGIN - 35f) {
                        nextSubPage(if (isTravel) "Notas" else "Vivencias")
                        currentY = 74f
                    }

                    val vivCardTop = currentY
                    drawCardBox(canvas, MARGIN, vivCardTop, PAGE_WIDTH - 2 * MARGIN, vivCardH, COLOR_WARM_BG, COLOR_WARM_BORDER, COLOR_GOLD, 4f, 6f)

                    var innerY = vivCardTop + 14f

                    // Fecha si existe
                    if (vivencia.dateStr.isNotBlank()) {
                        paint.color = COLOR_GOLD_DARK
                        paint.textSize = 8.5f
                        paint.typeface = pdfTypeface(true)
                        canvas.drawText("📅 ${vivencia.dateStr}", MARGIN + 14f, innerY, paint)
                        innerY += 14f
                    }

                    // Texto de la vivencia
                    if (vivencia.note.isNotBlank()) {
                        paint.color = COLOR_SLATE
                        paint.textSize = 9.5f
                        paint.typeface = pdfTypeface(false)
                        innerY = drawMultilineText(canvas, vivencia.note, MARGIN + 14f, innerY, PAGE_WIDTH - 2 * MARGIN - 28f, paint)
                        innerY += 4f
                    }

                    // Archivo no-imagen adjunto en la vivencia
                    if (isDoc) {
                        val fileName = extractFileName(vivencia.photoUri)
                        drawDocumentChip(canvas, MARGIN + 14f, innerY, PAGE_WIDTH - 2 * MARGIN - 28f, fileName)
                    }

                    currentY = vivCardTop + vivCardH + 8f

                    // Foto adjunta a la vivencia
                    if (!vivencia.photoUri.isNullOrBlank() && !isDoc) {
                        val neededH = estimateImageHeight(context, vivencia.photoUri, PAGE_WIDTH - 2 * MARGIN - 28f, 220f)
                        if (currentY + neededH + 12f > PAGE_HEIGHT - MARGIN - 35f) {
                            nextSubPage(if (isTravel) "Notas - Fotos" else "Vivencias - Fotos")
                            currentY = 74f
                        }
                        val drawnH = drawImageFromUri(context, canvas, vivencia.photoUri, MARGIN + 14f, currentY, PAGE_WIDTH - 2 * MARGIN - 28f, 220f)
                        if (drawnH > 0f) {
                            currentY += drawnH + 8f
                        }
                    }
                    currentY += 4f
                }
                currentY += 6f
            }
        }

        // 5b. GASTADO DE LA ETAPA / DÍA (Siempre visible como Alojamientos o Vivencias)
        run {
            if (currentY + 55f > PAGE_HEIGHT - MARGIN - 35f) {
                nextSubPage("Gastado")
                currentY = 74f
            }

            currentY = drawSectionBanner(canvas, currentY, "GASTADO", COLOR_GOLD_DARK, "€")

            if (stage.spentAmount <= 0.0) {
                val emptyH = 34f
                drawCardBox(canvas, MARGIN, currentY, PAGE_WIDTH - 2 * MARGIN, emptyH, COLOR_CARD_BG, COLOR_CARD_BORDER, null, 0f, 6f)
                paint.color = COLOR_MUTED
                paint.textSize = 9.5f
                paint.typeface = pdfTypeface(false)
                val emptyText = if (isTravel) "Sin gastos registrados aún para este día." else "Sin gastos registrados aún para esta etapa."
                canvas.drawText(emptyText, MARGIN + 14f, currentY + 21f, paint)
                currentY += emptyH + 12f
            } else {
                val cardH = 34f
                drawCardBox(canvas, MARGIN, currentY, PAGE_WIDTH - 2 * MARGIN, cardH, COLOR_WARM_BG, COLOR_WARM_BORDER, COLOR_GOLD_DARK, 3f, 6f)
                paint.color = COLOR_SLATE
                paint.textSize = 10f
                paint.typeface = pdfTypeface(true)
                val spentStr = String.format(java.util.Locale.US, "%.2f €", stage.spentAmount)
                canvas.drawText("Total gastado: $spentStr", MARGIN + 14f, currentY + 21f, paint)
                currentY += cardH + 10f
            }
        }

        // 6. ARCHIVOS Y DOCUMENTOS ADJUNTOS GENERALES DE LA ETAPA
        val stageAttachedFiles = parseAttachedFiles(stage.attachedFilesJson)
        if (stageAttachedFiles.isNotEmpty()) {
            if (currentY + 50f > PAGE_HEIGHT - MARGIN - 35f) {
                nextSubPage("Archivos")
                currentY = 74f
            }

            currentY = drawSectionBanner(canvas, currentY, "DOCUMENTOS Y ARCHIVOS DE LA ETAPA", COLOR_SLATE, "📁")
            val (stageImages, stageDocs) = stageAttachedFiles.partition { isImageAttachedFile(context, it) }

            // Documentos no-imagen
            for (doc in stageDocs) {
                if (currentY + 28f > PAGE_HEIGHT - MARGIN - 35f) {
                    nextSubPage("Archivos")
                    currentY = 74f
                }
                val docName = doc.name.ifBlank { extractFileName(doc.uri) }
                currentY = drawDocumentChip(canvas, MARGIN + 14f, currentY, PAGE_WIDTH - 2 * MARGIN - 28f, docName)
            }

            // Imágenes adjuntas
            for (img in stageImages) {
                val neededH = estimateImageHeight(context, img.uri, PAGE_WIDTH - 2 * MARGIN - 28f, 220f)
                if (currentY + neededH + 12f > PAGE_HEIGHT - MARGIN - 35f) {
                    nextSubPage("Archivos - Fotos")
                    currentY = 74f
                }
                val drawnH = drawImageFromUri(context, canvas, img.uri, MARGIN + 14f, currentY, PAGE_WIDTH - 2 * MARGIN - 28f, 220f)
                if (drawnH > 0f) {
                    currentY += drawnH + 8f
                }
            }
            currentY += 6f
        }

        drawEditorialFooter(canvas, currentPageNumber, isTravel, camino.title, languageMode)
        pdfDocument.finishPage(page)
        return currentPageNumber + 1
    }

    // ----------------------------------------------------
    // INFORME GLOBAL DE ESTADÍSTICAS
    // ----------------------------------------------------
    private fun drawStatsPage(
        context: Context,
        canvas: Canvas,
        isTotal: Boolean,
        camino: CaminoEntity?,
        stats: com.example.data.repository.CaminoStats,
        stages: List<StageEntity>,
        languageMode: LanguageMode = LanguageMode.ES,
        isTravelProfile: Boolean = false,
        completedRoutesCount: Int = 0,
        totalRoutesCount: Int = 0,
        totalExpenseEur: Double? = null,
        completedRoutesDetails: List<Pair<String, Int>> = emptyList()
    ) {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        val isTravel = if (isTotal) isTravelProfile else (camino?.isTravelGuide == true)

        // Cabecera Azul Marino exacto #1C4B64
        val bannerH = 175f
        paint.color = COLOR_HEADER_BG
        canvas.drawRect(0f, 0f, PAGE_WIDTH.toFloat(), bannerH, paint)

        // Doble Franja Dorada
        paint.color = COLOR_GOLD
        canvas.drawRect(0f, bannerH - 5f, PAGE_WIDTH.toFloat(), bannerH - 2f, paint)
        paint.color = COLOR_GOLD_DARK
        canvas.drawRect(0f, bannerH - 1.5f, PAGE_WIDTH.toFloat(), bannerH, paint)

        // Logo o imagen de cabecera:
        val statsIcon: Bitmap? = if (!isTravel) {
            loadTitleIconBitmap(context)
        } else if (!camino?.coverPhotoUri.isNullOrBlank()) {
            loadBitmapFromUri(context, camino.coverPhotoUri!!)
        } else {
            null
        }
        var textLeft = MARGIN
        if (statsIcon != null) {
            val maxH = 56f
            val maxW = 90f
            val scale = minOf(maxH / statsIcon.height.toFloat(), maxW / statsIcon.width.toFloat(), 1.0f)
            val iconW = statsIcon.width * scale
            val iconH = statsIcon.height * scale
            val iconPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                isFilterBitmap = true
                isDither = true
            }
            val destRect = RectF(MARGIN, 36f, MARGIN + iconW, 36f + iconH)
            canvas.drawBitmap(statsIcon, null, destRect, iconPaint)
            textLeft = MARGIN + iconW + 14f
        }

        // Títulos de Cabecera en blanco puro para máximo contraste
        paint.color = Color.WHITE
        paint.textSize = 10f
        paint.typeface = pdfTypeface(true)
        val brandPrefix = if (isTravel) "ULTREIA VIAJES" else "ULTREIA"
        canvas.drawText("$brandPrefix  •  ${tr("pdf_general_performance_report", languageMode)}", textLeft, 48f, paint)

        paint.color = Color.WHITE
        paint.textSize = 19f
        paint.typeface = pdfTypeface(true)
        val subjectTitle = if (isTotal) {
            if (isTravel) tr("pdf_balance_trips", languageMode) else tr("pdf_balance_caminos", languageMode)
        } else {
            camino?.title ?: (if (isTravel) tr("new_trip", languageMode) else tr("new_camino", languageMode))
        }
        canvas.drawText(subjectTitle, textLeft, 76f, paint)

        paint.textSize = 9.5f
        paint.typeface = pdfTypeface(false)
        paint.color = Color.WHITE
        val dateGenerated = java.text.SimpleDateFormat("dd/MM/yyyy HH:mm", java.util.Locale.getDefault()).format(java.util.Date())
        canvas.drawText("${tr("pdf_issued_validated", languageMode)} $dateGenerated", textLeft, 98f, paint)

        // 4 Tarjetas KPI Principales
        var startY = 198f
        val cardSpacing = 12f
        val cardWidth = (PAGE_WIDTH - (MARGIN * 2) - cardSpacing) / 2f
        val cardHeight = 78f

        val countableLossStages = stages.filter { it.distanceKm > 0.0 }
        val completedElevationLossM = countableLossStages.filter { it.isCompleted }.sumOf { it.elevationLossM }
        val totalElevationLossM = countableLossStages.sumOf { it.elevationLossM }
        val totalSpentStats = totalExpenseEur ?: stages.sumOf { it.spentAmount }

        if (isTotal) {
            // Fila superior centrada: Kilómetros (sin subtítulo de distancia total)
            val topCenterX = (PAGE_WIDTH - cardWidth) / 2f
            drawCenteredMetricBox(
                canvas = canvas,
                x = topCenterX,
                y = startY,
                w = cardWidth,
                h = cardHeight,
                label = tr("pdf_dist_covered", languageMode),
                value = "${String.format(java.util.Locale.US, "%.1f", stats.completedKm)} km",
                sub = "",
                accentColor = COLOR_EMERALD,
                bgColor = COLOR_EMERALD_BG,
                borderColor = COLOR_EMERALD_BORDER
            )

            startY += cardHeight + 12f

            val row2Height = maxOf(cardHeight, 40f + maxOf(1, completedRoutesDetails.size) * 15f + 10f)

            // Abajo Izquierda: Desniveles (uno encima de otro, centrado, sin subtítulo de total)
            drawStackedElevationBox(
                canvas = canvas,
                x = MARGIN,
                y = startY,
                w = cardWidth,
                h = row2Height,
                label = "Desniveles",
                positiveText = "+${stats.completedElevationGainM} m",
                negativeText = "-${completedElevationLossM} m",
                sub = "",
                accentColor = COLOR_AMBER,
                bgColor = COLOR_AMBER_BG,
                borderColor = COLOR_AMBER_BORDER
            )

            // Abajo Derecha: Listado completo de Caminos / Viajes Completados con nº de etapas en negrita
            drawCompletedRoutesBox(
                canvas = canvas,
                x = MARGIN + cardWidth + cardSpacing,
                y = startY,
                w = cardWidth,
                h = row2Height,
                label = if (isTravel) "Viajes Completados" else "Caminos Completados",
                routes = completedRoutesDetails,
                isTravel = isTravel,
                accentColor = COLOR_BLUE,
                bgColor = COLOR_BLUE_BG,
                borderColor = COLOR_BLUE_BORDER
            )

            startY += (row2Height - cardHeight)
        } else {
            // Card 1: Etapas (Azul)
            drawMetricBox(
                canvas = canvas,
                x = MARGIN,
                y = startY,
                w = cardWidth,
                h = cardHeight,
                label = if (isTravel) tr("pdf_days_completed", languageMode) else tr("pdf_stages_completed", languageMode),
                value = "${stats.completedStages} / ${stats.totalStages}",
                sub = "${stats.totalStages - stats.completedStages} ${tr("pdf_pending_to_finish", languageMode)}",
                accentColor = COLOR_BLUE,
                bgColor = COLOR_BLUE_BG,
                borderColor = COLOR_BLUE_BORDER
            )

            // Card 2: Distancia (Verde Esmeralda)
            drawMetricBox(
                canvas = canvas,
                x = MARGIN + cardWidth + cardSpacing,
                y = startY,
                w = cardWidth,
                h = cardHeight,
                label = tr("pdf_dist_covered", languageMode),
                value = "${String.format(java.util.Locale.US, "%.1f", stats.completedKm)} km",
                sub = "${tr("balance_total_dist", languageMode)} ${String.format(java.util.Locale.US, "%.1f", stats.totalKm)} km",
                accentColor = COLOR_EMERALD,
                bgColor = COLOR_EMERALD_BG,
                borderColor = COLOR_EMERALD_BORDER
            )

            startY += cardHeight + 12f

            // Card 3: Desnivel (Ámbar)
            drawMetricBox(
                canvas = canvas,
                x = MARGIN,
                y = startY,
                w = cardWidth,
                h = cardHeight,
                label = tr("pdf_gain_overcome", languageMode),
                value = "+${stats.completedElevationGainM} m",
                sub = "${tr("balance_gain", languageMode)} +${stats.totalElevationGainM} m",
                accentColor = COLOR_AMBER,
                bgColor = COLOR_AMBER_BG,
                borderColor = COLOR_AMBER_BORDER
            )

            // Card 4: Gastado Total (Dorado)
            drawMetricBox(
                canvas = canvas,
                x = MARGIN + cardWidth + cardSpacing,
                y = startY,
                w = cardWidth,
                h = cardHeight,
                label = "GASTADO",
                value = String.format(java.util.Locale.US, "%.2f €", totalSpentStats),
                sub = "",
                accentColor = COLOR_GOLD_DARK,
                bgColor = COLOR_WARM_BG,
                borderColor = COLOR_WARM_BORDER
            )
        }

        // Sección de Desglose
        startY += cardHeight + 22f
        val sectionTitle = if (isTotal) tr("pdf_consolidated_metrics", languageMode) else tr("pdf_detail_stages", languageMode)
        startY = drawSectionBanner(canvas, startY, sectionTitle, COLOR_NAVY, "📈")
        if (isTotal) {
            startY += 16f
        }

        paint.textSize = 9.5f
        paint.typeface = pdfTypeface(false)
        paint.color = COLOR_SLATE

        if (stages.isNotEmpty() && !isTotal) {
            for (st in stages.take(14)) {
                val statusBadge = if (st.isCompleted) "✓ ${tr("completed", languageMode)}" else "⏳ ${tr("stage_pending", languageMode)}"
                val dayPrefix = if (isTravel) tr("day", languageMode) else tr("stage_tips_tag", languageMode)
                val lineText = "$dayPrefix ${st.dayNumber}: ${st.origin} → ${st.destination}  |  ${st.distanceKm} km  |  +${st.elevationGainM}m  |  $statusBadge"
                canvas.drawText(lineText, MARGIN + 8f, startY, paint)
                startY += 18f
            }
        } else {
            val avgKm = if (stats.completedStages > 0) (stats.completedKm / stats.completedStages) else 0.0
            canvas.drawText("• Promedio de distancia por etapa completada: ${String.format(java.util.Locale.US, "%.1f", avgKm)} km", MARGIN + 8f, startY, paint)
            startY += 18f
            val avgElev = if (stats.completedStages > 0) stats.completedElevationGainM / stats.completedStages else 0
            canvas.drawText("• Desnivel medio superado por jornada: +$avgElev metros", MARGIN + 8f, startY, paint)
            startY += 18f
            canvas.drawText("• Cumplimiento del plan de viaje: ${stats.completedStages} jornadas efectivas registradas en Ultreia", MARGIN + 8f, startY, paint)
            startY += 18f
            canvas.drawText("• Total gastado: ${String.format(java.util.Locale.US, "%.2f", totalSpentStats)} €", MARGIN + 8f, startY, paint)
        }

        // Footer
        drawEditorialFooter(canvas, 1, isTravel, camino?.title ?: "", languageMode)
        if (isTravel && statsIcon != null) {
            try { statsIcon.recycle() } catch (_: Exception) {}
        }
    }

    // ----------------------------------------------------
    // COMPONENTES EDITORIALES COMUNES
    // ----------------------------------------------------
    private fun drawSectionBanner(
        canvas: Canvas,
        y: Float,
        title: String,
        accentColor: Int,
        iconLabel: String = ""
    ): Float {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)

        // Píldora de color del acento
        paint.color = accentColor
        canvas.drawRoundRect(RectF(MARGIN, y, MARGIN + 4f, y + 15f), 2f, 2f, paint)

        // Título de la sección
        paint.color = COLOR_SLATE
        paint.textSize = 11.5f
        paint.typeface = pdfTypeface(true)
        val text = if (iconLabel.isNotBlank()) "$iconLabel  $title" else title
        canvas.drawText(text, MARGIN + 10f, y + 12f, paint)

        // Línea divisoria elegante
        val textWidth = paint.measureText(text)
        paint.color = COLOR_CARD_BORDER
        paint.strokeWidth = 0.8f
        canvas.drawLine(MARGIN + 16f + textWidth, y + 8f, PAGE_WIDTH - MARGIN, y + 8f, paint)

        return y + 22f
    }

    private fun drawCardBox(
        canvas: Canvas,
        x: Float,
        y: Float,
        w: Float,
        h: Float,
        bgColor: Int = COLOR_CARD_BG,
        borderColor: Int = COLOR_CARD_BORDER,
        accentColor: Int? = null,
        accentWidth: Float = 4f,
        cornerRadius: Float = 8f
    ) {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        val rect = RectF(x, y, x + w, y + h)

        // Fondo de la tarjeta
        paint.color = bgColor
        paint.style = Paint.Style.FILL
        canvas.drawRoundRect(rect, cornerRadius, cornerRadius, paint)

        // Borde
        paint.color = borderColor
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 1f
        canvas.drawRoundRect(rect, cornerRadius, cornerRadius, paint)

        // Franja lateral de acento de color
        if (accentColor != null) {
            paint.style = Paint.Style.FILL
            paint.color = accentColor
            val accentRect = RectF(x, y, x + accentWidth, y + h)
            canvas.drawRoundRect(accentRect, 2f, 2f, paint)
        }
    }

    private fun drawMetricBox(
        canvas: Canvas,
        x: Float,
        y: Float,
        w: Float,
        h: Float,
        label: String,
        value: String,
        sub: String = "",
        accentColor: Int,
        bgColor: Int = COLOR_CARD_BG,
        borderColor: Int = COLOR_CARD_BORDER
    ) {
        drawCardBox(canvas, x, y, w, h, bgColor, borderColor, accentColor, accentWidth = 4f, cornerRadius = 8f)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)

        // Etiqueta
        paint.color = COLOR_MUTED
        paint.textSize = 8f
        paint.typeface = pdfTypeface(true)
        canvas.drawText(label.uppercase(), x + 10f, y + 16f, paint)

        // Valor principal
        paint.color = COLOR_SLATE
        paint.textSize = 14f
        paint.typeface = pdfTypeface(true)
        canvas.drawText(value, x + 10f, y + 34f, paint)

        // Subtítulo
        if (sub.isNotBlank()) {
            paint.color = COLOR_MUTED
            paint.textSize = 7.5f
            paint.typeface = pdfTypeface(false)
            canvas.drawText(sub, x + 10f, y + 46f, paint)
        }
    }

    private fun drawCenteredMetricBox(
        canvas: Canvas,
        x: Float,
        y: Float,
        w: Float,
        h: Float,
        label: String,
        value: String,
        sub: String = "",
        accentColor: Int,
        bgColor: Int = COLOR_CARD_BG,
        borderColor: Int = COLOR_CARD_BORDER
    ) {
        drawCardBox(canvas, x, y, w, h, bgColor, borderColor, accentColor, accentWidth = 4f, cornerRadius = 8f)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        paint.textAlign = Paint.Align.CENTER
        val centerX = x + w / 2f
        val maxTextW = w - 20f

        // Calcular tamaño óptimo del valor principal para ocupar el máximo sin desbordar
        var valSize = 22f
        paint.typeface = pdfTypeface(true)
        paint.textSize = valSize
        while (valSize > 10f && paint.measureText(value) > maxTextW) {
            valSize -= 0.5f
            paint.textSize = valSize
        }

        // Calcular tamaño óptimo del subtítulo
        var subSize = 8.5f
        if (sub.isNotBlank()) {
            paint.typeface = pdfTypeface(false)
            paint.textSize = subSize
            while (subSize > 6.5f && paint.measureText(sub) > maxTextW) {
                subSize -= 0.5f
                paint.textSize = subSize
            }
        }

        val labelSize = 11.5f
        val blockHeight = if (sub.isNotBlank()) labelSize + 8f + valSize + 12f + subSize else labelSize + 10f + valSize
        val topOffset = ((h - blockHeight) / 2f).coerceAtLeast(8f)

        // Etiqueta centrada (más grande y clara)
        paint.color = COLOR_MUTED
        paint.textSize = labelSize
        paint.typeface = pdfTypeface(true)
        canvas.drawText(label.uppercase(), centerX, y + topOffset + labelSize * 0.85f, paint)

        // Valor principal centrado
        paint.color = COLOR_SLATE
        paint.textSize = valSize
        paint.typeface = pdfTypeface(true)
        val valueY = y + topOffset + labelSize + 10f + valSize * 0.85f
        canvas.drawText(value, centerX, valueY, paint)

        // Subtítulo centrado
        if (sub.isNotBlank()) {
            paint.color = COLOR_MUTED
            paint.textSize = subSize
            paint.typeface = pdfTypeface(false)
            canvas.drawText(sub, centerX, valueY + 13f, paint)
        }
    }

    private fun drawStackedElevationBox(
        canvas: Canvas,
        x: Float,
        y: Float,
        w: Float,
        h: Float,
        label: String,
        positiveText: String,
        negativeText: String,
        sub: String = "",
        accentColor: Int,
        bgColor: Int = COLOR_CARD_BG,
        borderColor: Int = COLOR_CARD_BORDER
    ) {
        drawCardBox(canvas, x, y, w, h, bgColor, borderColor, accentColor, accentWidth = 4f, cornerRadius = 8f)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        paint.textAlign = Paint.Align.CENTER
        val centerX = x + w / 2f
        val maxTextW = w - 20f

        var valSize = 16f
        paint.typeface = pdfTypeface(true)
        paint.textSize = valSize
        while (valSize > 10f && (paint.measureText(positiveText) > maxTextW || paint.measureText(negativeText) > maxTextW)) {
            valSize -= 0.5f
            paint.textSize = valSize
        }

        var subSize = 8f
        if (sub.isNotBlank()) {
            paint.typeface = pdfTypeface(false)
            paint.textSize = subSize
            while (subSize > 6.5f && paint.measureText(sub) > maxTextW) {
                subSize -= 0.5f
                paint.textSize = subSize
            }
        }

        val labelSize = 11.5f
        val lineGap = 6f
        val blockHeight = labelSize + 10f + valSize + lineGap + valSize + (if (sub.isNotBlank()) 10f + subSize else 0f)
        val topOffset = ((h - blockHeight) / 2f).coerceAtLeast(8f)

        // Etiqueta centrada (más grande y clara)
        paint.color = COLOR_MUTED
        paint.textSize = labelSize
        paint.typeface = pdfTypeface(true)
        canvas.drawText(label.uppercase(), centerX, y + topOffset + labelSize * 0.85f, paint)

        // Positivo centrado
        paint.color = COLOR_SLATE
        paint.textSize = valSize
        paint.typeface = pdfTypeface(true)
        val posY = y + topOffset + labelSize + 10f + valSize * 0.85f
        canvas.drawText(positiveText, centerX, posY, paint)

        // Negativo centrado debajo del positivo
        val negY = posY + valSize + lineGap
        canvas.drawText(negativeText, centerX, negY, paint)

        // Subtítulo centrado
        if (sub.isNotBlank()) {
            paint.color = COLOR_MUTED
            paint.textSize = subSize
            paint.typeface = pdfTypeface(false)
            canvas.drawText(sub, centerX, negY + 12f, paint)
        }
    }

    private fun drawCompletedRoutesBox(
        canvas: Canvas,
        x: Float,
        y: Float,
        w: Float,
        h: Float,
        label: String,
        routes: List<Pair<String, Int>>,
        isTravel: Boolean,
        accentColor: Int,
        bgColor: Int = COLOR_CARD_BG,
        borderColor: Int = COLOR_CARD_BORDER
    ) {
        drawCardBox(canvas, x, y, w, h, bgColor, borderColor, accentColor, accentWidth = 4f, cornerRadius = 8f)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        val centerX = x + w / 2f
        val maxTextW = w - 18f

        // Título centrado (más grande y claro)
        paint.textAlign = Paint.Align.CENTER
        paint.color = COLOR_MUTED
        paint.textSize = 11.5f
        paint.typeface = pdfTypeface(true)
        canvas.drawText(label.uppercase(), centerX, y + 20f, paint)

        if (routes.isEmpty()) {
            paint.color = COLOR_SLATE
            paint.textSize = 9.5f
            paint.typeface = pdfTypeface(false)
            canvas.drawText("Ninguno completado todavía", centerX, y + h / 2f + 6f, paint)
            return
        }

        paint.textAlign = Paint.Align.LEFT
        var lineY = y + 38f
        for ((routeTitle, stageCount) in routes) {
            val unit = if (isTravel) {
                if (stageCount == 1) "día" else "días"
            } else {
                if (stageCount == 1) "etapa" else "etapas"
            }
            val countPart = "  ($stageCount $unit)"

            var lineSize = 9.5f
            paint.textSize = lineSize
            paint.typeface = pdfTypeface(true)
            val countW = paint.measureText(countPart)
            paint.typeface = pdfTypeface(false)
            var nameText = routeTitle
            var nameW = paint.measureText(nameText)

            while (lineSize > 7.5f && (nameW + countW) > maxTextW) {
                lineSize -= 0.5f
                paint.textSize = lineSize
                paint.typeface = pdfTypeface(true)
                val cw = paint.measureText(countPart)
                paint.typeface = pdfTypeface(false)
                nameW = paint.measureText(nameText)
                if ((nameW + cw) <= maxTextW) break
            }

            paint.typeface = pdfTypeface(true)
            val finalCountW = paint.measureText(countPart)
            paint.typeface = pdfTypeface(false)
            while (nameText.length > 3 && (paint.measureText(nameText) + finalCountW) > maxTextW) {
                nameText = nameText.dropLast(2) + "…"
            }
            val finalNameW = paint.measureText(nameText)
            val totalLineW = finalNameW + finalCountW
            val startX = x + (w - totalLineW) / 2f

            paint.color = COLOR_SLATE
            paint.typeface = pdfTypeface(false)
            canvas.drawText(nameText, startX, lineY, paint)

            paint.typeface = pdfTypeface(true)
            canvas.drawText(countPart, startX + finalNameW, lineY, paint)

            lineY += 15f
        }
    }

    private fun drawDocumentChip(
        canvas: Canvas,
        x: Float,
        y: Float,
        maxWidth: Float,
        fileName: String
    ): Float {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        val chipH = 22f
        val text = "📎  Archivo adjunto: $fileName"
        paint.textSize = 8.5f
        paint.typeface = pdfTypeface(false)

        val textWidth = paint.measureText(text)
        val chipW = minOf(textWidth + 20f, maxWidth)
        val chipRect = RectF(x, y, x + chipW, y + chipH)

        // Fondo y borde
        paint.color = COLOR_BLUE_BG
        canvas.drawRoundRect(chipRect, 4f, 4f, paint)
        paint.color = COLOR_BLUE_BORDER
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 1f
        canvas.drawRoundRect(chipRect, 4f, 4f, paint)

        // Texto
        paint.style = Paint.Style.FILL
        paint.color = COLOR_SLATE
        val ellipText = if (textWidth > chipW - 14f) text.take(38) + "..." else text
        canvas.drawText(ellipText, x + 8f, y + 14.5f, paint)

        return y + chipH + 6f
    }

    private fun drawEditorialFooter(
        canvas: Canvas,
        pageNumber: Int,
        isTravel: Boolean,
        caminoTitle: String = "",
        languageMode: LanguageMode = LanguageMode.ES
    ) {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)

        // Línea divisoria inferior
        paint.color = COLOR_CARD_BORDER
        paint.strokeWidth = 0.8f
        canvas.drawLine(MARGIN, PAGE_HEIGHT - 34f, PAGE_WIDTH - MARGIN, PAGE_HEIGHT - 34f, paint)

        // Marca de la guía (solo el nombre del Camino sin Ultreia Memorias)
        paint.color = COLOR_MUTED
        paint.textSize = 8.5f
        paint.typeface = pdfTypeface(false)
        val guideBrand = if (caminoTitle.isNotBlank()) caminoTitle else if (isTravel) tr("app_subtitle_trip", languageMode) else tr("app_subtitle", languageMode)
        canvas.drawText(guideBrand, MARGIN, PAGE_HEIGHT - 20f, paint)

        // Píldora de número de página
        val pageWord = when (languageMode) {
            LanguageMode.ES -> "Página"
            LanguageMode.EN -> "Page"
            LanguageMode.FR -> "Page"
            LanguageMode.IT -> "Pagina"
            LanguageMode.ZH -> "第"
            LanguageMode.NL -> "Pagina"
            LanguageMode.DE -> "Seite"
            LanguageMode.PL -> "Strona"
            LanguageMode.KO -> "페이지"
            LanguageMode.PT -> "Página"
        }
        val pageText = when (languageMode) {
            LanguageMode.ZH -> "第 $pageNumber 页"
            LanguageMode.KO -> "$pageNumber 페이지"
            else -> "$pageWord $pageNumber"
        }
        val pageW = paint.measureText(pageText)
        val pillRect = RectF(PAGE_WIDTH - MARGIN - pageW - 12f, PAGE_HEIGHT - 29f, PAGE_WIDTH - MARGIN, PAGE_HEIGHT - 13f)
        paint.color = COLOR_CARD_BG
        canvas.drawRoundRect(pillRect, 4f, 4f, paint)
        paint.color = COLOR_CARD_BORDER
        paint.style = Paint.Style.STROKE
        canvas.drawRoundRect(pillRect, 4f, 4f, paint)

        paint.style = Paint.Style.FILL
        paint.color = COLOR_SLATE
        canvas.drawText(pageText, PAGE_WIDTH - MARGIN - pageW - 6f, PAGE_HEIGHT - 19.5f, paint)
    }

    // ----------------------------------------------------
    // DETECCIÓN DE ARCHIVOS (IMÁGENES VS DOCUMENTOS)
    // ----------------------------------------------------
    private fun checkIsImage(
        context: Context,
        mimeType: String?,
        fileName: String?,
        uriStr: String?
    ): Boolean {
        val mime = (mimeType ?: "").lowercase().trim()
        val name = (fileName ?: "").lowercase().trim()
        val uri = (uriStr ?: "").lowercase().trim()

        if (mime.startsWith("image/")) return true

        val imageExtensions = listOf(".jpg", ".jpeg", ".png", ".webp", ".bmp", ".gif")
        if (imageExtensions.any { name.endsWith(it) || uri.endsWith(it) || uri.contains("$it?") || uri.contains(it) }) {
            return true
        }

        if (!uriStr.isNullOrBlank()) {
            try {
                val parsedUri = Uri.parse(uriStr)
                val resolvedMime = context.contentResolver.getType(parsedUri)
                if (!resolvedMime.isNullOrBlank() && resolvedMime.startsWith("image/")) {
                    return true
                }
            } catch (_: Exception) {}
        }

        return false
    }

    private fun isImageAttachedFile(context: Context, file: AttachedFile): Boolean {
        return checkIsImage(context, file.mimeType, file.name, file.uri)
    }

    private fun extractFileName(uriOrPath: String?): String {
        if (uriOrPath.isNullOrBlank()) return "archivo"
        return try {
            val uri = Uri.parse(uriOrPath)
            val path = uri.path ?: uriOrPath
            val name = path.substringAfterLast('/')
            if (name.isNotBlank()) name else "archivo"
        } catch (_: Exception) {
            "archivo"
        }
    }

    private fun parseAgendaItems(json: String?): List<AgendaItem> {
        if (json.isNullOrBlank()) return emptyList()
        return try {
            val array = org.json.JSONArray(json)
            val res = mutableListOf<AgendaItem>()
            for (i in 0 until array.length()) {
                val obj = array.getJSONObject(i)
                val filesArray = obj.optJSONArray("files") ?: org.json.JSONArray()
                val filesList = mutableListOf<AttachedFile>()
                for (j in 0 until filesArray.length()) {
                    val fObj = filesArray.getJSONObject(j)
                    filesList.add(
                        AttachedFile(
                            id = fObj.optString("id", java.util.UUID.randomUUID().toString()),
                            name = fObj.optString("name", "Archivo"),
                            uri = fObj.optString("uri", ""),
                            mimeType = fObj.optString("mimeType", "")
                        )
                    )
                }
                res.add(
                    AgendaItem(
                        id = obj.optString("id", java.util.UUID.randomUUID().toString()),
                        time = obj.optString("time", "08:00"),
                        title = obj.optString("title", "Actividad"),
                        description = obj.optString("description", ""),
                        files = filesList,
                        timestamp = obj.optLong("timestamp", System.currentTimeMillis())
                    )
                )
            }
            res.sortedBy { it.time }
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun parseVivencias(json: String?, fallbackNotes: String = "", fallbackPhotoUri: String? = null): List<VivenciaItem> {
        val list = mutableListOf<VivenciaItem>()
        if (!json.isNullOrBlank()) {
            try {
                val array = org.json.JSONArray(json)
                for (i in 0 until array.length()) {
                    val obj = array.getJSONObject(i)
                    list.add(
                        VivenciaItem(
                            id = obj.optString("id", java.util.UUID.randomUUID().toString()),
                            note = obj.optString("note", ""),
                            photoUri = obj.optString("photoUri").takeIf { it.isNotBlank() },
                            dateStr = obj.optString("dateStr", ""),
                            timestamp = obj.optLong("timestamp", System.currentTimeMillis())
                        )
                    )
                }
            } catch (_: Exception) {}
        }
        if (list.isEmpty() && (fallbackNotes.isNotBlank() || !fallbackPhotoUri.isNullOrBlank())) {
            list.add(
                VivenciaItem(
                    id = "legacy_vivencia",
                    note = fallbackNotes,
                    photoUri = fallbackPhotoUri,
                    dateStr = "",
                    timestamp = System.currentTimeMillis()
                )
            )
        }
        return list
    }

    private fun parseAttachedFiles(json: String?): List<AttachedFile> {
        if (json.isNullOrBlank()) return emptyList()
        return try {
            val array = org.json.JSONArray(json)
            val res = mutableListOf<AttachedFile>()
            for (i in 0 until array.length()) {
                val obj = array.getJSONObject(i)
                res.add(
                    AttachedFile(
                        id = obj.optString("id", i.toString()),
                        name = obj.optString("name", "Documento"),
                        uri = obj.optString("uri", ""),
                        mimeType = obj.optString("mimeType", ""),
                        sizeBytes = obj.optLong("sizeBytes", 0),
                        addedAt = obj.optLong("addedAt", System.currentTimeMillis())
                    )
                )
            }
            res
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun openInputStreamForUri(context: Context, uri: Uri): java.io.InputStream? {
        return try {
            if (uri.scheme == "file" || uri.scheme == null) {
                val file = File(uri.path ?: uri.toString())
                if (file.exists()) file.inputStream() else context.contentResolver.openInputStream(uri)
            } else {
                context.contentResolver.openInputStream(uri)
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun estimateImageHeight(
        context: Context,
        uriStr: String,
        maxWidth: Float,
        maxHeight: Float
    ): Float {
        if (uriStr.isBlank()) return 0f
        return try {
            val uri = Uri.parse(uriStr)
            val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            openInputStreamForUri(context, uri)?.use { stream ->
                BitmapFactory.decodeStream(stream, null, boundsOpts)
            } ?: return 0f

            val origW = boundsOpts.outWidth
            val origH = boundsOpts.outHeight
            if (origW <= 0 || origH <= 0) return 0f

            val scale = minOf(maxWidth / origW.toFloat(), maxHeight / origH.toFloat(), 1.0f)
            (origH * scale) + 12f
        } catch (_: Exception) {
            0f
        }
    }

    private fun drawImageFromUri(
        context: Context,
        canvas: Canvas,
        uriStr: String,
        x: Float,
        y: Float,
        maxWidth: Float,
        maxHeight: Float
    ): Float {
        if (uriStr.isBlank()) return 0f
        return try {
            val uri = Uri.parse(uriStr)
            val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            openInputStreamForUri(context, uri)?.use { stream ->
                BitmapFactory.decodeStream(stream, null, boundsOpts)
            } ?: return 0f

            val origW = boundsOpts.outWidth
            val origH = boundsOpts.outHeight
            if (origW <= 0 || origH <= 0) return 0f

            var sampleSize = 1
            while (origW / (sampleSize * 2) >= maxWidth && origH / (sampleSize * 2) >= maxHeight) {
                sampleSize *= 2
            }

            val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
            val bitmap = openInputStreamForUri(context, uri)?.use { stream ->
                BitmapFactory.decodeStream(stream, null, decodeOpts)
            } ?: return 0f

            val scale = minOf(maxWidth / bitmap.width.toFloat(), maxHeight / bitmap.height.toFloat(), 1.0f)
            val drawW = bitmap.width * scale
            val drawH = bitmap.height * scale

            val paint = Paint(Paint.ANTI_ALIAS_FLAG)
            val frameRect = RectF(x, y, x + drawW + 6f, y + drawH + 6f)
            paint.color = COLOR_CARD_BG
            canvas.drawRoundRect(frameRect, 6f, 6f, paint)

            paint.color = COLOR_CARD_BORDER
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = 1f
            canvas.drawRoundRect(frameRect, 6f, 6f, paint)

            paint.style = Paint.Style.FILL
            val imageRect = RectF(x + 3f, y + 3f, x + 3f + drawW, y + 3f + drawH)
            canvas.drawBitmap(bitmap, null, imageRect, paint)

            bitmap.recycle()
            drawH + 12f
        } catch (_: Exception) {
            0f
        }
    }

    private val tileMemoryCache = ConcurrentHashMap<String, Bitmap>()

    private fun lonToTileX(lon: Double, zoom: Int): Double = (lon + 180.0) / 360.0 * (1 shl zoom)

    private fun latToMercatorY(lat: Double, zoom: Int): Double {
        val sinLat = Math.sin(Math.toRadians(lat.coerceIn(-85.0511, 85.0511)))
        return (0.5 - Math.log((1.0 + sinLat) / (1.0 - sinLat)) / (4.0 * Math.PI)) * (1 shl zoom)
    }

    private fun calculateBestZoom(
        minLat: Double,
        maxLat: Double,
        minLon: Double,
        maxLon: Double,
        minZ: Int,
        maxZ: Int,
        maxTiles: Int
    ): Int {
        var bestZoom = minZ
        for (z in maxZ downTo minZ) {
            val x1 = Math.floor(lonToTileX(minLon, z)).toInt()
            val x2 = Math.floor(lonToTileX(maxLon, z)).toInt()
            val y1 = Math.floor(latToMercatorY(maxLat, z)).toInt()
            val y2 = Math.floor(latToMercatorY(minLat, z)).toInt()
            val countX = Math.abs(x2 - x1) + 1
            val countY = Math.abs(y2 - y1) + 1
            if (countX <= 4 && countY <= 4 && (countX * countY) <= maxTiles) {
                bestZoom = z
                break
            }
        }
        return bestZoom
    }

    private fun downloadTile(context: Context, zoom: Int, x: Int, y: Int): Bitmap? {
        val cacheKey = "roadmap-$zoom-$x-$y"
        tileMemoryCache[cacheKey]?.let { return it }

        val cacheDir = File(context.cacheDir, "roadmap_tiles")
        if (!cacheDir.exists()) cacheDir.mkdirs()
        val tileFile = File(cacheDir, "$cacheKey.png")
        if (tileFile.exists() && tileFile.length() > 0) {
            val bmp = BitmapFactory.decodeFile(tileFile.absolutePath)
            if (bmp != null) {
                tileMemoryCache[cacheKey] = bmp
                return bmp
            }
        }

        // No usar tile.openstreetmap.org masivamente para PDF; usar esquema 2D local si no hay satélite
        return null
    }

    private fun downloadTileHd(context: Context, zoom: Int, x: Int, y: Int): Bitmap? {
        val cacheKey = "roadmap-hd-$zoom-$x-$y"
        tileMemoryCache[cacheKey]?.let { return it }

        val cacheDir = File(context.cacheDir, "roadmap_tiles")
        if (!cacheDir.exists()) cacheDir.mkdirs()
        val tileFile = File(cacheDir, "$cacheKey.png")
        if (tileFile.exists() && tileFile.length() > 0) {
            val bmp = BitmapFactory.decodeFile(tileFile.absolutePath)
            if (bmp != null) {
                tileMemoryCache[cacheKey] = bmp
                return bmp
            }
        }

        // No usar tile.openstreetmap.org masivamente para PDF
        return null
    }

    private fun getHighResMapBitmap(
        context: Context,
        minLat: Double,
        maxLat: Double,
        minLon: Double,
        maxLon: Double,
        zoom: Int,
        targetW: Int,
        targetH: Int,
        maxTiles: Int = 49
    ): Bitmap {
        val minTX = Math.floor(lonToTileX(minLon, zoom)).toInt()
        val maxTX = Math.floor(lonToTileX(maxLon, zoom)).toInt()
        val minTY = Math.floor(latToMercatorY(maxLat, zoom)).toInt()
        val maxTY = Math.floor(latToMercatorY(minLat, zoom)).toInt()

        val numX = (maxTX - minTX + 1).coerceAtLeast(1)
        val numY = (maxTY - minTY + 1).coerceAtLeast(1)

        if (numX * numY > maxTiles) {
            return generate2DPrintReliefBitmap(targetW, targetH)
        }

        val coords = mutableListOf<Pair<Int, Int>>()
        for (tx in minTX..maxTX) {
            for (ty in minTY..maxTY) {
                coords.add(tx to ty)
            }
        }

        val tileMap = ConcurrentHashMap<Pair<Int, Int>, Bitmap>()
        val pool = java.util.concurrent.Executors.newFixedThreadPool(6)
        try {
            val futures = coords.map { pair ->
                pool.submit {
                    val bmp = downloadTileHd(context, zoom, pair.first, pair.second)
                    if (bmp != null) tileMap[pair] = bmp
                }
            }
            futures.forEach { try { it.get() } catch (_: Exception) {} }
        } finally {
            pool.shutdownNow()
        }

        if (tileMap.isEmpty()) {
            return generate2DPrintReliefBitmap(targetW, targetH)
        }

        // Preservar resolución HD 512px si la mayoría de teselas son scale=2
        val tilePx = if (tileMap.values.any { it.width >= 512 }) 512 else 256
        val stitched = Bitmap.createBitmap(numX * tilePx, numY * tilePx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(stitched)
        val bgPaint = Paint().apply { color = Color.rgb(245, 247, 250) }
        canvas.drawRect(0f, 0f, stitched.width.toFloat(), stitched.height.toFloat(), bgPaint)

        for ((pair, tile) in tileMap) {
            val dx = (pair.first - minTX) * tilePx
            val dy = (pair.second - minTY) * tilePx
            val dst = Rect(dx, dy, dx + tilePx, dy + tilePx)
            canvas.drawBitmap(tile, null, dst, Paint(Paint.ANTI_ALIAS_FLAG).apply { isFilterBitmap = true })
        }

        val x1 = ((lonToTileX(minLon, zoom) - minTX) * tilePx).toFloat().coerceIn(0f, (numX * tilePx).toFloat())
        val x2 = ((lonToTileX(maxLon, zoom) - minTX) * tilePx).toFloat().coerceIn(0f, (numX * tilePx).toFloat())
        val y1 = ((latToMercatorY(maxLat, zoom) - minTY) * tilePx).toFloat().coerceIn(0f, (numY * tilePx).toFloat())
        val y2 = ((latToMercatorY(minLat, zoom) - minTY) * tilePx).toFloat().coerceIn(0f, (numY * tilePx).toFloat())

        val cropW = (x2 - x1).toInt().coerceAtLeast(1)
        val cropH = (y2 - y1).toInt().coerceIn(1, stitched.height - y1.toInt().coerceAtLeast(0)).coerceAtLeast(1)
        val safeX1 = x1.toInt().coerceIn(0, (stitched.width - 1).coerceAtLeast(0))
        val safeY1 = y1.toInt().coerceIn(0, (stitched.height - 1).coerceAtLeast(0))
        val safeW = cropW.coerceAtMost(stitched.width - safeX1).coerceAtLeast(1)
        val safeH = cropH.coerceAtMost(stitched.height - safeY1).coerceAtLeast(1)

        return try {
            Bitmap.createBitmap(stitched, safeX1, safeY1, safeW, safeH)
        } catch (_: Exception) {
            stitched
        }
    }

    private fun drawMajorCityLabels(
        canvas: Canvas,
        minLat: Double,
        maxLat: Double,
        minLon: Double,
        maxLon: Double,
        projectX: (Double) -> Float,
        projectY: (Double) -> Float
    ) {
        val majorCities = listOf(
            Triple("Madrid", 40.4168, -3.7038),
            Triple("Barcelona", 41.3851, 2.1734),
            Triple("Santiago", 42.8782, -8.5448),
            Triple("Oviedo", 43.3619, -5.8494),
            Triple("Bilbao", 43.2630, -2.9350),
            Triple("Pamplona", 42.8125, -1.6458),
            Triple("Burgos", 42.3440, -3.6969),
            Triple("León", 42.5987, -5.5671),
            Triple("Zaragoza", 41.6488, -0.8891),
            Triple("Valencia", 39.4699, -0.3763),
            Triple("Sevilla", 37.3891, -5.9845),
            Triple("Málaga", 36.7213, -4.4214),
            Triple("Lisboa", 38.7223, -9.1393),
            Triple("Oporto", 41.1579, -8.6291),
            Triple("París", 48.8566, 2.3522),
            Triple("Burdeos", 44.8378, -0.5792),
            Triple("Toulouse", 43.6047, 1.4442),
            Triple("Palma", 39.5696, 2.6502),
            Triple("Las Palmas", 28.1235, -15.4363),
            Triple("S.C. Tenerife", 28.4636, -16.2518),
            Triple("Marrakech", 31.6295, -7.9811),
            Triple("Tánger", 35.7595, -5.8340),
            Triple("Londres", 51.5074, -0.1278),
            Triple("Roma", 41.9028, 12.4964),
            Triple("Berlín", 52.5200, 13.4050),
            Triple("Ámsterdam", 52.3676, 4.9041),
            Triple("Zúrich", 47.3769, 8.5417),
            Triple("Nueva York", 40.7128, -74.0060),
            Triple("Los Ángeles", 34.0522, -118.2437),
            Triple("Chicago", 41.8781, -87.6298),
            Triple("Toronto", 43.6532, -79.3832),
            Triple("Vancouver", 49.2827, -123.1207),
            Triple("Ciudad de México", 19.4326, -99.1332),
            Triple("San José", 9.9281, -84.0907),
            Triple("Bogotá", 4.7110, -74.0721),
            Triple("Lima", -12.0464, -77.0428),
            Triple("Buenos Aires", -34.6037, -58.3816),
            Triple("Santiago de Chile", -33.4489, -70.6693),
            Triple("Río de Janeiro", -22.9068, -43.1729),
            Triple("Tokio", 35.6762, 139.6503),
            Triple("Seúl", 37.5665, 126.9780),
            Triple("Pekín", 39.9042, 116.4074),
            Triple("Bangkok", 13.7563, 100.5018),
            Triple("Nueva Delhi", 28.6139, 77.2090),
            Triple("Dubái", 25.2048, 55.2708),
            Triple("Sídney", -33.8688, 151.2093),
            Triple("Auckland", -36.8485, 174.7633)
        )

        val placedBoxes = mutableListOf<RectF>()
        val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(30, 41, 59)
            textSize = 7.5f
            typeface = pdfTypeface(true)
        }
        val haloPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(230, 255, 255, 255)
            textSize = 7.5f
            typeface = pdfTypeface(true)
            style = Paint.Style.STROKE
            strokeWidth = 2.4f
        }
        val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(71, 85, 105)
        }

        for ((name, lat, lon) in majorCities) {
            if (lat !in minLat..maxLat || lon !in minLon..maxLon) continue
            val x = projectX(lon)
            val y = projectY(lat)
            val tw = textPaint.measureText(name)
            val box = RectF(x - 2f, y - 10f, x + tw + 6f, y + 3f)
            if (placedBoxes.any { RectF.intersects(it, box) }) continue
            placedBoxes.add(box)
            canvas.drawCircle(x, y, 1.8f, dotPaint)
            canvas.drawText(name, x + 4f, y - 1.5f, haloPaint)
            canvas.drawText(name, x + 4f, y - 1.5f, textPaint)
        }
    }

    /**
     * Generador de fondo de mapa 2D en vista cenital (plana) optimizado específicamente
     * para impresión en papel (ahorro de tinta, contraste alto y curvas de nivel ortogonales).
     */
    private fun generate2DPrintReliefBitmap(w: Int, h: Int): Bitmap {
        val safeW = w.coerceAtLeast(120)
        val safeH = h.coerceAtLeast(80)
        val bitmap = Bitmap.createBitmap(safeW, safeH, Bitmap.Config.ARGB_8888)
        val c = Canvas(bitmap)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)

        // Fondo claro en tonos papel de alta calidad (evita manchas oscuras al imprimir)
        val gradient = LinearGradient(
            0f, 0f, 0f, safeH.toFloat(),
            intArrayOf(Color.rgb(250, 252, 254), Color.rgb(243, 246, 250), Color.rgb(238, 243, 248)),
            null, Shader.TileMode.CLAMP
        )
        p.shader = gradient
        c.drawRect(0f, 0f, safeW.toFloat(), safeH.toFloat(), p)
        p.shader = null

        // Cuadrícula cartográfica 2D ortogonal fina
        p.style = Paint.Style.STROKE
        p.strokeWidth = 0.6f
        p.color = Color.rgb(226, 232, 240)
        var gx = 0
        while (gx < safeW) {
            c.drawLine(gx.toFloat(), 0f, gx.toFloat(), safeH.toFloat(), p)
            gx += 40
        }
        var gy = 0
        while (gy < safeH) {
            c.drawLine(0f, gy.toFloat(), safeW.toFloat(), gy.toFloat(), p)
            gy += 40
        }

        // Curvas de nivel topográficas 2D ortogonales (vista de pájaro plana)
        p.strokeWidth = 0.8f
        p.color = Color.argb(45, 100, 116, 139)
        val numCurves = 5
        for (i in 1..numCurves) {
            val yBase = (safeH * i) / (numCurves + 1f)
            val path = Path()
            path.moveTo(0f, yBase)
            path.cubicTo(
                safeW * 0.25f, yBase - 10f + (i * 2),
                safeW * 0.75f, yBase + 10f - (i * 2),
                safeW.toFloat(), yBase
            )
            c.drawPath(path, p)
        }

        // Flecha indicadora de Norte plano ortogonal (cenital)
        p.style = Paint.Style.FILL
        p.color = Color.argb(120, 71, 85, 105)
        p.textSize = 8f
        p.typeface = pdfTypeface(true)
        c.drawText("↑ N", safeW - 24f, 16f, p)

        return bitmap
    }

    private fun getSatelliteOrReliefBitmap(
        context: Context,
        minLat: Double,
        maxLat: Double,
        minLon: Double,
        maxLon: Double,
        zoom: Int,
        targetW: Int,
        targetH: Int
    ): Bitmap {
        val minTX = Math.floor(lonToTileX(minLon, zoom)).toInt()
        val maxTX = Math.floor(lonToTileX(maxLon, zoom)).toInt()
        val minTY = Math.floor(latToMercatorY(maxLat, zoom)).toInt()
        val maxTY = Math.floor(latToMercatorY(minLat, zoom)).toInt()

        val numX = (maxTX - minTX + 1).coerceAtLeast(1)
        val numY = (maxTY - minTY + 1).coerceAtLeast(1)

        // Si se requieren más de 16 teselas, recurrir al fondo cartográfico 2D para evitar sobrecarga
        if (numX * numY > 16) {
            return generate2DPrintReliefBitmap(targetW, targetH)
        }

        val stitched = Bitmap.createBitmap(numX * 256, numY * 256, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(stitched)
        var anyTileSuccess = false

        for (tx in minTX..maxTX) {
            for (ty in minTY..maxTY) {
                val tile = downloadTile(context, zoom, tx, ty)
                if (tile != null) {
                    anyTileSuccess = true
                    canvas.drawBitmap(tile, ((tx - minTX) * 256).toFloat(), ((ty - minTY) * 256).toFloat(), null)
                }
            }
        }

        if (!anyTileSuccess) {
            return generate2DPrintReliefBitmap(targetW, targetH)
        }

        val x1 = ((lonToTileX(minLon, zoom) - minTX) * 256.0).toFloat().coerceIn(0f, (numX * 256).toFloat())
        val x2 = ((lonToTileX(maxLon, zoom) - minTX) * 256.0).toFloat().coerceIn(0f, (numX * 256).toFloat())
        val y1 = ((latToMercatorY(maxLat, zoom) - minTY) * 256.0).toFloat().coerceIn(0f, (numY * 256).toFloat())
        val y2 = ((latToMercatorY(minLat, zoom) - minTY) * 256.0).toFloat().coerceIn(0f, (numY * 256).toFloat())

        val cropW = (x2 - x1).toInt().coerceAtLeast(1)
        val cropH = (y2 - y1).toInt().coerceAtLeast(1)

        return try {
            Bitmap.createBitmap(stitched, x1.toInt(), y1.toInt(), cropW, cropH)
        } catch (_: Exception) {
            stitched
        }
    }

    private fun drawMapPin(
        canvas: Canvas,
        x: Float,
        y: Float,
        color: Int,
        label: String,
        bounds: RectF? = null,
        occupiedRects: List<RectF> = emptyList()
    ): RectF {
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.color = Color.WHITE
        canvas.drawCircle(x, y, 5.5f, p)
        p.color = color
        canvas.drawCircle(x, y, 3.8f, p)

        p.textSize = 7.5f
        p.typeface = pdfTypeface(true)
        val textW = p.measureText(label)
        val pillW = textW + 8f
        val pillH = 11f
        val candidates = listOf(
            RectF(x - pillW / 2f, y - 16f, x + pillW / 2f, y - 16f + pillH),
            RectF(x - pillW / 2f, y + 6f, x + pillW / 2f, y + 6f + pillH),
            RectF(x + 7f, y - pillH / 2f, x + 7f + pillW, y + pillH / 2f),
            RectF(x - pillW - 7f, y - pillH / 2f, x - 7f, y + pillH / 2f)
        )
        val badgeRect = candidates.firstOrNull { cand ->
            val inBounds = bounds == null || (
                cand.left >= bounds.left + 3f &&
                    cand.right <= bounds.right - 3f &&
                    cand.top >= bounds.top + 3f &&
                    cand.bottom <= bounds.bottom - 3f
                )
            inBounds && occupiedRects.none { RectF.intersects(it, cand) }
        } ?: candidates.first()

        p.color = Color.argb(230, 15, 23, 42)
        canvas.drawRoundRect(badgeRect, 3f, 3f, p)
        p.color = Color.WHITE
        canvas.drawText(label, badgeRect.left + 4f, badgeRect.bottom - 2.5f, p)
        return badgeRect
    }

    private fun drawTownMarker(canvas: Canvas, x: Float, y: Float, label: String) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        // Punto cartográfico con halo blanco y centro azul marino
        p.color = Color.WHITE
        canvas.drawCircle(x, y, 4f, p)
        p.color = Color.rgb(30, 58, 138)
        canvas.drawCircle(x, y, 2.5f, p)
        p.color = Color.WHITE
        canvas.drawCircle(x, y, 1f, p)

        // Etiqueta de la localidad con pastilla protectora blanca
        p.textSize = 7f
        p.typeface = pdfTypeface(true)
        val textW = p.measureText(label)
        val pillRect = RectF(x + 5f, y - 7f, x + textW + 11f, y + 5f)

        p.color = Color.argb(225, 255, 255, 255)
        canvas.drawRoundRect(pillRect, 3f, 3f, p)

        p.style = Paint.Style.STROKE
        p.strokeWidth = 0.5f
        p.color = Color.rgb(203, 213, 225)
        canvas.drawRoundRect(pillRect, 3f, 3f, p)

        p.style = Paint.Style.FILL
        p.color = Color.rgb(15, 23, 42)
        canvas.drawText(label, x + 8f, y + 2.5f, p)
    }

    private fun drawMountainPassMarker(canvas: Canvas, x: Float, y: Float, label: String) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.textSize = 6.5f
        p.typeface = pdfTypeface(true)
        val textW = p.measureText(label)
        val pill = RectF(x - textW / 2 - 4f, y - 14f, x + textW / 2 + 4f, y - 2f)

        p.color = Color.argb(230, 254, 243, 199)
        canvas.drawRoundRect(pill, 2.5f, 2.5f, p)
        p.style = Paint.Style.STROKE
        p.strokeWidth = 0.5f
        p.color = Color.rgb(217, 119, 6)
        canvas.drawRoundRect(pill, 2.5f, 2.5f, p)

        p.style = Paint.Style.FILL
        p.color = Color.rgb(180, 83, 9)
        canvas.drawText(label, x - textW / 2, y - 5.5f, p)
    }

    private fun drawGraphicScaleBar(
        canvas: Canvas,
        bounds: RectF,
        centerLat: Double,
        zoom: Int,
        scale: Float
    ) {
        val metersPerTilePx = (40075016.686 * Math.cos(Math.toRadians(centerLat))) / (256.0 * (1 shl zoom))
        val pxPerMeter = scale / metersPerTilePx

        val approxM = 50.0 / pxPerMeter
        val barDistM = when {
            approxM < 1500 -> 1000
            approxM < 3500 -> 2000
            approxM < 7500 -> 5000
            approxM < 15000 -> 10000
            else -> 20000
        }
        val barW = (barDistM * pxPerMeter).toFloat().coerceIn(25f, 100f)
        val barH = 3f
        val label = if (barDistM >= 1000) "${barDistM / 1000} km" else "$barDistM m"

        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.textSize = 6.5f
        p.typeface = pdfTypeface(true)
        val textW = p.measureText(label)

        val boxW = maxOf(barW, textW) + 12f
        val boxH = 18f
        val boxX = bounds.left + 8f
        val boxY = bounds.bottom - boxH - 6f

        p.color = Color.argb(215, 255, 255, 255)
        canvas.drawRoundRect(RectF(boxX, boxY, boxX + boxW, boxY + boxH), 3f, 3f, p)
        p.style = Paint.Style.STROKE
        p.strokeWidth = 0.5f
        p.color = Color.rgb(203, 213, 225)
        canvas.drawRoundRect(RectF(boxX, boxY, boxX + boxW, boxY + boxH), 3f, 3f, p)

        val barLeft = boxX + 6f
        val barRight = barLeft + barW
        val barTop = boxY + 4f
        val barBottom = barTop + barH

        p.style = Paint.Style.FILL
        p.color = Color.rgb(30, 41, 59)
        canvas.drawRect(barLeft, barTop, barRight, barBottom, p)

        p.strokeWidth = 1f
        canvas.drawLine(barLeft, barTop - 2f, barLeft, barBottom + 2f, p)
        canvas.drawLine(barRight, barTop - 2f, barRight, barBottom + 2f, p)

        p.color = Color.rgb(30, 41, 59)
        canvas.drawText(label, barLeft + (barW - textW) / 2f, boxY + 15f, p)
    }

    private fun drawCompassRose(canvas: Canvas, bounds: RectF) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        val cx = bounds.right - 18f
        val cy = bounds.top + 18f

        p.color = Color.argb(215, 255, 255, 255)
        canvas.drawCircle(cx, cy, 11f, p)
        p.style = Paint.Style.STROKE
        p.strokeWidth = 0.5f
        p.color = Color.rgb(203, 213, 225)
        canvas.drawCircle(cx, cy, 11f, p)

        p.style = Paint.Style.FILL
        p.color = Color.rgb(220, 38, 38)
        val pathN = Path().apply {
            moveTo(cx, cy - 8f)
            lineTo(cx - 3.5f, cy)
            lineTo(cx, cy - 2f)
            close()
        }
        canvas.drawPath(pathN, p)

        p.color = Color.rgb(71, 85, 105)
        val pathS = Path().apply {
            moveTo(cx, cy + 8f)
            lineTo(cx + 3.5f, cy)
            lineTo(cx, cy + 2f)
            close()
        }
        canvas.drawPath(pathS, p)

        p.textSize = 6f
        p.typeface = pdfTypeface(true)
        p.color = Color.rgb(220, 38, 38)
        canvas.drawText("N", cx - 2.5f, cy - 9f, p)
    }

    private fun drawPrintBadge(
        canvas: Canvas,
        bounds: RectF,
        attributionText: String = PdfSatelliteMapHelper.ATTRIBUTION_IGN_PNOA
    ) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.textSize = 5.8f
        p.typeface = pdfTypeface(true)
        val textW = p.measureText(attributionText)
        val badge = RectF(bounds.right - textW - 10f, bounds.bottom - 13f, bounds.right - 4f, bounds.bottom - 3f)
        p.color = Color.argb(225, 255, 255, 255)
        canvas.drawRoundRect(badge, 2f, 2f, p)
        p.style = Paint.Style.STROKE
        p.strokeWidth = 0.5f
        p.color = Color.rgb(203, 213, 225)
        canvas.drawRoundRect(badge, 2f, 2f, p)
        p.style = Paint.Style.FILL
        p.color = COLOR_SLATE
        canvas.drawText(attributionText, bounds.right - textW - 7f, bounds.bottom - 4.8f, p)
    }

    /**
     * Dibuja el mapa individual del track en vista 2D (cenital plana / vista de pájaro sin perspectiva 3D).
     * Aplica preservación estricta de la relación de aspecto 1:1 mediante BoundingBox con encuadre perfecto.
     */
    private fun drawMiniTrackOnCanvas(
        context: Context,
        canvas: Canvas,
        points: List<com.example.data.model.GpxPoint>,
        bounds: RectF,
        stage: StageEntity
    ) {
        if (points.isEmpty()) return

        val minLat = points.minOf { it.lat }
        val maxLat = points.maxOf { it.lat }
        val minLon = points.minOf { it.lon }
        val maxLon = points.maxOf { it.lon }

        // Margen de seguridad del 12% para encuadre cartográfico holgado
        val latMargin = maxOf((maxLat - minLat) * 0.12, 0.006)
        val lonMargin = maxOf((maxLon - minLon) * 0.12, 0.006)
        val bbMinLat = (minLat - latMargin).coerceIn(-85.0, 85.0)
        val bbMaxLat = (maxLat + latMargin).coerceIn(-85.0, 85.0)
        var bbMinLon = (minLon - lonMargin).coerceIn(-180.0, 180.0)
        var bbMaxLon = (maxLon + lonMargin).coerceIn(-180.0, 180.0)

        // Si el vertical es más largo que el horizontal, expandir horizontalmente para que quede cuadrado (1:1).
        // Si el horizontal ya es más largo o igual, se deja tal cual.
        val mercYMin = latToMercatorY(bbMaxLat, 0)
        val mercYMax = latToMercatorY(bbMinLat, 0)
        val deltaY = mercYMax - mercYMin
        val deltaX = (bbMaxLon - bbMinLon) / 360.0

        if (deltaY > deltaX) {
            val centerLon = (bbMinLon + bbMaxLon) / 2.0
            val lonSpanNeeded = deltaY * 360.0
            bbMinLon = (centerLon - lonSpanNeeded / 2.0).coerceIn(-180.0, 180.0)
            bbMaxLon = (centerLon + lonSpanNeeded / 2.0).coerceIn(-180.0, 180.0)
        }

        // Vista satélite en alta resolución (IGN PNOA en España / Sentinel-2 fuera de España)
        val satResult = PdfSatelliteMapHelper.fetchHighResSatelliteBitmap(
            context = context,
            minLat = bbMinLat,
            maxLat = bbMaxLat,
            minLon = bbMinLon,
            maxLon = bbMaxLon,
            targetW = bounds.width().toInt(),
            targetH = bounds.height().toInt()
        )
        val mapBitmap = satResult.bitmap
            ?: throw PdfSatelliteUnavailableException(
                satResult.errorMessage ?: "No se pudo descargar la vista satélite para el PDF."
            )

        // Proyección Mercator exacta EPSG:3857 coincidente con el BBOX del servicio WMS
        val padding = 16f
        val availW = (bounds.width() - 2 * padding).coerceAtLeast(10f)
        val availH = (bounds.height() - 2 * padding).coerceAtLeast(10f)

        val mercMinX = PdfSatelliteMapHelper.lonToMercatorX(bbMinLon)
        val mercMaxX = PdfSatelliteMapHelper.lonToMercatorX(bbMaxLon)
        val mercMinY = PdfSatelliteMapHelper.latToMercatorYMeters(bbMinLat)
        val mercMaxY = PdfSatelliteMapHelper.latToMercatorYMeters(bbMaxLat)

        val spanX = (mercMaxX - mercMinX).coerceAtLeast(100.0)
        val spanY = (mercMaxY - mercMinY).coerceAtLeast(100.0)

        val scaleMetersToPx = minOf(availW / spanX, availH / spanY).toFloat()
        val actualW = (spanX * scaleMetersToPx).toFloat()
        val actualH = (spanY * scaleMetersToPx).toFloat()

        val originX = bounds.left + padding + (availW - actualW) / 2f
        val originY = bounds.top + padding + (availH - actualH) / 2f

        val clipPath = Path().apply {
            addRoundRect(bounds, 6f, 6f, Path.Direction.CW)
        }
        canvas.save()
        canvas.clipPath(clipPath)

        // Fondo oscuro de soporte bajo satélite
        val bgPaint = Paint().apply { color = Color.rgb(15, 23, 42) }
        canvas.drawRect(bounds, bgPaint)

        // Fondo satélite 2D centrado y con proporción geográfica exacta 1:1
        val mapDestRect = RectF(originX, originY, originX + actualW, originY + actualH)
        val bmpPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            isFilterBitmap = true
            isDither = true
        }
        canvas.drawBitmap(mapBitmap, null, mapDestRect, bmpPaint)

        fun projectX(lon: Double): Float {
            return originX + ((PdfSatelliteMapHelper.lonToMercatorX(lon) - mercMinX) * scaleMetersToPx).toFloat()
        }
        fun projectY(lat: Double): Float {
            return originY + ((mercMaxY - PdfSatelliteMapHelper.latToMercatorYMeters(lat)) * scaleMetersToPx).toFloat()
        }

        // Track GPX sin unir en recta segmentos separados
        val trackPath = PdfSatelliteMapHelper.buildSegmentedTrackPath(points, ::projectX, ::projectY)

        val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }

        // 1. Halo blanco de alto contraste sobre satélite
        trackPaint.color = Color.argb(235, 255, 255, 255)
        trackPaint.strokeWidth = 3.8f
        canvas.drawPath(trackPath, trackPaint)

        // 2. Línea principal del recorrido (Azul vivo bien visible sobre satélite)
        trackPaint.color = Color.rgb(37, 99, 235)
        trackPaint.strokeWidth = 2.2f
        canvas.drawPath(trackPath, trackPaint)

        val occupiedRects = mutableListOf<RectF>()

        // Cota máxima / Paso de montaña característico si existe altitud registrada
        val maxElePt = points.filter { it.ele > 0 }.maxByOrNull { it.ele }
        if (maxElePt != null && maxElePt.ele > 150) {
            val mx = projectX(maxElePt.lon)
            val my = projectY(maxElePt.lat)
            if (mx in (bounds.left + 25f)..(bounds.right - 25f) && my in (bounds.top + 25f)..(bounds.bottom - 25f)) {
                drawMountainPassMarker(canvas, mx, my, "⛰️ ${maxElePt.ele.toInt()} m")
                occupiedRects.add(RectF(mx - 28f, my - 16f, mx + 28f, my))
            }
        }

        // Marcadores claros de INICIO y FIN sin solaparse entre sí ni con la cota
        val pStart = points.first()
        val startLabel = if (stage.origin.isNotBlank()) "INICIO: ${stage.origin}" else "INICIO"
        occupiedRects.add(drawMapPin(canvas, projectX(pStart.lon), projectY(pStart.lat), COLOR_EMERALD, startLabel, bounds, occupiedRects))

        val pEnd = points.last()
        val endLabel = if (stage.destination.isNotBlank()) "FIN: ${stage.destination}" else "FIN"
        occupiedRects.add(drawMapPin(canvas, projectX(pEnd.lon), projectY(pEnd.lat), COLOR_GOLD_DARK, endLabel, bounds, occupiedRects))

        // Solo añadir pastillas de localidades cuando el mapa base es satélite puro sin nombres propios
        val hasEmbeddedCartoLabels = satResult.attribution.contains("Geoapify") || satResult.attribution.contains("IGN Base")
        if (!hasEmbeddedCartoLabels) {
            PdfSatelliteMapHelper.drawNonOverlappingSatelliteTownLabels(
                canvas = canvas,
                bounds = bounds,
                points = points,
                stages = emptyList(),
                totalKm = stage.distanceKm,
                occupiedRects = occupiedRects,
                projectX = ::projectX,
                projectY = ::projectY
            )
        }

        // Escala gráfica (equivalente en píxeles de tile), rosa de los vientos y créditos
        val zoom = calculateBestZoom(bbMinLat, bbMaxLat, bbMinLon, bbMaxLon, 10, 14, 12)
        val metersPerTilePx = (40075016.686 * Math.cos(Math.toRadians((bbMinLat + bbMaxLat) / 2.0))) / (256.0 * (1 shl zoom))
        val equivScale = (scaleMetersToPx * metersPerTilePx).toFloat()
        drawGraphicScaleBar(canvas, bounds, (bbMinLat + bbMaxLat) / 2.0, zoom, equivScale)
        drawCompassRose(canvas, bounds)
        drawPrintBadge(canvas, bounds, satResult.attribution)

        canvas.restore()

        val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            color = COLOR_CARD_BORDER
            strokeWidth = 1f
        }
        canvas.drawRoundRect(bounds, 6f, 6f, borderPaint)
    }

    /**
     * Dibuja el mapa general de todos los tracks en vista 2D plana (cenital / de pájaro)
     * adaptado para la primera página o página completa del PDF para su óptima impresión en papel.
     */
    private fun drawMultiStageMapOnCanvas(
        context: Context,
        canvas: Canvas,
        stages: List<StageEntity>,
        bounds: RectF,
        isTravel: Boolean
    ) {
        val drawableStages = stages.filter { it.distanceKm > 0.0 }
        if (drawableStages.isEmpty()) return

        // En el PDF individual solo se dibujan etapas/días con GPX real (sin líneas rectas)
        val stageTracks = drawableStages.mapNotNull { stg ->
            val pts = GpxParser.deserializePoints(stg.gpxTrackJson)
            if (pts.size >= 2) stg to pts else null
        }

        val allPoints = stageTracks.flatMap { it.second }
        if (allPoints.isEmpty()) return

        val minLat = allPoints.minOf { it.lat }
        val maxLat = allPoints.maxOf { it.lat }
        val minLon = allPoints.minOf { it.lon }
        val maxLon = allPoints.maxOf { it.lon }

        val latMargin = maxOf((maxLat - minLat) * 0.10, 0.01)
        val lonMargin = maxOf((maxLon - minLon) * 0.10, 0.01)
        val bbMinLat = (minLat - latMargin).coerceIn(-85.0, 85.0)
        val bbMaxLat = (maxLat + latMargin).coerceIn(-85.0, 85.0)
        var bbMinLon = (minLon - lonMargin).coerceIn(-180.0, 180.0)
        var bbMaxLon = (maxLon + lonMargin).coerceIn(-180.0, 180.0)

        // Si el vertical es más largo que el horizontal, expandir horizontalmente para que quede cuadrado (1:1).
        // Si el horizontal ya es más largo o igual, se deja tal cual.
        val mercYMin = latToMercatorY(bbMaxLat, 0)
        val mercYMax = latToMercatorY(bbMinLat, 0)
        val deltaY = mercYMax - mercYMin
        val deltaX = (bbMaxLon - bbMinLon) / 360.0

        if (deltaY > deltaX) {
            val centerLon = (bbMinLon + bbMaxLon) / 2.0
            val lonSpanNeeded = deltaY * 360.0
            bbMinLon = (centerLon - lonSpanNeeded / 2.0).coerceIn(-180.0, 180.0)
            bbMaxLon = (centerLon + lonSpanNeeded / 2.0).coerceIn(-180.0, 180.0)
        }

        // Vista satélite en alta resolución (IGN PNOA en España / Sentinel-2 fuera de España)
        val satResult = PdfSatelliteMapHelper.fetchHighResSatelliteBitmap(
            context = context,
            minLat = bbMinLat,
            maxLat = bbMaxLat,
            minLon = bbMinLon,
            maxLon = bbMaxLon,
            targetW = bounds.width().toInt(),
            targetH = bounds.height().toInt()
        )
        val mapBitmap = satResult.bitmap
            ?: throw PdfSatelliteUnavailableException(
                satResult.errorMessage ?: "No se pudo descargar la vista satélite para el PDF."
            )

        val padding = 16f
        val availW = (bounds.width() - 2 * padding).coerceAtLeast(10f)
        val availH = (bounds.height() - 2 * padding).coerceAtLeast(10f)

        val mercMinX = PdfSatelliteMapHelper.lonToMercatorX(bbMinLon)
        val mercMaxX = PdfSatelliteMapHelper.lonToMercatorX(bbMaxLon)
        val mercMinY = PdfSatelliteMapHelper.latToMercatorYMeters(bbMinLat)
        val mercMaxY = PdfSatelliteMapHelper.latToMercatorYMeters(bbMaxLat)

        val spanX = (mercMaxX - mercMinX).coerceAtLeast(100.0)
        val spanY = (mercMaxY - mercMinY).coerceAtLeast(100.0)

        val scaleMetersToPx = minOf(availW / spanX, availH / spanY).toFloat()
        val actualW = (spanX * scaleMetersToPx).toFloat()
        val actualH = (spanY * scaleMetersToPx).toFloat()

        val originX = bounds.left + padding + (availW - actualW) / 2f
        val originY = bounds.top + padding + (availH - actualH) / 2f

        val clipPath = Path().apply {
            addRoundRect(bounds, 6f, 6f, Path.Direction.CW)
        }
        canvas.save()
        canvas.clipPath(clipPath)

        val bgPaint = Paint().apply { color = Color.rgb(15, 23, 42) }
        canvas.drawRect(bounds, bgPaint)

        val mapDestRect = RectF(originX, originY, originX + actualW, originY + actualH)
        val bmpPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            isFilterBitmap = true
            isDither = true
        }
        canvas.drawBitmap(mapBitmap, null, mapDestRect, bmpPaint)

        fun projectX(lon: Double): Float {
            return originX + ((PdfSatelliteMapHelper.lonToMercatorX(lon) - mercMinX) * scaleMetersToPx).toFloat()
        }
        fun projectY(lat: Double): Float {
            return originY + ((mercMaxY - PdfSatelliteMapHelper.latToMercatorYMeters(lat)) * scaleMetersToPx).toFloat()
        }

        val stageColors = listOf(
            Color.rgb(37, 99, 235),  // Azul Real
            Color.rgb(22, 163, 74),  // Verde Esmeralda
            Color.rgb(245, 158, 11), // Ámbar Dorado
            Color.rgb(168, 85, 247), // Púrpura
            Color.rgb(239, 68, 68),  // Rojo Carmín
            Color.rgb(20, 184, 166), // Turquesa
            Color.rgb(249, 115, 22), // Naranja
            Color.rgb(99, 102, 241)  // Índigo
        )

        val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }

        stageTracks.forEachIndexed { index, (_, pts) ->
            if (pts.size < 2) return@forEachIndexed
            val stagePath = PdfSatelliteMapHelper.buildSegmentedTrackPath(pts, ::projectX, ::projectY)

            // Halo blanco de alto contraste sobre satélite
            linePaint.color = Color.argb(235, 255, 255, 255)
            linePaint.strokeWidth = 3.6f
            canvas.drawPath(stagePath, linePaint)

            // Línea principal de la etapa
            linePaint.color = stageColors[index % stageColors.size]
            linePaint.strokeWidth = 2.1f
            canvas.drawPath(stagePath, linePaint)
        }

        val occupiedRects = mutableListOf<RectF>()
        val stagePrefix = if (isTravel) "D" else "E"

        // Marcar claramente INICIO y FIN de cada etapa (evitando solapamientos en las etiquetas)
        stageTracks.forEachIndexed { index, (stg, pts) ->
            if (pts.isEmpty()) return@forEachIndexed
            val stgColor = stageColors[index % stageColors.size]
            val pStart = pts.first()
            val pEnd = pts.last()

            if (stageTracks.size == 1) {
                val startLbl = if (stg.origin.isNotBlank()) "INICIO: ${stg.origin}" else "INICIO"
                val endLbl = if (stg.destination.isNotBlank()) "FIN: ${stg.destination}" else "FIN"
                occupiedRects.add(drawMapPin(canvas, projectX(pStart.lon), projectY(pStart.lat), COLOR_EMERALD, startLbl))
                occupiedRects.add(drawMapPin(canvas, projectX(pEnd.lon), projectY(pEnd.lat), COLOR_GOLD_DARK, endLbl))
            } else {
                val sx = projectX(pStart.lon)
                val sy = projectY(pStart.lat)
                val ex = projectX(pEnd.lon)
                val ey = projectY(pEnd.lat)

                val startLbl = if (index == 0) "INICIO ${stagePrefix}${stg.dayNumber}" else "${stagePrefix}${stg.dayNumber} INI"
                val startRect = RectF(sx - 24f, sy - 16f, sx + 24f, sy - 5f)
                if (occupiedRects.none { RectF.intersects(it, startRect) }) {
                    occupiedRects.add(drawMapPin(canvas, sx, sy, COLOR_EMERALD, startLbl))
                } else {
                    val dotP = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
                    canvas.drawCircle(sx, sy, 4.5f, dotP)
                    dotP.color = COLOR_EMERALD
                    canvas.drawCircle(sx, sy, 3.0f, dotP)
                }

                val endLbl = if (index == stageTracks.lastIndex) "FIN ${stagePrefix}${stg.dayNumber}" else "${stagePrefix}${stg.dayNumber} FIN"
                val endRect = RectF(ex - 24f, ey - 16f, ex + 24f, ey - 5f)
                if (occupiedRects.none { RectF.intersects(it, endRect) }) {
                    occupiedRects.add(drawMapPin(canvas, ex, ey, stgColor, endLbl))
                } else {
                    val dotP = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
                    canvas.drawCircle(ex, ey, 4.5f, dotP)
                    dotP.color = COLOR_GOLD_DARK
                    canvas.drawCircle(ex, ey, 3.0f, dotP)
                }
            }
        }

        // Nombres de 5-8 localidades relevantes sobre satélite sin solapamiento
        val totalKm = stageTracks.sumOf { it.first.distanceKm }
        PdfSatelliteMapHelper.drawNonOverlappingSatelliteTownLabels(
            canvas = canvas,
            bounds = bounds,
            points = allPoints,
            stages = stageTracks.map { it.first },
            totalKm = totalKm,
            occupiedRects = occupiedRects,
            projectX = ::projectX,
            projectY = ::projectY
        )

        val zoom = calculateBestZoom(bbMinLat, bbMaxLat, bbMinLon, bbMaxLon, 7, 13, 14)
        val metersPerTilePx = (40075016.686 * Math.cos(Math.toRadians((bbMinLat + bbMaxLat) / 2.0))) / (256.0 * (1 shl zoom))
        val equivScale = (scaleMetersToPx * metersPerTilePx).toFloat()
        drawGraphicScaleBar(canvas, bounds, (bbMinLat + bbMaxLat) / 2.0, zoom, equivScale)
        drawCompassRose(canvas, bounds)
        drawPrintBadge(canvas, bounds, satResult.attribution)

        canvas.restore()

        val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            color = COLOR_CARD_BORDER
            strokeWidth = 1f
        }
        canvas.drawRoundRect(bounds, 6f, 6f, borderPaint)
    }

    private fun measureMultilineTextHeight(
        text: String,
        maxWidth: Float,
        paint: Paint,
        lineSpacingExtra: Float = 4f
    ): Float {
        if (text.isBlank()) return 0f
        var totalH = 0f
        val paragraphs = text.split("\n")
        for (paragraph in paragraphs) {
            if (paragraph.isBlank()) {
                totalH += paint.textSize * 0.7f
                continue
            }
            val words = paragraph.split(" ")
            var line = StringBuilder()
            for (word in words) {
                if (word.isEmpty()) continue
                val testLine = if (line.isEmpty()) word else "$line $word"
                if (paint.measureText(testLine) > maxWidth) {
                    totalH += paint.textSize + lineSpacingExtra
                    line = StringBuilder(word)
                } else {
                    line = StringBuilder(testLine)
                }
            }
            if (line.isNotEmpty()) {
                totalH += paint.textSize + lineSpacingExtra
            }
        }
        return totalH
    }

    private fun drawMultilineText(
        canvas: Canvas,
        text: String,
        x: Float,
        startY: Float,
        maxWidth: Float,
        paint: Paint
    ): Float {
        var currentY = startY
        val paragraphs = text.split("\n")

        for (paragraph in paragraphs) {
            if (paragraph.isBlank()) {
                currentY += paint.textSize * 0.7f
                continue
            }
            val words = paragraph.split(" ")
            var line = StringBuilder()

            for (word in words) {
                if (word.isEmpty()) continue
                val testLine = if (line.isEmpty()) word else "$line $word"
                if (paint.measureText(testLine) > maxWidth) {
                    canvas.drawText(line.toString(), x, currentY, paint)
                    currentY += paint.textSize + 4f
                    line = StringBuilder(word)
                } else {
                    line = StringBuilder(testLine)
                }
            }
            if (line.isNotEmpty()) {
                canvas.drawText(line.toString(), x, currentY, paint)
                currentY += paint.textSize + 4f
            }
        }
        return currentY
    }

    /**
     * Exporta el mapa de la vista "Total" en formato A4 Horizontal (apaisado),
     * separando por zonas geográficas según el perfil (Caminos vs Viajes) e incluyendo leyenda de colores.
     */
    suspend fun generateAndShareTotalMapPdf(
        context: Context,
        caminosChronological: List<CaminoEntity>,
        stages: List<StageEntity>,
        isTravel: Boolean,
        languageMode: LanguageMode = LanguageMode.ES
    ): Result<File> = withContext(Dispatchers.IO) {
        val pdfDocument = PdfDocument()
        try {
            val filteredCaminos = caminosChronological.filter { it.isTravelGuide == isTravel }
            // Regla de 0 km en PDF Total: excluir etapas/días con 0 km antes de dibujar y numerar
            val stagesByCamino = stages.filter { it.distanceKm > 0.0 }.groupBy { it.caminoId }

            data class CaminoGeoData(
                val camino: CaminoEntity,
                val number: Int,
                val colorInt: Int,
                val totalKm: Double,
                val stageLines: List<List<com.example.data.model.GpxPoint>>,
                val allPoints: List<com.example.data.model.GpxPoint>,
                val centerLat: Double?,
                val centerLon: Double?
            )

            val geoList = filteredCaminos.mapIndexedNotNull { index, c ->
                val colorHex = com.example.ui.screens.getCaminoColorHex(c.id, index)
                val colorInt = try { Color.parseColor(colorHex) } catch (_: Exception) { COLOR_BLUE }
                val cStages = (stagesByCamino[c.id] ?: emptyList()).sortedBy { it.dayNumber }
                if (cStages.isEmpty()) return@mapIndexedNotNull null
                val lines = mutableListOf<List<com.example.data.model.GpxPoint>>()
                val pts = mutableListOf<com.example.data.model.GpxPoint>()

                for (stg in cStages) {
                    val gpx = GpxParser.deserializePoints(stg.gpxTrackJson)
                    if (gpx.size >= 2) {
                        lines.add(gpx)
                        pts.addAll(gpx)
                    } else {
                        val sCoord = com.example.ui.screens.TownCoordinates.findCoordinates(stg.origin, context)
                        val eCoord = com.example.ui.screens.TownCoordinates.findCoordinates(stg.destination, context)
                        if (sCoord != null && eCoord != null) {
                            val pairPts = listOf(
                                com.example.data.model.GpxPoint(sCoord.first, sCoord.second),
                                com.example.data.model.GpxPoint(eCoord.first, eCoord.second)
                            )
                            lines.add(pairPts)
                            pts.addAll(pairPts)
                        } else if (sCoord != null) {
                            pts.add(com.example.data.model.GpxPoint(sCoord.first, sCoord.second))
                        } else if (eCoord != null) {
                            pts.add(com.example.data.model.GpxPoint(eCoord.first, eCoord.second))
                        }
                    }
                }

                val cLat = if (pts.isNotEmpty()) pts.map { it.lat }.average() else null
                val cLon = if (pts.isNotEmpty()) pts.map { it.lon }.average() else null
                val km = if (cStages.isNotEmpty()) cStages.sumOf { it.distanceKm } else c.totalEstimatedKm

                CaminoGeoData(
                    camino = c,
                    number = index + 1,
                    colorInt = colorInt,
                    totalKm = km,
                    stageLines = lines,
                    allPoints = pts,
                    centerLat = cLat,
                    centerLon = cLon
                )
            }

            fun drawLandscapeHeader(canvas: Canvas, title: String, subtitle: String) {
                val paint = Paint(Paint.ANTI_ALIAS_FLAG)
                paint.color = COLOR_HEADER_BG
                canvas.drawRect(0f, 0f, LANDSCAPE_WIDTH.toFloat(), 48f, paint)
                paint.color = COLOR_GOLD
                canvas.drawRect(0f, 45f, LANDSCAPE_WIDTH.toFloat(), 48f, paint)

                paint.color = Color.WHITE
                paint.typeface = pdfTypeface(true)
                paint.textSize = 9f
                val brand = if (isTravel) "ULTREIA VIAJES" else "ULTREIA"
                canvas.drawText("$brand  •  $subtitle", 28f, 18f, paint)

                paint.textSize = 14f
                canvas.drawText(title, 28f, 37f, paint)
            }

            fun drawLandscapeFooter(canvas: Canvas, pageNum: Int) {
                val paint = Paint(Paint.ANTI_ALIAS_FLAG)
                paint.color = COLOR_DIVIDER
                canvas.drawLine(28f, LANDSCAPE_HEIGHT - 26f, LANDSCAPE_WIDTH - 28f, LANDSCAPE_HEIGHT - 26f, paint)
                paint.color = COLOR_MUTED
                paint.textSize = 8f
                paint.typeface = pdfTypeface(false)
                val label = if (isTravel) tr("total_trips_scope", languageMode) else tr("total_caminos_scope", languageMode)
                canvas.drawText("Ultreia • $label", 28f, LANDSCAPE_HEIGHT - 12f, paint)
                val pText = "${tr("pdf_page", languageMode)} $pageNum"
                val w = paint.measureText(pText)
                canvas.drawText(pText, LANDSCAPE_WIDTH - 28f - w, LANDSCAPE_HEIGHT - 12f, paint)
            }

            fun drawZoneMapAndLegend(
                canvas: Canvas,
                items: List<CaminoGeoData>,
                areaRect: RectF,
                zoneTitle: String? = null,
                minSpanDeg: Double = 1.2
            ) {
                val paint = Paint(Paint.ANTI_ALIAS_FLAG)
                var topOffset = areaRect.top
                if (zoneTitle != null) {
                    paint.color = COLOR_NAVY
                    paint.typeface = pdfTypeface(true)
                    paint.textSize = 11f
                    canvas.drawText(zoneTitle, areaRect.left, topOffset + 12f, paint)
                    topOffset += 18f
                }

                val contentRect = RectF(areaRect.left, topOffset, areaRect.right, areaRect.bottom)
                val legendWidth = (contentRect.width() * 0.28f).coerceIn(135f, 220f)
                val gap = 12f
                val mapRect = RectF(contentRect.left, contentRect.top, contentRect.right - legendWidth - gap, contentRect.bottom)
                val legendRect = RectF(mapRect.right + gap, contentRect.top, contentRect.right, contentRect.bottom)

                // Renderizar mapa si hay puntos
                val pts = items.flatMap { it.allPoints }
                if (pts.isNotEmpty()) {
                    var minLat = pts.minOf { it.lat }
                    var maxLat = pts.maxOf { it.lat }
                    var minLon = pts.minOf { it.lon }
                    var maxLon = pts.maxOf { it.lon }

                    if (maxLat - minLat < minSpanDeg) {
                        val c = (minLat + maxLat) / 2.0
                        minLat = c - minSpanDeg / 2.0
                        maxLat = c + minSpanDeg / 2.0
                    }
                    if (maxLon - minLon < minSpanDeg) {
                        val c = (minLon + maxLon) / 2.0
                        minLon = c - minSpanDeg / 2.0
                        maxLon = c + minSpanDeg / 2.0
                    }

                    val latMargin = maxOf((maxLat - minLat) * 0.14, 0.15)
                    val lonMargin = maxOf((maxLon - minLon) * 0.14, 0.15)
                    val bbMinLat = (minLat - latMargin).coerceIn(-85.0, 85.0)
                    val bbMaxLat = (maxLat + latMargin).coerceIn(-85.0, 85.0)
                    var bbMinLon = (minLon - lonMargin).coerceIn(-180.0, 180.0)
                    var bbMaxLon = (maxLon + lonMargin).coerceIn(-180.0, 180.0)

                    // Ajustar proporción al rectángulo apaisado del mapa
                    val mapAspect = (mapRect.width() / mapRect.height().coerceAtLeast(1f)).toDouble()
                    val mercYMin = latToMercatorY(bbMaxLat, 0)
                    val mercYMax = latToMercatorY(bbMinLat, 0)
                    val deltaY = (mercYMax - mercYMin).coerceAtLeast(0.0001)
                    val deltaX = ((bbMaxLon - bbMinLon) / 360.0).coerceAtLeast(0.0001)

                    if (deltaX / deltaY < mapAspect) {
                        val centerLon = (bbMinLon + bbMaxLon) / 2.0
                        val neededLon = deltaY * mapAspect * 360.0
                        bbMinLon = (centerLon - neededLon / 2.0).coerceIn(-180.0, 180.0)
                        bbMaxLon = (centerLon + neededLon / 2.0).coerceIn(-180.0, 180.0)
                    }

                    val hasAnyGpxInZone = items.any { item ->
                        item.stageLines.any { line -> line.size >= 2 }
                    }
                    val satResult = if (hasAnyGpxInZone) {
                        PdfSatelliteMapHelper.fetchHighResSatelliteBitmap(
                            context = context,
                            minLat = bbMinLat,
                            maxLat = bbMaxLat,
                            minLon = bbMinLon,
                            maxLon = bbMaxLon,
                            targetW = mapRect.width().toInt().coerceAtLeast(100),
                            targetH = mapRect.height().toInt().coerceAtLeast(100)
                        )
                    } else null

                    if (hasAnyGpxInZone && satResult?.bitmap == null) {
                        throw PdfSatelliteUnavailableException(
                            satResult?.errorMessage ?: "No se pudo descargar la vista satélite para el mapa PDF."
                        )
                    }

                    val zoom = calculateBestZoom(bbMinLat, bbMaxLat, bbMinLon, bbMaxLon, 2, 13, 49)
                    val mapBitmap = satResult?.bitmap ?: getHighResMapBitmap(
                        context, bbMinLat, bbMaxLat, bbMinLon, bbMaxLon, zoom,
                        mapRect.width().toInt().coerceAtLeast(100),
                        mapRect.height().toInt().coerceAtLeast(100),
                        maxTiles = 49
                    )

                    val mercMinX = PdfSatelliteMapHelper.lonToMercatorX(bbMinLon)
                    val mercMaxX = PdfSatelliteMapHelper.lonToMercatorX(bbMaxLon)
                    val mercMinY = PdfSatelliteMapHelper.latToMercatorYMeters(bbMinLat)
                    val mercMaxY = PdfSatelliteMapHelper.latToMercatorYMeters(bbMaxLat)
                    val spanX = (mercMaxX - mercMinX).coerceAtLeast(100.0)
                    val spanY = (mercMaxY - mercMinY).coerceAtLeast(100.0)
                    val scaleMetersToPx = minOf(mapRect.width() / spanX, mapRect.height() / spanY).toFloat()
                    val actualW = (spanX * scaleMetersToPx).toFloat()
                    val actualH = (spanY * scaleMetersToPx).toFloat()
                    val originX = mapRect.left + (mapRect.width() - actualW) / 2f
                    val originY = mapRect.top + (mapRect.height() - actualH) / 2f

                    val clipPath = Path().apply { addRoundRect(mapRect, 8f, 8f, Path.Direction.CW) }
                    canvas.save()
                    canvas.clipPath(clipPath)

                    paint.color = if (hasAnyGpxInZone) Color.rgb(15, 23, 42) else Color.rgb(245, 247, 250)
                    canvas.drawRect(mapRect, paint)

                    val destRect = RectF(originX, originY, originX + actualW, originY + actualH)
                    val bmpPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        isFilterBitmap = true
                        isDither = true
                    }
                    canvas.drawBitmap(mapBitmap, null, destRect, bmpPaint)

                    fun px(lon: Double) = originX + ((PdfSatelliteMapHelper.lonToMercatorX(lon) - mercMinX) * scaleMetersToPx).toFloat()
                    fun py(lat: Double) = originY + ((mercMaxY - PdfSatelliteMapHelper.latToMercatorYMeters(lat)) * scaleMetersToPx).toFloat()

                    val zonePoints = items.flatMap { it.allPoints }
                    val occupiedRects = mutableListOf<RectF>()
                    for (item in items) {
                        if (item.allPoints.isNotEmpty()) {
                            val first = item.allPoints.first()
                            val last = item.allPoints.last()
                            val fx = px(first.lon)
                            val fy = py(first.lat)
                            val lx = px(last.lon)
                            val ly = py(last.lat)
                            occupiedRects.add(RectF(fx - 6f, fy - 6f, fx + 6f, fy + 6f))
                            occupiedRects.add(RectF(lx - 6f, ly - 6f, lx + 6f, ly + 6f))
                        }
                    }
                    val globalHasLabels = satResult?.attribution?.let {
                        it.contains("Geoapify") || it.contains("IGN Base")
                    } == true
                    if (!globalHasLabels) {
                        PdfSatelliteMapHelper.drawNonOverlappingSatelliteTownLabels(
                            canvas = canvas,
                            bounds = mapRect,
                            points = zonePoints,
                            stages = emptyList(),
                            totalKm = 400.0,
                            occupiedRects = occupiedRects,
                            projectX = ::px,
                            projectY = ::py
                        )
                    }

                    val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        style = Paint.Style.STROKE
                        strokeCap = Paint.Cap.ROUND
                        strokeJoin = Paint.Join.ROUND
                    }

                    for (item in items) {
                        for (line in item.stageLines) {
                            if (line.size < 2) continue
                            val path = PdfSatelliteMapHelper.buildSegmentedTrackPath(line, ::px, ::py)
                            linePaint.color = Color.argb(235, 255, 255, 255)
                            linePaint.strokeWidth = 4.6f
                            canvas.drawPath(path, linePaint)

                            linePaint.color = item.colorInt
                            linePaint.strokeWidth = 2.8f
                            canvas.drawPath(path, linePaint)
                        }
                        if (item.allPoints.isNotEmpty()) {
                            val first = item.allPoints.first()
                            val last = item.allPoints.last()
                            val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG)
                            dotPaint.color = Color.WHITE
                            canvas.drawCircle(px(first.lon), py(first.lat), 4.2f, dotPaint)
                            canvas.drawCircle(px(last.lon), py(last.lat), 4.2f, dotPaint)
                            dotPaint.color = item.colorInt
                            canvas.drawCircle(px(first.lon), py(first.lat), 2.8f, dotPaint)
                            canvas.drawCircle(px(last.lon), py(last.lat), 2.8f, dotPaint)
                        }
                    }

                    val metersPerTilePx = (40075016.686 * Math.cos(Math.toRadians((bbMinLat + bbMaxLat) / 2.0))) / (256.0 * (1 shl zoom))
                    val equivScale = (scaleMetersToPx * metersPerTilePx).toFloat()
                    drawGraphicScaleBar(canvas, mapRect, (bbMinLat + bbMaxLat) / 2.0, zoom, equivScale)
                    drawCompassRose(canvas, mapRect)
                    drawPrintBadge(canvas, mapRect, satResult?.attribution ?: PdfSatelliteMapHelper.ATTRIBUTION_OUTSIDE_STREET)
                    canvas.restore()

                    val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        style = Paint.Style.STROKE
                        strokeWidth = 1f
                        color = COLOR_CARD_BORDER
                    }
                    canvas.drawRoundRect(mapRect, 8f, 8f, borderPaint)
                } else {
                    paint.color = COLOR_CARD_BG
                    canvas.drawRoundRect(mapRect, 8f, 8f, paint)
                    paint.color = COLOR_MUTED
                    paint.textSize = 10f
                    paint.typeface = pdfTypeface(false)
                    canvas.drawText("Sin coordenadas registradas en esta zona", mapRect.left + 16f, mapRect.centerY(), paint)
                }

                // Dibujar Leyenda a la derecha
                paint.color = COLOR_CARD_BG
                canvas.drawRoundRect(legendRect, 8f, 8f, paint)
                val lBorder = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    style = Paint.Style.STROKE
                    strokeWidth = 1f
                    color = COLOR_CARD_BORDER
                }
                canvas.drawRoundRect(legendRect, 8f, 8f, lBorder)

                var ly = legendRect.top + 18f
                paint.color = COLOR_NAVY
                paint.typeface = pdfTypeface(true)
                paint.textSize = 10f
                val legendTitle = if (isTravel) "LEYENDA DE VIAJES" else "LEYENDA DE CAMINOS"
                canvas.drawText(legendTitle, legendRect.left + 10f, ly, paint)
                ly += 8f
                paint.color = COLOR_DIVIDER
                canvas.drawLine(legendRect.left + 10f, ly, legendRect.right - 10f, ly, paint)
                ly += 14f

                val maxLegendY = legendRect.bottom - 10f
                for (item in items) {
                    if (ly > maxLegendY) break
                    val badgeX = legendRect.left + 17f
                    val badgeY = ly - 3.5f
                    paint.color = item.colorInt
                    canvas.drawCircle(badgeX, badgeY, 7.5f, paint)

                    paint.color = Color.WHITE
                    paint.typeface = pdfTypeface(true)
                    paint.textSize = 7.5f
                    val numStr = "${item.number}"
                    val numW = paint.measureText(numStr)
                    canvas.drawText(numStr, badgeX - numW / 2f, badgeY + 2.5f, paint)

                    paint.color = COLOR_SLATE
                    paint.typeface = pdfTypeface(true)
                    paint.textSize = 8.5f
                    val maxTitleW = legendRect.width() - 36f
                    var titleText = item.camino.title
                    while (titleText.length > 3 && paint.measureText("$titleText…") > maxTitleW) {
                        titleText = titleText.dropLast(1)
                    }
                    if (titleText != item.camino.title) titleText = "$titleText…"
                    canvas.drawText(titleText, legendRect.left + 30f, ly, paint)

                    if (item.totalKm > 0.0 && ly + 10f <= maxLegendY) {
                        ly += 10f
                        paint.color = COLOR_MUTED
                        paint.typeface = pdfTypeface(false)
                        paint.textSize = 7.5f
                        val kmTxt = String.format(java.util.Locale.US, "%.1f km", item.totalKm)
                        canvas.drawText(kmTxt, legendRect.left + 30f, ly, paint)
                    }
                    ly += 16f
                }
            }

            var pageNumber = 1

            if (!isTravel) {
                // =====================================================
                // PERFIL CAMINOS:
                // 1) Península Ibérica / España / Portugal / Francia (1 A4 Horizontal)
                // 2) Canarias y Baleares (1 A4 Horizontal dividida a mitad si hay rutas)
                // =====================================================
                val canarias = mutableListOf<CaminoGeoData>()
                val baleares = mutableListOf<CaminoGeoData>()
                val principal = mutableListOf<CaminoGeoData>()

                for (item in geoList) {
                    val lat = item.centerLat
                    val lon = item.centerLon
                    when {
                        lat != null && lon != null && lat in 27.0..29.8 && lon in -18.5..-13.0 -> canarias.add(item)
                        lat != null && lon != null && lat in 38.5..40.3 && lon in 1.0..4.5 -> baleares.add(item)
                        else -> principal.add(item)
                    }
                }

                // Página 1: Principal
                val p1Info = PdfDocument.PageInfo.Builder(LANDSCAPE_WIDTH, LANDSCAPE_HEIGHT, pageNumber).create()
                val p1 = pdfDocument.startPage(p1Info)
                drawLandscapeHeader(p1.canvas, "RED TOTAL DE CAMINOS", "Península Ibérica y Rutas Continentales")
                drawZoneMapAndLegend(
                    p1.canvas,
                    principal.ifEmpty { geoList },
                    RectF(28f, 60f, LANDSCAPE_WIDTH - 28f, LANDSCAPE_HEIGHT - 36f),
                    minSpanDeg = 1.5
                )
                drawLandscapeFooter(p1.canvas, pageNumber)
                pdfDocument.finishPage(p1)
                pageNumber++

                // Página 2: Canarias y Baleares (media página para cada archipiélago)
                if (canarias.isNotEmpty() || baleares.isNotEmpty()) {
                    val p2Info = PdfDocument.PageInfo.Builder(LANDSCAPE_WIDTH, LANDSCAPE_HEIGHT, pageNumber).create()
                    val p2 = pdfDocument.startPage(p2Info)
                    drawLandscapeHeader(p2.canvas, "RED TOTAL DE CAMINOS", "Islas Canarias y Baleares")

                    val halfW = (LANDSCAPE_WIDTH - 56f - 16f) / 2f
                    val leftHalf = RectF(28f, 60f, 28f + halfW, LANDSCAPE_HEIGHT - 36f)
                    val rightHalf = RectF(28f + halfW + 16f, 60f, LANDSCAPE_WIDTH - 28f, LANDSCAPE_HEIGHT - 36f)

                    drawZoneMapAndLegend(p2.canvas, canarias, leftHalf, zoneTitle = "Islas Canarias", minSpanDeg = 0.8)
                    drawZoneMapAndLegend(p2.canvas, baleares, rightHalf, zoneTitle = "Islas Baleares", minSpanDeg = 0.8)

                    drawLandscapeFooter(p2.canvas, pageNumber)
                    pdfDocument.finishPage(p2)
                    pageNumber++
                }
            } else {
                // =====================================================
                // PERFIL VIAJES:
                // Páginas separadas por zonas geográficas (solo zonas con viajes)
                // =====================================================
                fun classifyTravelZone(lat: Double?, lon: Double?): String {
                    if (lat == null || lon == null) return "Otras Zonas"
                    return when {
                        lat in 27.5..44.0 && lon in -13.5..4.5 -> "Península Ibérica y Marruecos"
                        lat in 35.0..71.5 && lon in -25.0..30.0 -> "Europa Occidental"
                        lat in 7.0..24.5 && lon in -93.0..-59.0 -> "Centroamérica"
                        lat in -56.0..13.5 && lon in -82.0..-34.0 -> "Sudamérica"
                        (lat >= 49.0 && lon in -141.0..-52.0) || (lat in 41.7..49.0 && lon in -95.0..-52.0) -> "Canadá"
                        (lat in 24.0..49.5 && lon in -125.0..-66.0) || (lat in 51.0..71.5 && lon in -170.0..-130.0) || (lat in 18.5..22.5 && lon in -161.0..-154.5) -> "EEUU"
                        lat in -48.0..0.0 && (lon in 110.0..180.0 || lon in -180.0..-165.0) -> "Oceanía"
                        lat in -11.0..77.0 && lon in 25.0..180.0 -> "Asia"
                        else -> "Otras Zonas"
                    }
                }

                val zoneOrder = listOf(
                    "Península Ibérica y Marruecos",
                    "Europa Occidental",
                    "Asia",
                    "EEUU",
                    "Centroamérica",
                    "Canadá",
                    "Sudamérica",
                    "Oceanía",
                    "Otras Zonas"
                )

                val grouped = geoList.groupBy { classifyTravelZone(it.centerLat, it.centerLon) }
                val finalPages = mutableListOf<Pair<String, List<CaminoGeoData>>>()

                for (zone in zoneOrder) {
                    val items = grouped[zone] ?: continue
                    if (items.isEmpty()) continue
                    if (zone == "Asia") {
                        val pts = items.flatMap { it.allPoints }
                        val spanLon = if (pts.isNotEmpty()) pts.maxOf { it.lon } - pts.minOf { it.lon } else 0.0
                        val spanLat = if (pts.isNotEmpty()) pts.maxOf { it.lat } - pts.minOf { it.lat } else 0.0
                        if (spanLon > 45.0 || spanLat > 35.0) {
                            val sub = items.groupBy { itGeo ->
                                val la = itGeo.centerLat ?: 0.0
                                val lo = itGeo.centerLon ?: 0.0
                                when {
                                    lo < 60.0 -> "Asia Occidental y Oriente Medio"
                                    lo <= 92.0 -> "Asia Central y Meridional"
                                    la < 23.0 -> "Sudeste Asiático"
                                    else -> "Asia Oriental"
                                }
                            }
                            listOf("Asia Occidental y Oriente Medio", "Asia Central y Meridional", "Sudeste Asiático", "Asia Oriental").forEach { sz ->
                                val subItems = sub[sz]
                                if (!subItems.isNullOrEmpty()) finalPages.add(sz to subItems)
                            }
                        } else {
                            finalPages.add(zone to items)
                        }
                    } else {
                        finalPages.add(zone to items)
                    }
                }

                if (finalPages.isEmpty()) {
                    finalPages.add("Mapa Global de Viajes" to geoList)
                }

                for ((zoneTitle, items) in finalPages) {
                    val pInfo = PdfDocument.PageInfo.Builder(LANDSCAPE_WIDTH, LANDSCAPE_HEIGHT, pageNumber).create()
                    val page = pdfDocument.startPage(pInfo)
                    drawLandscapeHeader(page.canvas, "RED TOTAL DE VIAJES", zoneTitle)
                    drawZoneMapAndLegend(
                        page.canvas,
                        items,
                        RectF(28f, 60f, LANDSCAPE_WIDTH - 28f, LANDSCAPE_HEIGHT - 36f),
                        minSpanDeg = 2.5
                    )
                    drawLandscapeFooter(page.canvas, pageNumber)
                    pdfDocument.finishPage(page)
                    pageNumber++
                }
            }

            val outputDir = File(context.cacheDir, "shared_docs")
            if (!outputDir.exists()) outputDir.mkdirs()

            val fileName = if (isTravel) "Ultreia_Mapa_Total_Viajes.pdf" else "Ultreia_Mapa_Total_Caminos.pdf"
            val pdfFile = File(outputDir, fileName)
            FileOutputStream(pdfFile).use { fos ->
                pdfDocument.writeTo(fos)
            }
            pdfDocument.close()

            withContext(Dispatchers.Main) {
                val shareTitle = if (isTravel) "Red Total de Viajes (Mapa PDF)" else "Red Total de Caminos (Mapa PDF)"
                sharePdfFile(context, pdfFile, shareTitle, isTravel)
            }
            Result.success(pdfFile)
        } catch (e: Exception) {
            e.printStackTrace()
            Result.failure(e)
        } finally {
            try { pdfDocument.close() } catch (_: Exception) {}
            tileMemoryCache.values.forEach { bmp ->
                if (!bmp.isRecycled) {
                    try { bmp.recycle() } catch (_: Exception) {}
                }
            }
            tileMemoryCache.clear()
        }
    }

    private fun parseStageExpensePdfs(stage: StageEntity): List<AttachedFile> {
        val list = parseAttachedFiles(stage.expensePdfsJson).toMutableList()
        if (list.isEmpty() && !stage.expensePdfUri.isNullOrBlank()) {
            list.add(
                AttachedFile(
                    id = "legacy_expense_pdf",
                    name = stage.expensePdfName ?: "documento.pdf",
                    uri = stage.expensePdfUri,
                    mimeType = "application/pdf"
                )
            )
        }
        return list
    }

    /**
     * Inserta página a página todos los PDFs adjuntos en el apartado de Gastos de una etapa/día
     * inmediatamente después del contenido de esa etapa.
     */
    private fun appendStageExpensePdfPages(
        context: Context,
        pdfDocument: PdfDocument,
        startPageNumber: Int,
        camino: CaminoEntity,
        stage: StageEntity,
        languageMode: LanguageMode
    ): Int {
        val expensePdfs = parseStageExpensePdfs(stage)
        if (expensePdfs.isEmpty()) return startPageNumber

        var pageNum = startPageNumber
        val isTravel = camino.isTravelGuide

        for (pdfDoc in expensePdfs) {
            val file = File(pdfDoc.uri)
            if (!file.exists() || !file.isFile) continue

            try {
                val pfd = android.os.ParcelFileDescriptor.open(file, android.os.ParcelFileDescriptor.MODE_READ_ONLY)
                pfd.use { descriptor ->
                    val renderer = android.graphics.pdf.PdfRenderer(descriptor)
                    renderer.use { pdfRenderer ->
                        for (i in 0 until pdfRenderer.pageCount) {
                            pdfRenderer.openPage(i).use { srcPage ->
                                val scale = 2.0f
                                val bmpW = (srcPage.width * scale).toInt().coerceIn(400, 2400)
                                val bmpH = (srcPage.height * scale).toInt().coerceIn(400, 3400)
                                val bmp = Bitmap.createBitmap(bmpW, bmpH, Bitmap.Config.ARGB_8888)
                                val bmpCanvas = Canvas(bmp)
                                bmpCanvas.drawColor(Color.WHITE)
                                srcPage.render(bmp, null, null, android.graphics.pdf.PdfRenderer.Page.RENDER_MODE_FOR_PRINT)

                                val outInfo = PdfDocument.PageInfo.Builder(PAGE_WIDTH, PAGE_HEIGHT, pageNum).create()
                                val outPage = pdfDocument.startPage(outInfo)
                                val c = outPage.canvas

                                // Cabecera discreta del documento de gasto
                                val paint = Paint(Paint.ANTI_ALIAS_FLAG)
                                paint.color = COLOR_HEADER_BG
                                c.drawRect(0f, 0f, PAGE_WIDTH.toFloat(), 40f, paint)
                                paint.color = COLOR_GOLD
                                c.drawRect(0f, 38f, PAGE_WIDTH.toFloat(), 40f, paint)

                                paint.color = Color.WHITE
                                paint.typeface = pdfTypeface(true)
                                paint.textSize = 9.5f
                                val label = if (isTravel) "GASTO EN EL DÍA ${stage.dayNumber}" else "GASTO DE LA ETAPA ${stage.dayNumber}"
                                val suffix = if (pdfRenderer.pageCount > 1) " (${i + 1}/${pdfRenderer.pageCount})" else ""
                                c.drawText("$label • ${pdfDoc.name}$suffix", MARGIN, 24f, paint)

                                val destArea = RectF(MARGIN, 50f, PAGE_WIDTH - MARGIN, PAGE_HEIGHT - 42f)
                                val fitScale = minOf(destArea.width() / bmp.width, destArea.height() / bmp.height)
                                val drawW = bmp.width * fitScale
                                val drawH = bmp.height * fitScale
                                val dx = destArea.left + (destArea.width() - drawW) / 2f
                                val dy = destArea.top + (destArea.height() - drawH) / 2f
                                c.drawBitmap(bmp, null, RectF(dx, dy, dx + drawW, dy + drawH), Paint(Paint.ANTI_ALIAS_FLAG).apply { isFilterBitmap = true })

                                drawEditorialFooter(c, pageNum, isTravel, camino.title, languageMode)
                                pdfDocument.finishPage(outPage)
                                bmp.recycle()
                                pageNum++
                            }
                        }
                    }
                }
            } catch (e: Exception) {
                e.printStackTrace()
            }
        }
        return pageNum
    }

    private fun sharePdfFile(context: Context, file: File, title: String, isTravel: Boolean) {
        try {
            val uri: Uri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                file
            )

            val subject = title
            val bodyText = title

            val intent = Intent(Intent.ACTION_SEND).apply {
                type = "application/pdf"
                putExtra(Intent.EXTRA_STREAM, uri)
                putExtra(Intent.EXTRA_SUBJECT, subject)
                putExtra(Intent.EXTRA_TEXT, bodyText)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }

            val chooserTitle = "Compartir: $title"
            val chooser = Intent.createChooser(intent, chooserTitle).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(chooser)
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }
}
