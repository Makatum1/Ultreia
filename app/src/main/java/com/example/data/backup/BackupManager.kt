package com.example.data.backup

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.FileProvider
import com.example.data.model.AccommodationEntity
import com.example.data.model.CaminoEntity
import com.example.data.model.StageEntity
import com.example.data.repository.CaminoRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.InputStream
import java.io.File
import java.io.FileOutputStream
import java.text.Normalizer
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

data class ParsedCaminoData(
    val camino: CaminoEntity,
    val stages: List<StageEntity>,
    val accommodationsByStageIndex: Map<Int, List<AccommodationEntity>>
)

data class ImportConflict(
    val importedTitle: String,
    val existingCamino: CaminoEntity,
    val parsedData: ParsedCaminoData
)

enum class GlobalBackupType {
    CAMINOS_ONLY,
    VIAJES_ONLY,
    COMPLETE_ALL
}

object BackupManager {

    fun stripAccents(text: String): String {
        val map = mapOf(
            'á' to 'a', 'é' to 'e', 'í' to 'i', 'ó' to 'o', 'ú' to 'u', 'ü' to 'u', 'ñ' to 'n',
            'Á' to 'A', 'É' to 'E', 'Í' to 'I', 'Ó' to 'O', 'Ú' to 'U', 'Ü' to 'U', 'Ñ' to 'N'
        )
        val sb = StringBuilder(text.length)
        for (ch in text) {
            sb.append(map[ch] ?: ch)
        }
        val normalized = Normalizer.normalize(sb.toString(), Normalizer.Form.NFD)
        return normalized.replace("\\p{InCombiningDiacriticalMarks}+".toRegex(), "")
    }

    fun sanitizeForFileName(input: String): String {
        val unaccented = stripAccents(input.trim())
            .removePrefix("Camino_")
            .removePrefix("Viaje_")
            .removePrefix("camino_")
            .removePrefix("viaje_")
        return unaccented
            .replace("\\s+".toRegex(), "_")
            .replace("[^a-zA-Z0-9_-]".toRegex(), "")
            .replace("_+".toRegex(), "_")
            .trim('_')
            .ifBlank { "Ruta" }
    }

    fun normalizeName(s: String): String {
        val clean = s.trim()
            .removePrefix("Camino_")
            .removePrefix("Viaje_")
            .removePrefix("camino_")
            .removePrefix("viaje_")
        val unaccented = stripAccents(clean)
        return unaccented
            .lowercase()
            .replace("[^a-z0-9]".toRegex(), "")
    }

    fun capitalizeFirst(s: String): String {
        val trimmed = s.trim()
        return if (trimmed.isNotEmpty()) {
            trimmed.replaceFirstChar { if (it.isLowerCase()) it.titlecase() else it.toString() }
        } else trimmed
    }

    /**
     * Genera la nomenclatura estándar para copias de seguridad:
     * - Camino: Camino - <Nombre>.zip / .json
     * - Viaje: Viaje - <Nombre>.zip / .json
     */
    fun getSanitizedFileName(title: String, isTravelGuide: Boolean, extension: String = "zip"): String {
        val prefix = if (isTravelGuide) "Viaje - " else "Camino - "
        val clean = title.trim()
            .replace(Regex("[\\\\/:*?\"<>|]"), "_")
            .replace(Regex("\\s+"), " ")
            .ifBlank { "Ruta" }
        return "${prefix}${clean}.${extension.removePrefix(".")}"
    }

    /**
     * Serializes caminos to JSON string
     */
    suspend fun serializeCaminosToJson(
        caminos: List<CaminoEntity>,
        repository: CaminoRepository
    ): String = withContext(Dispatchers.IO) {
        val root = JSONObject()
        root.put("version", 2)
        root.put("appName", "Ultreia")
        root.put("exportedAt", System.currentTimeMillis())

        val caminosArray = JSONArray()
        for (camino in caminos) {
            val stages = repository.getStagesForCaminoOnce(camino.id)
            val allAccommodations = repository.getAllAccommodationsForCaminoOnce(camino.id)
            val accMap = allAccommodations.groupBy { it.stageId }

            val caminoObj = serializeCamino(camino, stages, accMap)
            caminosArray.put(caminoObj)
        }
        root.put("caminos", caminosArray)
        root.toString(2)
    }

