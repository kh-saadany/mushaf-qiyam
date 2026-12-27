package com.mushafqiyam.asr

import android.app.ActivityManager
import android.content.Context
import android.os.StatFs
import java.util.Locale

enum class UpgradeRecommendation {
    RECOMMENDED,
    COMPATIBLE,
    NOT_RECOMMENDED
}

data class DeviceCapabilityReport(
    val totalRamBytes: Long,
    val isLowRamDevice: Boolean,
    val availableStorageBytes: Long,
    val cpuCores: Int,
    val measuredLiteAvgStepMs: Float?,
    val hasEnoughStorage: Boolean,
    val recommendation: UpgradeRecommendation,
    val titleAr: String,
    val reasonAr: String
) {
    val totalRamGb: Double
        get() = totalRamBytes.toDouble() / (1024.0 * 1024.0 * 1024.0)

    val freeStorageMb: Long
        get() = availableStorageBytes / (1024L * 1024L)
}

/**
 * Evaluates whether a device is suitable for upgrading from `tilawa-v3-lite` (23.7 MB)
 * to `tilawa-v3-full` (65 MB) across Android 7.0–15+ (`minSdk 24`).
 */
object DeviceCapabilityAdvisor {

    const val MIN_FREE_STORAGE_BYTES = 150L * 1024L * 1024L // 150 MB safety buffer for download + atomic swap
    const val LOW_RAM_THRESHOLD_BYTES = 3584L * 1024L * 1024L // 3.5 GB
    const val RECOMMENDED_RAM_THRESHOLD_BYTES = 5632L * 1024L * 1024L // 5.5 GB
    const val SLOW_LITE_STEP_MS = 160f

    fun evaluateCapabilities(
        totalRamBytes: Long,
        isLowRamDevice: Boolean,
        availableStorageBytes: Long,
        cpuCores: Int,
        measuredLiteAvgStepMs: Float?
    ): DeviceCapabilityReport {
        val hasEnoughStorage = availableStorageBytes >= MIN_FREE_STORAGE_BYTES
        val ramGbText = String.format(Locale.US, "%.1f", totalRamBytes.toDouble() / (1024.0 * 1024.0 * 1024.0))
        val freeMb = availableStorageBytes / (1024L * 1024L)

        val (recommendation, titleAr, reasonAr) = when {
            isLowRamDevice || totalRamBytes < LOW_RAM_THRESHOLD_BYTES -> Triple(
                UpgradeRecommendation.NOT_RECOMMENDED,
                "غير موصى به",
                "الذاكرة المتاحة (${ramGbText} GB) محدودة وقد يؤدي النموذج الأقوى لاستهلاك مرتفع أو إبطاء. يُفضّل البقاء على النموذج الخفيف."
            )
            measuredLiteAvgStepMs != null && measuredLiteAvgStepMs > SLOW_LITE_STEP_MS -> Triple(
                UpgradeRecommendation.NOT_RECOMMENDED,
                "غير موصى به",
                "متوسط زمن معالجة النموذج الخفيف على جهازك (${measuredLiteAvgStepMs.toInt()} مللي ثانية) مرتفع، وقد يتجاوز النموذج الأقوى زمن التلاوة الفعلي."
            )
            totalRamBytes < RECOMMENDED_RAM_THRESHOLD_BYTES -> Triple(
                UpgradeRecommendation.COMPATIBLE,
                "مقبول للتجربة",
                "مواصفات جهازك (${ramGbText} GB ذاكرة، $cpuCores أنوية) تسمح بتجربة النموذج الأقوى مع إمكانية الرجوع الفوري للخفيف."
            )
            else -> Triple(
                UpgradeRecommendation.RECOMMENDED,
                "موصى به",
                "مواصفات جهازك (${ramGbText} GB ذاكرة، $cpuCores أنوية) مناسبة لتشغيل النموذج الأقوى بسلاسة."
            )
        }

        val finalReason = if (!hasEnoughStorage) {
            "$reasonAr المساحة الفارغة الحالية (${freeMb} MB) أقل من المطلوب (150 MB على الأقل للتحميل الآمن)."
        } else {
            reasonAr
        }

        return DeviceCapabilityReport(
            totalRamBytes = totalRamBytes,
            isLowRamDevice = isLowRamDevice,
            availableStorageBytes = availableStorageBytes,
            cpuCores = cpuCores.coerceAtLeast(1),
            measuredLiteAvgStepMs = measuredLiteAvgStepMs,
            hasEnoughStorage = hasEnoughStorage,
            recommendation = recommendation,
            titleAr = titleAr,
            reasonAr = finalReason
        )
    }

    fun assess(context: Context): DeviceCapabilityReport {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        val memInfo = ActivityManager.MemoryInfo()
        val (totalRam, isLowRam) = if (am != null) {
            am.getMemoryInfo(memInfo)
            Pair(memInfo.totalMem, am.isLowRamDevice)
        } else {
            Pair(0L, false)
        }

        val freeBytes = try {
            val stat = StatFs(context.filesDir.absolutePath)
            stat.availableBytes
        } catch (_: Throwable) {
            0L
        }

        val cores = try {
            Runtime.getRuntime().availableProcessors()
        } catch (_: Throwable) {
            1
        }

        val measuredLiteMs = TilawaModelManager.getLastMeasuredLiteStepMs(context)
        return evaluateCapabilities(
            totalRamBytes = totalRam,
            isLowRamDevice = isLowRam,
            availableStorageBytes = freeBytes,
            cpuCores = cores,
            measuredLiteAvgStepMs = measuredLiteMs
        )
    }
}
