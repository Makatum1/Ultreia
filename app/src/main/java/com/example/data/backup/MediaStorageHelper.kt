package com.example.data.backup

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.util.UUID

object MediaStorageHelper {

    private const val MEDIA_DIR_NAME = "ultreia_media"
    private const val MAX_MEDIA_BYTES = 40L * 1024L * 1024L // 40 MB por archivo adjunto

    fun getMediaBaseDir(context: Context): File {
        val dir = File(context.filesDir, MEDIA_DIR_NAME)
        if (!dir.exists()) dir.mkdirs()
        return dir
    }

    /**
     * Copia un archivo desde una URI (content:// o file:// externa) al almacenamiento interno propio
     * de Ultreia, sin borrar ni modificar nunca el archivo original.
     * Si ya está en almacenamiento interno o si no se puede leer (por ejemplo URI antigua), devuelve la URI original.
     */
    suspend fun copyUriToInternalMedia(
        context: Context,
        uriString: String,
        subFolder: String = "attachments",
        preferredName: String? = null
    ): String = withContext(Dispatchers.IO) {
        val trimmed = uriString.trim()
        if (trimmed.isBlank()) return@withContext uriString

        val parsed = try { Uri.parse(trimmed) } catch (_: Exception) { return@withContext uriString }
        val baseDir = getMediaBaseDir(context)

        if (parsed.scheme == "file" && parsed.path != null) {
            val f = File(parsed.path!!)
            if (f.canonicalPath.startsWith(baseDir.canonicalPath) && f.exists()) {
                return@withContext trimmed
            }
        }

        val targetDir = File(baseDir, subFolder).apply { if (!exists()) mkdirs() }
        val displayName = preferredName?.takeIf { it.isNotBlank() }
            ?: resolveFileName(context, parsed)
            ?: "archivo"
        val safeName = displayName
            .replace(Regex("[\\\\/:*?\"<>|]"), "_")
            .replace(Regex("\\s+"), "_")
            .take(80)
            .ifBlank { "archivo" }

        val destFile = File(targetDir, "${UUID.randomUUID().toString().take(8)}_$safeName")
        try {
            val input = when (parsed.scheme) {
                "file" -> parsed.path?.let { File(it).takeIf { f -> f.exists() }?.inputStream() }
                else -> context.contentResolver.openInputStream(parsed)
            } ?: return@withContext uriString

            var total = 0L
            input.use { ins ->
                FileOutputStream(destFile).use { fos ->
                    val buf = ByteArray(8192)
                    while (true) {
                        val read = ins.read(buf)
                        if (read <= 0) break
                        total += read
                        if (total > MAX_MEDIA_BYTES) {
                            destFile.delete()
                            return@withContext uriString
                        }
                        fos.write(buf, 0, read)
                    }
                }
            }
            if (total == 0L) {
                destFile.delete()
                return@withContext uriString
            }
            Uri.fromFile(destFile).toString()
        } catch (_: Exception) {
            if (destFile.exists()) destFile.delete()
            uriString
        }
    }

    fun readBytesFromUri(context: Context, uriString: String): Pair<String, ByteArray>? {
        val trimmed = uriString.trim()
        if (trimmed.isBlank()) return null
        return try {
            val parsed = Uri.parse(trimmed)
            val name = resolveFileName(context, parsed) ?: "media.bin"
            val stream = when (parsed.scheme) {
                "file" -> parsed.path?.let { File(it).takeIf { f -> f.exists() && f.isFile }?.inputStream() }
                null -> File(trimmed).takeIf { it.exists() && it.isFile }?.inputStream()
                else -> context.contentResolver.openInputStream(parsed)
            } ?: return null

            stream.use { ins ->
                val baos = java.io.ByteArrayOutputStream()
                val buf = ByteArray(8192)
                var total = 0L
                while (true) {
                    val read = ins.read(buf)
                    if (read <= 0) break
                    total += read
                    if (total > MAX_MEDIA_BYTES) return null
                    baos.write(buf, 0, read)
                }
                if (baos.size() == 0) return null
                name to baos.toByteArray()
            }
        } catch (_: Exception) {
            null
        }
    }

    fun saveImportedMediaBytes(context: Context, entryName: String, bytes: ByteArray): String? {
        return try {
            val importedDir = File(getMediaBaseDir(context), "imported").apply { if (!exists()) mkdirs() }
            val rawName = entryName.substringAfterLast('/').substringAfterLast('\\')
            val safeName = rawName.replace(Regex("[\\\\/:*?\"<>|]"), "_").ifBlank { "file.bin" }
            val dest = File(importedDir, "${UUID.randomUUID().toString().take(8)}_$safeName")
            FileOutputStream(dest).use { it.write(bytes) }
            Uri.fromFile(dest).toString()
        } catch (_: Exception) {
            null
        }
    }

    private fun resolveFileName(context: Context, uri: Uri): String? {
        if (uri.scheme == "file") {
            return uri.lastPathSegment
        }
        return try {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (idx >= 0) cursor.getString(idx) else null
                } else null
            } ?: uri.lastPathSegment
        } catch (_: Exception) {
            uri.lastPathSegment
        }
    }
}
