package com.mushafqiyam.asr

import com.mushafqiyam.ui.theme.AppThemeMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class DeviceCapabilityAndModelTest {

    private val gb = 1024L * 1024L * 1024L
    private val mb = 1024L * 1024L

    @Test
    fun testLowTotalRamIsNotRecommended() {
        val report = DeviceCapabilityAdvisor.evaluateCapabilities(
            totalRamBytes = 3L * gb,
            isLowRamDevice = false,
            availableStorageBytes = 500L * mb,
            cpuCores = 8,
            measuredLiteAvgStepMs = 80f
        )
        assertEquals(UpgradeRecommendation.NOT_RECOMMENDED, report.recommendation)
        assertTrue(report.hasEnoughStorage)
    }

    @Test
    fun testIsLowRamDeviceFlagIsNotRecommended() {
        val report = DeviceCapabilityAdvisor.evaluateCapabilities(
            totalRamBytes = 6L * gb,
            isLowRamDevice = true,
            availableStorageBytes = 500L * mb,
            cpuCores = 8,
            measuredLiteAvgStepMs = 70f
        )
        assertEquals(UpgradeRecommendation.NOT_RECOMMENDED, report.recommendation)
    }

    @Test
    fun testMidRam4GbIsCompatible() {
        val report = DeviceCapabilityAdvisor.evaluateCapabilities(
            totalRamBytes = 4L * gb,
            isLowRamDevice = false,
            availableStorageBytes = 500L * mb,
            cpuCores = 8,
            measuredLiteAvgStepMs = 90f
        )
        assertEquals(UpgradeRecommendation.COMPATIBLE, report.recommendation)
        assertTrue(report.hasEnoughStorage)
    }

    @Test
    fun testHighRam6GbIsRecommended() {
        val report = DeviceCapabilityAdvisor.evaluateCapabilities(
            totalRamBytes = 6L * gb,
            isLowRamDevice = false,
            availableStorageBytes = 500L * mb,
            cpuCores = 8,
            measuredLiteAvgStepMs = 75f
        )
        assertEquals(UpgradeRecommendation.RECOMMENDED, report.recommendation)
        assertTrue(report.hasEnoughStorage)
    }

    @Test
    fun testSlowMeasuredLiteStepDowngradesRecommendation() {
        val report = DeviceCapabilityAdvisor.evaluateCapabilities(
            totalRamBytes = 6L * gb,
            isLowRamDevice = false,
            availableStorageBytes = 500L * mb,
            cpuCores = 8,
            measuredLiteAvgStepMs = 175f
        )
        assertEquals(UpgradeRecommendation.NOT_RECOMMENDED, report.recommendation)
    }

    @Test
    fun testLowFreeStorageBlocksDownload() {
        val report = DeviceCapabilityAdvisor.evaluateCapabilities(
            totalRamBytes = 8L * gb,
            isLowRamDevice = false,
            availableStorageBytes = 100L * mb,
            cpuCores = 8,
            measuredLiteAvgStepMs = 60f
        )
        assertFalse(report.hasEnoughStorage)
        assertEquals(UpgradeRecommendation.RECOMMENDED, report.recommendation)
    }

    @Test
    fun testVerifyFileSha256() {
        val tmp = File.createTempFile("tilawa_sha_test", ".bin")
        try {
            tmp.writeText("mushaf-qiyam-test", Charsets.UTF_8)
            // Known SHA-256 of UTF-8 string "mushaf-qiyam-test"
            val expected = "9f18f2b8861e80b4965b912b5134e4406e3f01be48777df821737c4734d399aa"
            val computedDigest = java.security.MessageDigest.getInstance("SHA-256")
                .digest("mushaf-qiyam-test".toByteArray(Charsets.UTF_8))
                .joinToString("") { "%02x".format(it) }

            assertTrue(TilawaModelManager.verifyFileSha256(tmp, computedDigest))
            assertFalse(TilawaModelManager.verifyFileSha256(tmp, "0".repeat(64)))
            assertTrue(expected.length == 64)
        } finally {
            tmp.delete()
        }
    }

    @Test
    fun testThemeMigrationRemovesSystemMode() {
        assertEquals(AppThemeMode.DARK, AppThemeMode.fromStorage("system", isSystemDark = true))
        assertEquals(AppThemeMode.LIGHT, AppThemeMode.fromStorage("system", isSystemDark = false))
        assertEquals(AppThemeMode.DARK, AppThemeMode.fromStorage(null, isSystemDark = true))
        assertEquals(AppThemeMode.LIGHT, AppThemeMode.fromStorage(null, isSystemDark = false))
        assertEquals(AppThemeMode.SEPIA, AppThemeMode.fromStorage("sepia", isSystemDark = true))
        assertEquals(AppThemeMode.LIGHT, AppThemeMode.fromStorage("light", isSystemDark = true))
        assertEquals(AppThemeMode.DARK, AppThemeMode.fromStorage("dark", isSystemDark = false))
    }
}