    /**
     * Generates a ZIP file containing the backup JSON without opening a share sheet.
     */
    suspend fun createZipFile(
        context: Context,
        caminos: List<CaminoEntity>,
        zipFileName: String,
        repository: CaminoRepository
    ): File? = withContext(Dispatchers.IO) {
        try {
            val mediaEntries = LinkedHashMap<String, ByteArray>()
            val uriToZipRef = HashMap<String, String>()
            var mediaIdx = 0

            fun packUri(uriStr: String?): String {
                val trimmed = uriStr?.trim().orEmpty()
                if (trimmed.isBlank()) return ""
                uriToZipRef[trimmed]?.let { return it }
                val loaded = MediaStorageHelper.readBytesFromUri(context, trimmed) ?: return trimmed
                val (rawName, bytes) = loaded
                val safeName = rawName.replace(Regex("[\\\\/:*?\"<>|]"), "_").replace(Regex("\\s+"), "_").take(60).ifBlank { "file" }
                mediaIdx++
                val zipPath = "media/${mediaIdx}_$safeName"
                val refToken = "ultreia_zip_media/${mediaIdx}_$safeName"
                mediaEntries[zipPath] = bytes
                uriToZipRef[trimmed] = refToken
                return refToken
            }

            fun packJsonArrayField(jsonStr: String, fieldKey: String): String {
                if (jsonStr.isBlank() || jsonStr == "[]") return jsonStr
                return try {
                    val arr = JSONArray(jsonStr)
                    for (i in 0 until arr.length()) {
                        val item = arr.optJSONObject(i) ?: continue
                        val rawUri = item.optString(fieldKey, "")
                        if (rawUri.isNotBlank()) {
                            item.put(fieldKey, packUri(rawUri))
                        }
                    }
                    arr.toString()
                } catch (_: Exception) {
                    jsonStr
                }
            }

            val root = JSONObject()
            root.put("version", 3)
            root.put("appName", "Ultreia")
            root.put("exportedAt", System.currentTimeMillis())

            val caminosArray = JSONArray()
            for (camino in caminos) {
                val stages = repository.getStagesForCaminoOnce(camino.id).map { st ->
                    st.copy(
                        diaryPhotoUri = st.diaryPhotoUri?.let { packUri(it).takeIf { p -> p.isNotBlank() } },
                        vivenciasJson = packJsonArrayField(st.vivenciasJson, "photoUri"),
                        attachedFilesJson = packJsonArrayField(st.attachedFilesJson, "uri"),
                        expensePdfUri = st.expensePdfUri?.let { packUri(it).takeIf { p -> p.isNotBlank() } },
                        expensePdfsJson = packJsonArrayField(st.expensePdfsJson, "uri")
                    )
                }
                val packedCamino = camino.copy(
                    coverPhotoUri = camino.coverPhotoUri?.let { packUri(it).takeIf { p -> p.isNotBlank() } },
                    attachedFilesJson = packJsonArrayField(camino.attachedFilesJson, "uri")
                )
                val allAccommodations = repository.getAllAccommodationsForCaminoOnce(camino.id)
                val accMap = allAccommodations.groupBy { it.stageId }
                caminosArray.put(serializeCamino(packedCamino, stages, accMap))
            }
            root.put("caminos", caminosArray)
            val jsonString = root.toString(2)

            val outputDir = File(context.cacheDir, "backups")
            if (!outputDir.exists()) outputDir.mkdirs()

            val actualName = if (zipFileName.endsWith(".zip", ignoreCase = true)) zipFileName else "$zipFileName.zip"
            val zipFile = File(outputDir, actualName)
            FileOutputStream(zipFile).use { fos ->
                ZipOutputStream(fos).use { zos ->
                    zos.putNextEntry(ZipEntry("ultreia_backup.json"))
                    zos.write(jsonString.toByteArray(Charsets.UTF_8))
                    zos.closeEntry()

                    for ((entryPath, bytes) in mediaEntries) {
                        zos.putNextEntry(ZipEntry(entryPath))
                        zos.write(bytes)
                        zos.closeEntry()
                    }
                }
            }
            zipFile
        } catch (e: Exception) {
            e.printStackTrace()
            null
        }
    }

