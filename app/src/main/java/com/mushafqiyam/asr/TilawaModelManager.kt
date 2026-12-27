package com.mushafqiyam.asr

import android.content.Context
import com.mushafqiyam.AppLogger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.Locale

enum class TilawaModelTier(
    val storageValue: String,
    val fileName: String,
    val displayNameAr: String,
    val approxSizeLabel: String
) {
    LITE("lite", "tilawa-v3-lite-c16-l256-int8-1.onnx", "النموذج الخفيف", "23.7 MB"),
    FULL("full", "tilawa-v3-full-c16-l256-int8-1.onnx", "النموذج الأقوى", "65 MB");

    companion object {
        fun fromStorage(value: String?): TilawaModelTier {
            return entries.firstOrNull { it.storageValue == value } ?: LITE
        }
    }
}

/**
 * Manages optional on-device installation, SHA-256 verification, selection preference,
 * and removal of `tilawa-v3-full` while keeping `tilawa-v3-lite` as the guaranteed offline fallback.
 */
object TilawaModelManager {

    private const val TAG = "TilawaModelManager"
    private const val PREFS_NAME = "mushaf_prefs"
    private const val KEY_SELECTED_TIER = "tilawa_v3_selected_tier"
    private const val KEY_LITE_AVG_STEP_MS = "tilawa_v3_lite_avg_step_ms"

    const val MODEL_DIR_NAME = "tilawa_v3_model"
    const val FULL_MODEL_URL =
        "https://github.com/yazinsai/tilawa/releases/download/models-v3/tilawa-v3-full-c16-l256-int8-1.onnx"
    const val FULL_MODEL_EXPECTED_BYTES = 68114094L
    const val FULL_MODEL_SHA256 =
        "411d8e8b2767953c456bb0fe1daa937b7de8631f8e88e8fbed647c3b09c4f6b0"
    const val MIN_FULL_MODEL_BYTES = 60L * 1024L * 1024L

    fun getSelectedTier(context: Context): TilawaModelTier {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return TilawaModelTier.fromStorage(prefs.getString(KEY_SELECTED_TIER, TilawaModelTier.LITE.storageValue))
    }

