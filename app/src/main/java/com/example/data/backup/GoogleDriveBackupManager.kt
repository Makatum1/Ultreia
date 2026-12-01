package com.example.data.backup

import android.content.Context
import android.content.Intent
import android.content.IntentSender
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.AuthorizationResult
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.api.Scope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.asRequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.net.URLEncoder
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

data class CloudBackupFile(
    val id: String,
    val name: String,
    val modifiedTime: String,
    val sizeBytes: Long
)

sealed class DriveAuthOutcome {
    data class Authorized(val accessToken: String, val email: String?) : DriveAuthOutcome()
    data class NeedsResolution(val intentSender: IntentSender) : DriveAuthOutcome()
    data class Error(val message: String) : DriveAuthOutcome()
}

object GoogleDriveBackupManager {

    private const val PREFS_NAME = "ultreia_cloud_prefs"
    private const val KEY_USER_EMAIL = "drive_user_email"
    private const val FOLDER_NAME = "Ultreia Backups"
    private const val MAX_CLOUD_BACKUPS = 5

    private val DRIVE_FILE_SCOPE = Scope("https://www.googleapis.com/auth/drive.file")
    private val EMAIL_SCOPE = Scope("https://www.googleapis.com/auth/userinfo.email")

    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .writeTimeout(120, TimeUnit.SECONDS)
        .build()

    fun getSavedEmail(context: Context): String? {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return prefs.getString(KEY_USER_EMAIL, null)?.takeIf { it.isNotBlank() }
    }