    /**
     * Generates a ZIP file containing the backup JSON and shares it
     */
    suspend fun exportToZip(
        context: Context,
        caminos: List<CaminoEntity>,
        zipFileName: String,
        shareSubject: String,
        repository: CaminoRepository
    ): File? = withContext(Dispatchers.IO) {
        val zipFile = createZipFile(context, caminos, zipFileName, repository) ?: return@withContext null
        withContext(Dispatchers.Main) {
            shareFile(context, zipFile, "application/zip", shareSubject)
        }
        zipFile
    }

    /**
     * Exportación individual de un Camino o Viaje en formato JSON
     * Aplica la nomenclatura automática Camino_[Nombre] o Viaje_[Nombre]
     */
    suspend fun exportSingleCaminoJson(
        context: Context,
        caminoId: Long,
        repository: CaminoRepository
    ): File? = withContext(Dispatchers.IO) {
        try {
            val camino = repository.getCaminoByIdOnce(caminoId) ?: return@withContext null
            val jsonString = serializeCaminosToJson(listOf(camino), repository)

            val outputDir = File(context.cacheDir, "backups")
            if (!outputDir.exists()) outputDir.mkdirs()

            val fileName = getSanitizedFileName(camino.title, camino.isTravelGuide, "json")
            val jsonFile = File(outputDir, fileName)
            FileOutputStream(jsonFile).use { fos ->
                fos.write(jsonString.toByteArray(Charsets.UTF_8))
            }

            withContext(Dispatchers.Main) {
                shareFile(context, jsonFile, "application/json", "Exportación: ${camino.title}")
            }
            jsonFile
        } catch (e: Exception) {
            e.printStackTrace()
            null
        }
    }

    /**
     * Exportación individual de un Camino o Viaje en formato ZIP
     * Aplica la nomenclatura automática Camino_[Nombre] o Viaje_[Nombre]
     */
    suspend fun exportSingleCaminoZip(
        context: Context,
        caminoId: Long,
        repository: CaminoRepository
    ): File? = withContext(Dispatchers.IO) {
        val camino = repository.getCaminoByIdOnce(caminoId) ?: return@withContext null
        val fileName = getSanitizedFileName(camino.title, camino.isTravelGuide, "zip")
        exportToZip(
            context = context,
            caminos = listOf(camino),
            zipFileName = fileName,
            shareSubject = "Exportación: ${camino.title}",
            repository = repository
        )
    }