    fun setSelectedTier(context: Context, tier: TilawaModelTier) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit().putString(KEY_SELECTED_TIER, tier.storageValue).apply()
    }

    fun getLastMeasuredLiteStepMs(context: Context): Float? {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val v = prefs.getFloat(KEY_LITE_AVG_STEP_MS, -1f)
        return if (v > 0f) v else null
    }

    fun saveMeasuredLiteStepMs(context: Context, avgStepMs: Float) {
        if (avgStepMs <= 0f || avgStepMs.isNaN() || avgStepMs.isInfinite()) return
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit().putFloat(KEY_LITE_AVG_STEP_MS, avgStepMs).apply()
    }

    fun getModelFile(context: Context, tier: TilawaModelTier): File {
        return File(File(context.filesDir, MODEL_DIR_NAME), tier.fileName)
    }

    fun isFullModelDownloaded(context: Context): Boolean {
        val file = getModelFile(context, TilawaModelTier.FULL)
        return file.exists() && file.length() >= MIN_FULL_MODEL_BYTES
    }

    fun getEffectiveTier(context: Context): TilawaModelTier {
        return if (getSelectedTier(context) == TilawaModelTier.FULL && isFullModelDownloaded(context)) {
            TilawaModelTier.FULL
        } else {
            TilawaModelTier.LITE
        }
    }

    fun deleteFullModel(context: Context): Boolean {
        return try {
            val dir = File(context.filesDir, MODEL_DIR_NAME)
            val fullFile = File(dir, TilawaModelTier.FULL.fileName)
            val tmpFile = File(dir, "${TilawaModelTier.FULL.fileName}.tmp")
            if (tmpFile.exists()) tmpFile.delete()
            val deleted = if (fullFile.exists()) fullFile.delete() else true
            if (getSelectedTier(context) == TilawaModelTier.FULL) {
                setSelectedTier(context, TilawaModelTier.LITE)
            }
            AppLogger.i(TAG, "Deleted FULL model (success=$deleted)")
            deleted
        } catch (t: Throwable) {
            AppLogger.e(TAG, "Failed to delete FULL model: ${t.message}", t)
            false
        }
    }

    fun verifyFileSha256(file: File, expectedSha256: String): Boolean {
        if (!file.exists() || !file.isFile) return false
        return try {
            val digest = MessageDigest.getInstance("SHA-256")
            val buffer = ByteArray(64 * 1024)
            FileInputStream(file).use { fis ->
                while (true) {
                    val read = fis.read(buffer)
                    if (read <= 0) break
                    digest.update(buffer, 0, read)
                }
            }
            val actualHex = digest.digest().joinToString("") { b ->
                String.format(Locale.US, "%02x", b)
            }
            actualHex.equals(expectedSha256.trim(), ignoreCase = true)
        } catch (_: Throwable) {
            false
        }
    }

    suspend fun downloadFullModel(
        context: Context,
        isCancelled: () -> Boolean,
        onProgress: (downloadedBytes: Long, totalBytes: Long) -> Unit
    ): Result<File> = withContext(Dispatchers.IO) {
        val dir = File(context.filesDir, MODEL_DIR_NAME).apply { mkdirs() }
        val finalFile = File(dir, TilawaModelTier.FULL.fileName)
        val tmpFile = File(dir, "${TilawaModelTier.FULL.fileName}.tmp")
        var connection: HttpURLConnection? = null

        try {
            if (tmpFile.exists()) tmpFile.delete()
            val url = URL(FULL_MODEL_URL)
            connection = (url.openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = true
                connectTimeout = 20_000
                readTimeout = 30_000
                setRequestProperty("User-Agent", "MushafQiyam")
            }

            val code = connection.responseCode
            if (code !in 200..299) {
                return@withContext Result.failure(IllegalStateException("فشل الاتصال بالخادم (HTTP $code)"))
            }

            val contentLength = connection.contentLengthLong
            val expectedTotal = if (contentLength > 0L) contentLength else FULL_MODEL_EXPECTED_BYTES
            val digest = MessageDigest.getInstance("SHA-256")
            val buffer = ByteArray(64 * 1024)
            var downloaded = 0L
            var lastReported = 0L

            connection.inputStream.use { input ->
                FileOutputStream(tmpFile).use { output ->
                    while (true) {
                        if (isCancelled()) {
                            tmpFile.delete()
                            return@withContext Result.failure(IllegalStateException("تم إلغاء التحميل"))
                        }
                        val read = input.read(buffer)
                        if (read <= 0) break
                        output.write(buffer, 0, read)
                        digest.update(buffer, 0, read)
                        downloaded += read
                        if (downloaded - lastReported >= 128 * 1024 || downloaded >= expectedTotal) {
                            lastReported = downloaded
                            onProgress(downloaded, expectedTotal)
                        }
                    }
                    output.fd.sync()
                }
            }

            if (isCancelled()) {
                tmpFile.delete()
                return@withContext Result.failure(IllegalStateException("تم إلغاء التحميل"))
            }

            if (downloaded != FULL_MODEL_EXPECTED_BYTES) {
                tmpFile.delete()
                return@withContext Result.failure(
                    IllegalStateException("حجم الملف غير مطابق ($downloaded / $FULL_MODEL_EXPECTED_BYTES)")
                )
            }

            val actualSha = digest.digest().joinToString("") { b ->
                String.format(Locale.US, "%02x", b)
            }
            if (!actualSha.equals(FULL_MODEL_SHA256, ignoreCase = true)) {
                tmpFile.delete()
                return@withContext Result.failure(IllegalStateException("فشل التحقق من سلامة الملف (SHA-256)"))
            }

            if (finalFile.exists()) finalFile.delete()
            if (!tmpFile.renameTo(finalFile) || !finalFile.exists()) {
                tmpFile.delete()
                return@withContext Result.failure(IllegalStateException("تعذر حفظ ملف النموذج على الجهاز"))
            }

            AppLogger.i(TAG, "Downloaded and verified FULL model: ${finalFile.length()} bytes")
            onProgress(downloaded, downloaded)
            Result.success(finalFile)
        } catch (t: Throwable) {
            if (tmpFile.exists()) tmpFile.delete()
            AppLogger.e(TAG, "FULL model download failed: ${t.message}", t)
            Result.failure(t)
        } finally {
            try {
                connection?.disconnect()
            } catch (_: Throwable) {}
        }
    }
}
