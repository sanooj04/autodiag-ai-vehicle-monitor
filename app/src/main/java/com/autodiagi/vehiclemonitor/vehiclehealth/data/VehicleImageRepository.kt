package com.autodiagi.vehiclemonitor.vehiclehealth.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import kotlin.math.max

data class VehiclePhotos(
    val carBitmap: Bitmap? = null,
    val engineBitmap: Bitmap? = null,
    val carSourceLabel: String? = null,
    val engineSourceLabel: String? = null
)

class VehicleImageRepository {

    companion object {
        private const val USER_AGENT = "AutoDiagAI/0.9.23 (Android)"
        private const val CONNECT_TIMEOUT_MS = 8_000
        private const val READ_TIMEOUT_MS = 8_000
        private const val MAX_CACHE_DIM_PX = 800

        internal fun buildCacheKey(year: Int?, make: String?, model: String?, engineSize: String?): String {
            val raw = listOfNotNull(
                year?.takeIf { it > 0 }?.toString(),
                make?.trim()?.ifBlank { null },
                model?.trim()?.ifBlank { null },
                engineSize?.trim()?.ifBlank { null }
            ).joinToString("_")
            return raw.lowercase().replace(Regex("[^a-z0-9]+"), "_").trim('_').ifBlank { "vehicle" }
        }

        internal fun extractWikipediaThumbnailUrl(json: String): String? {
            val root = JSONObject(json)
            val pages = root.optJSONObject("query")?.optJSONObject("pages") ?: return null
            var bestUrl: String? = null
            var bestIndex = Int.MAX_VALUE
            val keys = pages.keys()
            while (keys.hasNext()) {
                val page = pages.optJSONObject(keys.next()) ?: continue
                val thumb = page.optJSONObject("thumbnail")?.optString("source").orEmpty()
                if (thumb.startsWith("https://")) {
                    val idx = page.optInt("index", Int.MAX_VALUE)
                    if (idx < bestIndex) {
                        bestIndex = idx
                        bestUrl = thumb
                    }
                }
            }
            return bestUrl
        }

        internal fun extractCommonsImageUrl(
            json: String,
            requiredTokens: List<String> = emptyList(),
            anyTokens: List<String> = emptyList()
        ): String? {
            val root = JSONObject(json)
            val pages = root.optJSONObject("query")?.optJSONObject("pages") ?: return null
            var bestUrl: String? = null
            var bestIndex = Int.MAX_VALUE
            val keys = pages.keys()
            while (keys.hasNext()) {
                val page = pages.optJSONObject(keys.next()) ?: continue
                val title = page.optString("title").lowercase()
                if (requiredTokens.isNotEmpty() && requiredTokens.any { it.lowercase() !in title }) continue
                if (anyTokens.isNotEmpty() && anyTokens.none { it.lowercase() in title }) continue
                val infoArray = page.optJSONArray("imageinfo") ?: continue
                val info = infoArray.optJSONObject(0) ?: continue
                val mime = info.optString("mime").lowercase()
                if (mime != "image/jpeg" && mime != "image/png" && mime != "image/webp") continue
                val url = info.optString("thumburl").ifBlank { info.optString("url") }
                if (url.startsWith("https://")) {
                    val idx = page.optInt("index", Int.MAX_VALUE)
                    if (idx < bestIndex) {
                        bestIndex = idx
                        bestUrl = url
                    }
                }
            }
            return bestUrl
        }
    }

    suspend fun fetchVehiclePhotos(
        context: Context,
        year: Int?,
        make: String?,
        model: String?,
        engineSize: String?,
        forceRefresh: Boolean = false
    ): VehiclePhotos = withContext(Dispatchers.IO) {
        val cleanMake = make?.trim().orEmpty()
        val cleanModel = model?.trim().orEmpty()
        if (cleanMake.isBlank() && cleanModel.isBlank()) return@withContext VehiclePhotos()

        val cacheDir = File(context.cacheDir, "vehicle_photos").apply { mkdirs() }
        val key = buildCacheKey(year, cleanMake, cleanModel, engineSize)
        val carFile = File(cacheDir, "${key}_car.jpg")
        val engineFile = File(cacheDir, "${key}_engine.jpg")

        if (forceRefresh) {
            carFile.delete()
            engineFile.delete()
        }

        coroutineScope {
            val carDeferred = async {
                val cached = decodeFileIfValid(carFile)
                if (cached != null) return@async cached to "Cached (Wikipedia)"
                val fetched = fetchCarBitmap(year, cleanMake, cleanModel)
                if (fetched != null) {
                    saveBitmapToCache(fetched, carFile)
                    fetched to "Wikipedia"
                } else null to null
            }

            val engineDeferred = async {
                val cached = decodeFileIfValid(engineFile)
                if (cached != null) return@async cached to "Cached (Wikimedia Commons)"
                val fetched = fetchEngineBitmap(cleanMake, cleanModel, engineSize)
                if (fetched != null) {
                    saveBitmapToCache(fetched, engineFile)
                    fetched to "Wikimedia Commons"
                } else null to null
            }

            val (carBmp, carSrc) = carDeferred.await()
            val (engBmp, engSrc) = engineDeferred.await()
            VehiclePhotos(
                carBitmap = carBmp,
                engineBitmap = engBmp,
                carSourceLabel = carSrc,
                engineSourceLabel = engSrc
            )
        }
    }