    /**
     * Exportación de la Copia de Seguridad Global con opciones:
     * 1. CAMINOS_ONLY: Solo Caminos
     * 2. VIAJES_ONLY: Solo Viajes
     * 3. COMPLETE_ALL: Tanto Caminos como Viajes
     */
    suspend fun exportGlobalBackupZip(
        context: Context,
        backupType: GlobalBackupType,
        repository: CaminoRepository
    ): File? = withContext(Dispatchers.IO) {
        val allCaminos = repository.getAllCaminosOnce()
        val filteredList = when (backupType) {
            GlobalBackupType.CAMINOS_ONLY -> allCaminos.filter { !it.isTravelGuide }
            GlobalBackupType.VIAJES_ONLY -> allCaminos.filter { it.isTravelGuide }
            GlobalBackupType.COMPLETE_ALL -> allCaminos
        }

        val dateSuffix = SimpleDateFormat("dd-MM-yy", Locale.US).format(Date())
        val fileName = when (backupType) {
            GlobalBackupType.CAMINOS_ONLY -> "Ultreia - Caminos_${dateSuffix}.zip"
            GlobalBackupType.VIAJES_ONLY -> "Ultreia - Viajes_${dateSuffix}.zip"
            GlobalBackupType.COMPLETE_ALL -> "Ultreia - Completo_${dateSuffix}.zip"
        }

        val subject = when (backupType) {
            GlobalBackupType.CAMINOS_ONLY -> "Copia de Seguridad - Todos los Caminos"
            GlobalBackupType.VIAJES_ONLY -> "Copia de Seguridad - Todos los Viajes"
            GlobalBackupType.COMPLETE_ALL -> "Copia de Seguridad Completa (Caminos y Viajes)"
        }

        exportToZip(
            context = context,
            caminos = filteredList,
            zipFileName = fileName,
            shareSubject = subject,
            repository = repository
        )
    }

    /**
     * Reads file from URI, which can be either a .zip or a .json file
     */
    suspend fun readJsonFromUri(context: Context, uri: Uri): String? = withContext(Dispatchers.IO) {
        try {
            val inputStream = context.contentResolver.openInputStream(uri) ?: return@withContext null
            val headerBytes = ByteArray(4)
            val bufferedStream = BufferedInputStream(inputStream)
            bufferedStream.mark(4)
            val bytesRead = bufferedStream.read(headerBytes, 0, 4)
            bufferedStream.reset()

            // Check if ZIP magic number: 0x50 0x4B 0x03 0x04 ("PK..")
            val isZip = bytesRead == 4 &&
                    headerBytes[0] == 0x50.toByte() &&
                    headerBytes[1] == 0x4B.toByte() &&
                    headerBytes[2] == 0x03.toByte() &&
                    headerBytes[3] == 0x04.toByte()

            if (isZip) {
                var jsonText: String? = null
                val mediaUriMap = HashMap<String, String>()
                ZipInputStream(bufferedStream).use { zis ->
                    var entry: ZipEntry? = zis.nextEntry
                    while (entry != null) {
                        val name = entry.name
                        val isSafeEntry = !name.contains("..") && !name.startsWith("/") && !name.startsWith("\\")
                        if (!entry.isDirectory && isSafeEntry) {
                            if (name.endsWith(".json", ignoreCase = true) && jsonText == null) {
                                jsonText = readStreamLimited(zis)
                            } else if (name.startsWith("media/", ignoreCase = true)) {
                                val bytes = readBinaryStreamLimited(zis)
                                if (bytes != null) {
                                    val restoredUri = MediaStorageHelper.saveImportedMediaBytes(context, name, bytes)
                                    if (restoredUri != null) {
                                        val token = "ultreia_zip_media/" + name.removePrefix("media/").removePrefix("MEDIA/")
                                        mediaUriMap[token] = restoredUri
                                    }
                                }
                            }
                        }
                        entry = zis.nextEntry
                    }
                }
                if (jsonText != null && mediaUriMap.isNotEmpty()) {
                    var resolvedJson = jsonText!!
                    for ((token, localUri) in mediaUriMap) {
                        resolvedJson = resolvedJson.replace(token, localUri)
                    }
                    resolvedJson
                } else {
                    jsonText
                }
            } else {
                readStreamLimited(bufferedStream)
            }
        } catch (e: Exception) {
            e.printStackTrace()
            null
        }
    }

    private fun readBinaryStreamLimited(input: InputStream, maxBytes: Long = 40L * 1024L * 1024L): ByteArray? {
        val baos = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        var total = 0L
        while (true) {
            val read = input.read(buffer)
            if (read <= 0) break
            total += read
            if (total > maxBytes) {
                return null
            }
            baos.write(buffer, 0, read)
        }
        return if (baos.size() > 0) baos.toByteArray() else null
    }

