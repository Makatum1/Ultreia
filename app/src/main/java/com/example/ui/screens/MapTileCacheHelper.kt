package com.example.ui.screens

import android.content.Context
import android.net.Uri
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import okhttp3.Cache
import okhttp3.CacheControl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.ByteArrayInputStream
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * Caché persistente en disco (80 MB en filesDir/ultreia_tile_cache) para teselas cartográficas.
 * Primero intenta leer la tesela desde el almacenamiento local del teléfono sin usar red;
 * solo descarga de internet las teselas que aún no estén guardadas y las conserva 30 días.
 */
object MapTileCacheHelper {

    private const val LOCAL_APP_HOST = "appassets.ultreia.local"
    private const val TILE_CACHE_BYTES = 80L * 1024L * 1024L
    private const val TILE_CACHE_MAX_AGE_SECONDS = 30 * 24 * 60 * 60

    @Volatile
    private var cachedClient: OkHttpClient? = null

    private val allowedTileHosts = setOf(
        "mt0.google.com",
        "mt1.google.com",
        "mt2.google.com",
        "mt3.google.com",
        "a.basemaps.cartocdn.com",
        "b.basemaps.cartocdn.com",
        "c.basemaps.cartocdn.com",
        "d.basemaps.cartocdn.com",
        "maps.geoapify.com",
        "www.ign.es",
        "data.geopf.fr",
        "cartografia.dgterritorio.gov.pt"
    )

    fun getTileHttpClient(context: Context): OkHttpClient {
        cachedClient?.let { return it }
        synchronized(this) {
            cachedClient?.let { return it }
            val cacheDir = File(context.applicationContext.filesDir, "ultreia_tile_cache")
            if (!cacheDir.exists()) {
                cacheDir.mkdirs()
            }
            val client = OkHttpClient.Builder()
                .cache(Cache(cacheDir, TILE_CACHE_BYTES))
                .connectTimeout(12, TimeUnit.SECONDS)
                .readTimeout(15, TimeUnit.SECONDS)
                .addNetworkInterceptor { chain ->
                    val response = chain.proceed(chain.request())
                    response.newBuilder()
                        .removeHeader("Pragma")
                        .removeHeader("Cache-Control")
                        .header("Cache-Control", "public, max-age=$TILE_CACHE_MAX_AGE_SECONDS")
                        .build()
                }
                .build()
            cachedClient = client
            return client
        }
    }

    fun createWebViewClient(context: Context): WebViewClient {
        val appContext = context.applicationContext
        val client = getTileHttpClient(appContext)
        return object : WebViewClient() {
            override fun shouldInterceptRequest(
                view: WebView?,
                request: WebResourceRequest?
            ): WebResourceResponse? {
                val url = request?.url ?: return null
                val host = url.host?.lowercase() ?: return null

                if (host == LOCAL_APP_HOST) {
                    return serveLocalAsset(appContext, url)
                }

                if (url.scheme == "https" && host in allowedTileHosts) {
                    return fetchTileWithDiskCache(client, url.toString())
                }
                return super.shouldInterceptRequest(view, request)
            }
        }
    }

    private fun serveLocalAsset(context: Context, uri: Uri): WebResourceResponse? {
        val assetPath = uri.path?.trimStart('/') ?: return null
        return try {
            val stream = context.assets.open(assetPath)
            val mimeType = when {
                assetPath.endsWith(".html") -> "text/html"
                assetPath.endsWith(".js") -> "application/javascript"
                assetPath.endsWith(".css") -> "text/css"
                assetPath.endsWith(".png") -> "image/png"
                else -> "application/octet-stream"
            }
            WebResourceResponse(mimeType, "UTF-8", stream)
        } catch (_: Exception) {
            null
        }
    }

    private fun fetchTileWithDiskCache(client: OkHttpClient, url: String): WebResourceResponse? {
        // 1. Leer primero de caché local del teléfono (sin gastar datos ni esperar red)
        try {
            val cacheOnlyReq = Request.Builder()
                .url(url)
                .cacheControl(CacheControl.FORCE_CACHE)
                .header("User-Agent", "UltreiaAndroid/1.0")
                .build()
            client.newCall(cacheOnlyReq).execute().use { cachedResp ->
                if (cachedResp.isSuccessful) {
                    val bytes = cachedResp.body?.bytes()
                    if (bytes != null && bytes.isNotEmpty()) {
                        val mime = cachedResp.header("Content-Type")?.substringBefore(';')?.trim()
                            ?: guessImageMime(url)
                        return WebResourceResponse(mime, null, ByteArrayInputStream(bytes))
                    }
                }
            }
        } catch (_: Exception) {
        }

        // 2. Solo si no estaba en caché local, descargar de internet y guardar en caché
        return try {
            val netReq = Request.Builder()
                .url(url)
                .header("User-Agent", "UltreiaAndroid/1.0")
                .build()
            client.newCall(netReq).execute().use { netResp ->
                if (netResp.isSuccessful) {
                    val bytes = netResp.body?.bytes()
                    if (bytes != null && bytes.isNotEmpty()) {
                        val mime = netResp.header("Content-Type")?.substringBefore(';')?.trim()
                            ?: guessImageMime(url)
                        return WebResourceResponse(mime, null, ByteArrayInputStream(bytes))
                    }
                }
                null
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun guessImageMime(url: String): String {
        val lower = url.lowercase()
        return if (lower.contains("jpeg") || lower.contains(".jpg")) "image/jpeg" else "image/png"
    }
}