    private fun fetchCarBitmap(year: Int?, make: String, model: String): Bitmap? {
        // 1. Prefer exact model-year photo from Wikimedia Commons when year is provided
        if (year != null && year > 0 && make.isNotBlank() && model.isNotBlank()) {
            val exactQuery = "$year $make $model".trim()
            val encoded = URLEncoder.encode(exactQuery, "UTF-8")
            val commonsUrl = "https://commons.wikimedia.org/w/api.php?action=query&generator=search&gsrnamespace=6&gsrsearch=$encoded&gsrlimit=8&prop=imageinfo&iiprop=url|mime&iiurlwidth=800&format=json"
            val json = httpGetText(commonsUrl)
            val imgUrl = json?.let {
                extractCommonsImageUrl(it, requiredTokens = listOf(year.toString(), model))
            }
            if (imgUrl != null) {
                val bmp = httpGetBitmap(imgUrl)
                if (bmp != null) return bmp
            }
        }
        // 2. Fallback to Wikipedia article thumbnail
        val queries = listOfNotNull(
            year?.takeIf { it > 0 }?.let { "$it $make $model".trim() },
            "$make $model".trim()
        ).distinct()
        for (q in queries) {
            val encoded = URLEncoder.encode(q, "UTF-8")
            val apiUrl = "https://en.wikipedia.org/w/api.php?action=query&generator=search&gsrsearch=$encoded&gsrlimit=3&prop=pageimages&piprop=thumbnail&pithumbsize=800&format=json"
            val json = httpGetText(apiUrl) ?: continue
            val imgUrl = extractWikipediaThumbnailUrl(json) ?: continue
            val bmp = httpGetBitmap(imgUrl)
            if (bmp != null) return bmp
        }
        return null
    }

    private fun fetchEngineBitmap(make: String, model: String, engineSize: String?): Bitmap? {
        val cleanEngine = engineSize?.trim().orEmpty()
        val displacementToken = Regex("""\d+(\.\d+)?""").find(cleanEngine)?.value
        val queries = listOfNotNull(
            if (cleanEngine.isNotBlank()) "$make $model $cleanEngine engine".trim() else null,
            "$make $model engine".trim(),
            if (cleanEngine.isNotBlank()) "$make $cleanEngine engine".trim() else null
        ).distinct()
        val required = listOfNotNull(make.ifBlank { null })
        val anyEngineToken = listOfNotNull("engine", "motor", displacementToken)
        for (q in queries) {
            val encoded = URLEncoder.encode(q, "UTF-8")
            val apiUrl = "https://commons.wikimedia.org/w/api.php?action=query&generator=search&gsrnamespace=6&gsrsearch=$encoded&gsrlimit=8&prop=imageinfo&iiprop=url|mime&iiurlwidth=800&format=json"
            val json = httpGetText(apiUrl) ?: continue
            val imgUrl = extractCommonsImageUrl(
                json = json,
                requiredTokens = required,
                anyTokens = anyEngineToken
            ) ?: continue
            val bmp = httpGetBitmap(imgUrl)
            if (bmp != null) return bmp
        }
        return null
    }

    private fun httpGetText(urlStr: String): String? = runCatching {
        val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = CONNECT_TIMEOUT_MS
            readTimeout = READ_TIMEOUT_MS
            setRequestProperty("User-Agent", USER_AGENT)
        }
        try {
            if (conn.responseCode !in 200..299) return@runCatching null
            conn.inputStream.bufferedReader().use { it.readText() }
        } finally {
            conn.disconnect()
        }
    }.getOrNull()

    private fun httpGetBitmap(urlStr: String): Bitmap? = runCatching {
        val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = CONNECT_TIMEOUT_MS
            readTimeout = READ_TIMEOUT_MS
            setRequestProperty("User-Agent", USER_AGENT)
        }
        try {
            if (conn.responseCode !in 200..299) return@runCatching null
            val bytes = conn.inputStream.use { it.readBytes() }
            decodeDownsampled(bytes, MAX_CACHE_DIM_PX)
        } finally {
            conn.disconnect()
        }
    }.getOrNull()

    private fun decodeDownsampled(bytes: ByteArray, maxDim: Int): Bitmap? {
        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
        val maxSide = max(opts.outWidth, opts.outHeight)
        var sample = 1
        while (maxSide / sample > maxDim) sample *= 2
        val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sample }
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, decodeOpts)
    }

    private fun decodeFileIfValid(file: File): Bitmap? {
        if (!file.exists() || file.length() == 0L) return null
        return runCatching { BitmapFactory.decodeFile(file.absolutePath) }.getOrNull()
    }

    private fun saveBitmapToCache(bitmap: Bitmap, file: File) {
        runCatching {
            FileOutputStream(file).use { out ->
                bitmap.compress(Bitmap.CompressFormat.JPEG, 85, out)
            }
        }
    }
}