    private fun readStreamLimited(input: InputStream, maxBytes: Long = 100L * 1024L * 1024L): String? {
        val baos = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        var total = 0L
        while (true) {
            val read = input.read(buffer)
            if (read <= 0) break
            total += read
            if (total > maxBytes) {
                return null
            }
            baos.write(buffer, 0, read)
        }
        return baos.toString(Charsets.UTF_8.name())
    }

    /**
     * Parsea el JSON y separa rigurosamente Caminos y Viajes según el prefijo Camino_ / Viaje_
     * o la propiedad isTravelGuide, garantizando que nunca se mezclen perfiles.
     */
    fun parseJsonContent(jsonString: String): List<ParsedCaminoData> {
        val list = mutableListOf<ParsedCaminoData>()
        val root = JSONObject(jsonString)
        val caminosArray = root.optJSONArray("caminos") ?: return emptyList()

        for (i in 0 until caminosArray.length()) {
            val caminoObj = caminosArray.getJSONObject(i)
            val rawTitle = caminoObj.optString("title", "Ruta Importada")

            // Reconocimiento de prefijos según requisito 5
            val isPrefixedViaje = rawTitle.startsWith("Viaje_", ignoreCase = true)
            val isPrefixedCamino = rawTitle.startsWith("Camino_", ignoreCase = true)

            val isTravelGuide = when {
                isPrefixedViaje -> true
                isPrefixedCamino -> false
                else -> caminoObj.optBoolean("isTravelGuide", false)
            }

            // Limpieza del título para visualización en app
            val cleanTitle = rawTitle
                .removePrefix("Camino_")
                .removePrefix("Viaje_")
                .removePrefix("camino_")
                .removePrefix("viaje_")
            val rawCapTitle = capitalizeFirst(cleanTitle)

            val parsedCamino = CaminoEntity(
                id = 0,
                title = rawCapTitle,
                subtitle = caminoObj.optString("subtitle", ""),
                coverPhotoResName = caminoObj.optString("coverPhotoResName", "img_camino_hero"),
                coverPhotoUri = caminoObj.optString("coverPhotoUri").takeIf { it.isNotBlank() },
                pilgrimName = caminoObj.optString("pilgrimName", ""),
                startDate = caminoObj.optString("startDate", ""),
                totalEstimatedKm = caminoObj.optDouble("totalEstimatedKm", 0.0),
                isTravelGuide = isTravelGuide,
                attachedFilesJson = caminoObj.optString("attachedFilesJson", "[]")
            )

            val stagesArray = caminoObj.optJSONArray("stages") ?: JSONArray()
            val stagesList = mutableListOf<StageEntity>()
            val accMap = mutableMapOf<Int, MutableList<AccommodationEntity>>()

            for (j in 0 until stagesArray.length()) {
                val stageObj = stagesArray.getJSONObject(j)
                val stage = StageEntity(
                    id = 0,
                    caminoId = 0,
                    dayNumber = stageObj.optInt("dayNumber", j + 1),
                    date = stageObj.optString("date", ""),
                    title = stageObj.optString("title", if (isTravelGuide) "Día ${j + 1}" else "Etapa ${j + 1}"),
                    origin = stageObj.optString("origin", ""),
                    destination = stageObj.optString("destination", ""),
                    distanceKm = stageObj.optDouble("distanceKm", 0.0),
                    elevationGainM = stageObj.optInt("elevationGainM", 0),
                    elevationLossM = stageObj.optInt("elevationLossM", 0),
                    estimatedTime = stageObj.optString("estimatedTime", "5h 00m"),
                    difficulty = stageObj.optString("difficulty", "Moderada"),
                    isCompleted = stageObj.optBoolean("isCompleted", false),
                    completedDate = stageObj.optString("completedDate", ""),
                    stageNotes = stageObj.optString("stageNotes", ""),
                    diaryNotes = stageObj.optString("diaryNotes", ""),
                    diaryPhotoUri = stageObj.optString("diaryPhotoUri").takeIf { it.isNotBlank() },
                    vivenciasJson = stageObj.optString("vivenciasJson", "[]"),
                    attachedFilesJson = stageObj.optString("attachedFilesJson", "[]"),
                    agendaJson = stageObj.optString("agendaJson", "[]"),
                    gpxTrackJson = stageObj.optString("gpxTrackJson").takeIf { it.isNotBlank() },
                    spentAmount = stageObj.optDouble("spentAmount", 0.0),
                    expensePdfUri = stageObj.optString("expensePdfUri").takeIf { it.isNotBlank() },
                    expensePdfName = stageObj.optString("expensePdfName").takeIf { it.isNotBlank() },
                    expensePdfsJson = stageObj.optString("expensePdfsJson", "[]")
                )
                stagesList.add(stage)

                val accArray = stageObj.optJSONArray("accommodations") ?: JSONArray()
                val accList = mutableListOf<AccommodationEntity>()
                for (k in 0 until accArray.length()) {
                    val accObj = accArray.getJSONObject(k)
                    val acc = AccommodationEntity(
                        id = 0,
                        stageId = 0,
                        name = accObj.optString("name", "Alojamiento"),
                        address = accObj.optString("address", ""),
                        phone = accObj.optString("phone", ""),
                        roomOptionsJson = accObj.optString("roomOptionsJson", "[]"),
                        notes = accObj.optString("notes", ""),
                        isBooked = accObj.optBoolean("isBooked", false)
                    )
                    accList.add(acc)
                }
                accMap[j] = accList
            }

            list.add(ParsedCaminoData(parsedCamino, stagesList, accMap))
        }

        return list
    }

