package com.autodiagi.vehiclemonitor.vehiclehealth.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import kotlin.math.max

data class VehiclePhotos(
    val carBitmap: Bitmap? = null,
    val carSourceLabel: String? = null
)

class VehicleImageRepository {

    companion object {
        private const val USER_AGENT = "AutoDiagAI/0.9.23 (Android)"
        private const val CONNECT_TIMEOUT_MS = 10_000
        private const val READ_TIMEOUT_MS = 10_000
        private const val MAX_CACHE_DIM_PX = 1024

        val bodyStyleUrls = mapOf(
            "SUV" to "https://github.com/user-attachments/assets/132ec51c-4b5b-433a-bd88-0676b26d8313",
            "HATCHBACK" to "https://github.com/user-attachments/assets/40660f9e-cd6c-48b4-82ee-06b208fa75e1",
            "VAN" to "https://github.com/user-attachments/assets/1ffb3075-8025-4122-b258-c07a9097e366",
            "COUPE" to "https://github.com/user-attachments/assets/e1620a23-6447-4eeb-b2f3-0e86b8823527",
            "TRUCK" to "https://github.com/user-attachments/assets/69d30089-a0ff-4e78-bc46-5b7218684bb3",
            "SEDAN" to "https://github.com/user-attachments/assets/75949d01-e737-4f81-80a2-b26a6efbdf1a"
        )

        internal fun buildCacheKey(year: Int?, make: String?, model: String?, engineSize: String?): String {
            val raw = listOfNotNull(
                year?.takeIf { it > 0 }?.toString(),
                make?.trim()?.ifBlank { null },
                model?.trim()?.ifBlank { null },
                engineSize?.trim()?.ifBlank { null }
            ).joinToString("_")
            return raw.lowercase().replace(Regex("[^a-z0-9]+"), "_").trim('_').ifBlank { "vehicle" }
        }
    }

    suspend fun fetchVehiclePhotos(
        context: Context,
        year: Int?,
        make: String?,
        model: String?,
        engineSize: String?,
        bodyStyle: String? = null,
        forceRefresh: Boolean = false
    ): VehiclePhotos = withContext(Dispatchers.IO) {
        val styleKey = bodyStyle?.uppercase() ?: "SEDAN"
        val imageUrl = bodyStyleUrls[styleKey] ?: bodyStyleUrls["SEDAN"]!!

        val cacheDir = File(context.cacheDir, "vehicle_photos").apply { mkdirs() }
        val key = buildCacheKey(year, make, model, engineSize)
        val carFile = File(cacheDir, "${key}_ai_car.jpg")

        if (forceRefresh) {
            carFile.delete()
        } else {
            val cached = decodeFileIfValid(carFile)
            if (cached != null) {
                return@withContext VehiclePhotos(carBitmap = cached, carSourceLabel = "Curated AI Photo ($styleKey)")
            }
        }

        val fetched = httpGetBitmap(imageUrl)
        if (fetched != null) {
            saveBitmapToCache(fetched, carFile)
            VehiclePhotos(carBitmap = fetched, carSourceLabel = "Curated AI Photo ($styleKey)")
        } else {
            // Fallback to cached if available
            val fallback = decodeFileIfValid(carFile)
            VehiclePhotos(carBitmap = fallback, carSourceLabel = if (fallback != null) "Cached AI Photo" else null)
        }
    }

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
                bitmap.compress(Bitmap.CompressFormat.JPEG, 90, out)
            }
        }
    }
}