    private fun saveEmail(context: Context, email: String?) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        if (email.isNullOrBlank()) {
            prefs.edit().remove(KEY_USER_EMAIL).apply()
        } else {
            prefs.edit().putString(KEY_USER_EMAIL, email).apply()
        }
    }

    suspend fun signOut(context: Context) {
        saveEmail(context, null)
        withContext(Dispatchers.Main) {
            try {
                suspendCancellableCoroutine<Unit> { cont ->
                    Identity.getSignInClient(context).signOut()
                        .addOnSuccessListener { if (cont.isActive) cont.resume(Unit) }
                        .addOnFailureListener { if (cont.isActive) cont.resume(Unit) }
                }
            } catch (_: Exception) {
            }
        }
    }

    suspend fun authorize(context: Context): DriveAuthOutcome {
        return try {
            val request = AuthorizationRequest.builder()
                .setRequestedScopes(listOf(DRIVE_FILE_SCOPE, EMAIL_SCOPE))
                .build()

            val result = suspendCancellableCoroutine<AuthorizationResult> { cont ->
                Identity.getAuthorizationClient(context)
                    .authorize(request)
                    .addOnSuccessListener { res -> if (cont.isActive) cont.resume(res) }
                    .addOnFailureListener { e -> if (cont.isActive) cont.resumeWithException(e) }
            }

            if (result.hasResolution()) {
                val pending = result.pendingIntent
                if (pending != null) {
                    DriveAuthOutcome.NeedsResolution(pending.intentSender)
                } else {
                    DriveAuthOutcome.Error("No se pudo abrir el selector de cuenta de Google.")
                }
            } else {
                val token = result.accessToken
                if (token.isNullOrBlank()) {
                    DriveAuthOutcome.Error("No se obtuvo token de acceso de Google Drive.")
                } else {
                    val email = fetchUserEmail(token) ?: getSavedEmail(context)
                    saveEmail(context, email)
                    DriveAuthOutcome.Authorized(token, email)
                }
            }
        } catch (e: Exception) {
            DriveAuthOutcome.Error(e.localizedMessage ?: "Error al autorizar Google Drive")
        }
    }

    suspend fun handleResolutionResult(context: Context, data: Intent?): DriveAuthOutcome {
        if (data == null) {
            return DriveAuthOutcome.Error("Inicio de sesión cancelado.")
        }
        return try {
            val result = Identity.getAuthorizationClient(context).getAuthorizationResultFromIntent(data)
            val token = result.accessToken
            if (token.isNullOrBlank()) {
                DriveAuthOutcome.Error("Autorización denegada o sin token válido.")
            } else {
                val email = fetchUserEmail(token) ?: getSavedEmail(context)
                saveEmail(context, email)
                DriveAuthOutcome.Authorized(token, email)
            }
        } catch (e: Exception) {
            DriveAuthOutcome.Error(e.localizedMessage ?: "Error al completar el acceso con Google")
        }
    }

    private suspend fun fetchUserEmail(accessToken: String): String? = withContext(Dispatchers.IO) {
        try {
            val req = Request.Builder()
                .url("https://www.googleapis.com/oauth2/v3/userinfo")
                .header("Authorization", "Bearer $accessToken")
                .get()
                .build()
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@withContext null
                val body = resp.body?.string() ?: return@withContext null
                val json = JSONObject(body)
                json.optString("email").takeIf { it.isNotBlank() }
            }
        } catch (_: Exception) {
            null
        }
    }

    private suspend fun getOrCreateBackupFolderId(accessToken: String): String? = withContext(Dispatchers.IO) {
        val query = "name='$FOLDER_NAME' and mimeType='application/vnd.google-apps.folder' and trashed=false"
        val encodedQ = URLEncoder.encode(query, "UTF-8")
        val searchReq = Request.Builder()
            .url("https://www.googleapis.com/drive/v3/files?q=$encodedQ&fields=files(id,name)")
            .header("Authorization", "Bearer $accessToken")
            .get()
            .build()

        httpClient.newCall(searchReq).execute().use { resp ->
            if (resp.isSuccessful) {
                val body = resp.body?.string()
                if (!body.isNullOrBlank()) {
                    val files = JSONObject(body).optJSONArray("files")
                    if (files != null && files.length() > 0) {
                        return@withContext files.getJSONObject(0).getString("id")
                    }
                }
            }
        }

        val folderMeta = JSONObject().apply {
            put("name", FOLDER_NAME)
            put("mimeType", "application/vnd.google-apps.folder")
        }.toString()

        val createReq = Request.Builder()
            .url("https://www.googleapis.com/drive/v3/files?fields=id")
            .header("Authorization", "Bearer $accessToken")
            .post(folderMeta.toRequestBody("application/json; charset=utf-8".toMediaType()))
            .build()

        httpClient.newCall(createReq).execute().use { resp ->
            if (!resp.isSuccessful) return@withContext null
            val body = resp.body?.string() ?: return@withContext null
            JSONObject(body).optString("id").takeIf { it.isNotBlank() }
        }
    }

    suspend fun uploadBackupZip(accessToken: String, zipFile: File): Result<String> = withContext(Dispatchers.IO) {
        try {
            val folderId = getOrCreateBackupFolderId(accessToken)
                ?: return@withContext Result.failure(IllegalStateException("No se pudo acceder o crear la carpeta '$FOLDER_NAME' en Google Drive."))

            val safeName = zipFile.name.replace("'", "\\'")
            val existingQuery = "name='$safeName' and '$folderId' in parents and trashed=false"
            val encodedQ = URLEncoder.encode(existingQuery, "UTF-8")
            var existingFileId: String? = null

            val searchReq = Request.Builder()
                .url("https://www.googleapis.com/drive/v3/files?q=$encodedQ&fields=files(id)")
                .header("Authorization", "Bearer $accessToken")
                .get()
                .build()
            httpClient.newCall(searchReq).execute().use { resp ->
                if (resp.isSuccessful) {
                    val files = JSONObject(resp.body?.string().orEmpty()).optJSONArray("files")
                    if (files != null && files.length() > 0) {
                        existingFileId = files.getJSONObject(0).optString("id").takeIf { it.isNotBlank() }
                    }
                }
            }

            if (existingFileId != null) {
                val updateReq = Request.Builder()
                    .url("https://www.googleapis.com/upload/drive/v3/files/$existingFileId?uploadType=media")
                    .header("Authorization", "Bearer $accessToken")
                    .patch(zipFile.asRequestBody("application/zip".toMediaType()))
                    .build()
                httpClient.newCall(updateReq).execute().use { resp ->
                    if (!resp.isSuccessful) {
                        return@withContext Result.failure(IllegalStateException("Error al actualizar en Drive (${resp.code})"))
                    }
                }
                pruneOldBackups(accessToken, folderId)
                return@withContext Result.success(zipFile.name)
            }

            val metaJson = JSONObject().apply {
                put("name", zipFile.name)
                put("parents", org.json.JSONArray().put(folderId))
            }.toString()

            val multipartBody = MultipartBody.Builder()
                .setType("multipart/related".toMediaType())
                .addPart(metaJson.toRequestBody("application/json; charset=utf-8".toMediaType()))
                .addPart(zipFile.asRequestBody("application/zip".toMediaType()))
                .build()

            val uploadReq = Request.Builder()
                .url("https://www.googleapis.com/upload/drive/v3/files?uploadType=multipart&fields=id,name")
                .header("Authorization", "Bearer $accessToken")
                .post(multipartBody)
                .build()

            httpClient.newCall(uploadReq).execute().use { resp ->
                if (!resp.isSuccessful) {
                    return@withContext Result.failure(IllegalStateException("Error al subir a Drive (${resp.code})"))
                }
            }
            pruneOldBackups(accessToken, folderId)
            Result.success(zipFile.name)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private suspend fun pruneOldBackups(accessToken: String, folderId: String) = withContext(Dispatchers.IO) {
        try {
            val query = "'$folderId' in parents and trashed=false"
            val encodedQ = URLEncoder.encode(query, "UTF-8")
            val req = Request.Builder()
                .url("https://www.googleapis.com/drive/v3/files?q=$encodedQ&orderBy=modifiedTime%20desc&fields=files(id,name)")
                .header("Authorization", "Bearer $accessToken")
                .get()
                .build()

            val backupIds = mutableListOf<String>()
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@withContext
                val filesArr = JSONObject(resp.body?.string().orEmpty()).optJSONArray("files") ?: return@withContext
                for (i in 0 until filesArr.length()) {
                    val obj = filesArr.getJSONObject(i)
                    val name = obj.optString("name")
                    if (name.endsWith(".zip", ignoreCase = true) || name.endsWith(".json", ignoreCase = true)) {
                        backupIds.add(obj.getString("id"))
                    }
                }
            }

            if (backupIds.size > MAX_CLOUD_BACKUPS) {
                for (oldId in backupIds.drop(MAX_CLOUD_BACKUPS)) {
                    val delReq = Request.Builder()
                        .url("https://www.googleapis.com/drive/v3/files/$oldId")
                        .header("Authorization", "Bearer $accessToken")
                        .delete()
                        .build()
                    try {
                        httpClient.newCall(delReq).execute().close()
                    } catch (_: Exception) {
                    }
                }
            }
        } catch (_: Exception) {
        }
    }

    suspend fun listCloudBackups(accessToken: String): Result<List<CloudBackupFile>> = withContext(Dispatchers.IO) {
        try {
            val folderId = getOrCreateBackupFolderId(accessToken)
                ?: return@withContext Result.success(emptyList())

            val query = "'$folderId' in parents and trashed=false"
            val encodedQ = URLEncoder.encode(query, "UTF-8")
            val req = Request.Builder()
                .url("https://www.googleapis.com/drive/v3/files?q=$encodedQ&orderBy=modifiedTime%20desc&fields=files(id,name,modifiedTime,size)")
                .header("Authorization", "Bearer $accessToken")
                .get()
                .build()

            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    return@withContext Result.failure(IllegalStateException("Error al consultar Google Drive (${resp.code})"))
                }
                val body = resp.body?.string().orEmpty()
                val filesArr = JSONObject(body).optJSONArray("files")
                val list = mutableListOf<CloudBackupFile>()
                if (filesArr != null) {
                    for (i in 0 until filesArr.length()) {
                        val obj = filesArr.getJSONObject(i)
                        val name = obj.optString("name")
                        if (name.endsWith(".zip", ignoreCase = true) || name.endsWith(".json", ignoreCase = true)) {
                            list.add(
                                CloudBackupFile(
                                    id = obj.getString("id"),
                                    name = name,
                                    modifiedTime = obj.optString("modifiedTime"),
                                    sizeBytes = obj.optString("size").toLongOrNull() ?: 0L
                                )
                            )
                        }
                    }
                }
                Result.success(list)
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun downloadBackupFile(accessToken: String, fileId: String, destFile: File): Result<File> = withContext(Dispatchers.IO) {
        try {
            val req = Request.Builder()
                .url("https://www.googleapis.com/drive/v3/files/$fileId?alt=media")
                .header("Authorization", "Bearer $accessToken")
                .get()
                .build()

            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    return@withContext Result.failure(IllegalStateException("Error al descargar desde Drive (${resp.code})"))
                }
                val bodyStream = resp.body?.byteStream()
                    ?: return@withContext Result.failure(IllegalStateException("Respuesta vacía de Google Drive"))
                destFile.parentFile?.mkdirs()
                FileOutputStream(destFile).use { fos ->
                    bodyStream.copyTo(fos)
                }
            }
            Result.success(destFile)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }
}