    /**
     * Checks if any parsed camino matches existing ones in the same profile ignoring case and accents
     */
    suspend fun findConflicts(
        parsedList: List<ParsedCaminoData>,
        repository: CaminoRepository
    ): List<ImportConflict> = withContext(Dispatchers.IO) {
        val existing = repository.getAllCaminosOnce()
        val conflicts = mutableListOf<ImportConflict>()

        for (parsed in parsedList) {
            val normParsed = normalizeName(parsed.camino.title)
            val match = existing.firstOrNull { 
                it.isTravelGuide == parsed.camino.isTravelGuide && normalizeName(it.title) == normParsed 
            }
            if (match != null) {
                conflicts.add(ImportConflict(parsed.camino.title, match, parsed))
            }
        }
        conflicts
    }

    /**
     * Inserts or overwrites the caminos into repository
     */
    suspend fun applyImport(
        parsedList: List<ParsedCaminoData>,
        overwrittenCaminoIds: Set<Long>,
        repository: CaminoRepository
    ): Int = withContext(Dispatchers.IO) {
        repository.runInTransaction {
            val existing = repository.getAllCaminosOnce()
            var importedCount = 0

            for (parsed in parsedList) {
                val normParsed = normalizeName(parsed.camino.title)
                val match = existing.firstOrNull {
                    it.isTravelGuide == parsed.camino.isTravelGuide && normalizeName(it.title) == normParsed
                }

                val targetCaminoId: Long
                if (match != null && overwrittenCaminoIds.contains(match.id)) {
                    // Overwrite existing in the same profile
                    val oldStages = repository.getStagesForCaminoOnce(match.id)
                    for (oldStage in oldStages) {
                        repository.deleteStage(oldStage)
                    }
                    val updatedCamino = parsed.camino.copy(id = match.id, isTravelGuide = match.isTravelGuide)
                    repository.updateCamino(updatedCamino)
                    targetCaminoId = match.id
                } else if (match != null) {
                    // User declined overwrite, skip
                    continue
                } else {
                    // Create new with first letter capitalized, preserving profile
                    val capTitle = capitalizeFirst(parsed.camino.title)
                    val newCamino = parsed.camino.copy(id = 0, title = capTitle)
                    targetCaminoId = repository.insertCamino(newCamino)
                }

                // Insert stages & accommodations
                for ((index, stage) in parsed.stages.withIndex()) {
                    val newStage = stage.copy(id = 0, caminoId = targetCaminoId)
                    val newStageId = repository.insertStage(newStage)

                    val accommodations = parsed.accommodationsByStageIndex[index] ?: emptyList()
                    for (acc in accommodations) {
                        val newAcc = acc.copy(id = 0, stageId = newStageId)
                        repository.insertAccommodation(newAcc)
                    }
                }
                importedCount++
            }
            importedCount
        }
    }

    private fun serializeCamino(
        camino: CaminoEntity,
        stages: List<StageEntity>,
        accMap: Map<Long, List<AccommodationEntity>>
    ): JSONObject {
        val obj = JSONObject()
        // Prefijo estándar en el título serializado para facilitar portabilidad
        val prefix = if (camino.isTravelGuide) "Viaje_" else "Camino_"
        val clean = camino.title.removePrefix("Camino_").removePrefix("Viaje_")
        obj.put("title", "${prefix}${clean}")
        obj.put("subtitle", camino.subtitle)
        obj.put("coverPhotoResName", camino.coverPhotoResName)
        obj.put("coverPhotoUri", camino.coverPhotoUri ?: "")
        obj.put("pilgrimName", camino.pilgrimName)
        obj.put("startDate", camino.startDate)
        obj.put("totalEstimatedKm", camino.totalEstimatedKm)
        obj.put("isTravelGuide", camino.isTravelGuide)
        obj.put("attachedFilesJson", camino.attachedFilesJson)

        val stagesArray = JSONArray()
        for (stage in stages) {
            val stageObj = JSONObject()
            stageObj.put("dayNumber", stage.dayNumber)
            stageObj.put("date", stage.date)
            stageObj.put("title", stage.title)
            stageObj.put("origin", stage.origin)
            stageObj.put("destination", stage.destination)
            stageObj.put("distanceKm", stage.distanceKm)
            stageObj.put("elevationGainM", stage.elevationGainM)
            stageObj.put("elevationLossM", stage.elevationLossM)
            stageObj.put("estimatedTime", stage.estimatedTime)
            stageObj.put("difficulty", stage.difficulty)
            stageObj.put("isCompleted", stage.isCompleted)
            stageObj.put("completedDate", stage.completedDate)
            stageObj.put("stageNotes", stage.stageNotes)
            stageObj.put("diaryNotes", stage.diaryNotes)
            stageObj.put("diaryPhotoUri", stage.diaryPhotoUri ?: "")
            stageObj.put("vivenciasJson", stage.vivenciasJson)
            stageObj.put("attachedFilesJson", stage.attachedFilesJson)
            stageObj.put("agendaJson", stage.agendaJson)
            stageObj.put("gpxTrackJson", stage.gpxTrackJson ?: "")
            stageObj.put("spentAmount", stage.spentAmount)
            stageObj.put("expensePdfUri", stage.expensePdfUri ?: "")
            stageObj.put("expensePdfName", stage.expensePdfName ?: "")
            stageObj.put("expensePdfsJson", stage.expensePdfsJson)

            val accArray = JSONArray()
            val accommodations = accMap[stage.id] ?: emptyList()
            for (acc in accommodations) {
                val accObj = JSONObject()
                accObj.put("name", acc.name)
                accObj.put("address", acc.address)
                accObj.put("phone", acc.phone)
                accObj.put("roomOptionsJson", acc.roomOptionsJson)
                accObj.put("notes", acc.notes)
                accObj.put("isBooked", acc.isBooked)
                accArray.put(accObj)
            }
            stageObj.put("accommodations", accArray)
            stagesArray.put(stageObj)
        }
        obj.put("stages", stagesArray)
        return obj
    }

    private fun shareFile(context: Context, file: File, mimeType: String, title: String) {
        val uri: Uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            file
        )
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = mimeType
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, title)
            putExtra(Intent.EXTRA_TEXT, "Archivo generado con Ultreia.")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(intent, "Compartir con"))
    }
}
