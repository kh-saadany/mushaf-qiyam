package com.mushafqiyam.asr

import com.mushafqiyam.MushafPageRepository
import com.mushafqiyam.PrayerPhase
import com.mushafqiyam.PrayerSessionConfig
import com.mushafqiyam.PrayerSessionManager
import com.mushafqiyam.RakahPlan
import com.mushafqiyam.RakahPlanType
import com.mushafqiyam.search.QuranSearchEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TilawaV3PhonemeProjectorTest {

    @Test
    fun testAlFatihahRefV3Projection() {
        assertEquals(
            "بسم الله رحمان رحيم",
            TilawaV3PhonemeProjector.project("بiسمi|لAهi|رaحمAنi|رaحIم")
        )
        assertEquals(
            "الحمد لله رب لعالمين",
            TilawaV3PhonemeProjector.project("ءaلحaمدu|لiلAهi|رaبi|لعAلaمIن")
        )
        assertEquals(
            "ارحمان رحيم",
            TilawaV3PhonemeProjector.project("ءaرaحمAنi|رaحIم")
        )
        assertEquals(
            "مالك يوم دين",
            TilawaV3PhonemeProjector.project("مAلiكi|يaومi|دIن")
        )
        assertEquals(
            "اياك نعبد واياك نستعين",
            TilawaV3PhonemeProjector.project("ءiيAكa|نaعبuدu|وaءiيAكa|نaستaعIن")
        )
        assertEquals(
            "اهدن صراط لمستقيم",
            TilawaV3PhonemeProjector.project("ءiهدiنa|صiرAطa|لمuستaقIم")
        )
        assertEquals(
            "صراط لذين انعمت عليهم غير لمغضوب عليهم ول ضالين",
            TilawaV3PhonemeProjector.project("صiرAطa|لaذIنa|ءaنعaمتa|عaلaيهiم|غaيرi|لمaغضUبi|عaلaيهiم|وaلa|ضAلIن")
        )
    }

    @Test
    fun testDivineNameVsIlahAndForeignAndTajweed() {
        // Divine names vs "إله"
        assertEquals("لله", TilawaV3PhonemeProjector.project("لiلAهi"))
        assertEquals("الله", TilawaV3PhonemeProjector.project("ءaلAهu"))
        assertEquals("الله", TilawaV3PhonemeProjector.project("لAهi"))
        assertEquals("بالله", TilawaV3PhonemeProjector.project("بiلAهi"))
        assertEquals("والله", TilawaV3PhonemeProjector.project("وaلAهi"))
        assertEquals("الاه", TilawaV3PhonemeProjector.project("ءiلAهa"))

        // Foreign (~) stripping, noon mukhfah (ں -> ن), vowelless Idgham, and preserving voweled noon
        assertEquals("من بعد", TilawaV3PhonemeProjector.project("~|مiن|بaعد~"))
        assertEquals("انتم", TilawaV3PhonemeProjector.project("ءaںتuم"))
        assertEquals("نبصر", TilawaV3PhonemeProjector.project("نaبصiر"))
        assertEquals("م ربهم", TilawaV3PhonemeProjector.project("مiن|رaبiهiم"))
        assertEquals("رحمان رحيم", TilawaV3PhonemeProjector.project("رaحمAنi|رaحIم"))
        assertEquals("", TilawaV3PhonemeProjector.project("~~~|~~"))

        // Takbeer / Tasmee / Tasleem projections
        assertEquals("الله اكبر", TilawaV3PhonemeProjector.project("ءaلAهu|ءaكبaر"))
        assertEquals("سمع الله لمن حمده", TilawaV3PhonemeProjector.project("سaمiعa|لAهu|لiمaن|حaمiدaه"))
        assertEquals("سلام عليكم ورحمت الله", TilawaV3PhonemeProjector.project("سaلAمu|عaلaيكuم|وaرaحمaتu|لAه"))
    }

    @Test
    fun testCompactTokensLengthAndBounds() {
        assertEquals(TilawaV3PhonemeProjector.VOCAB_SIZE - 1, TilawaV3PhonemeProjector.COMPACT_TOKENS.length)
        assertEquals(null, TilawaV3PhonemeProjector.tokenChar(0))
        assertEquals('|', TilawaV3PhonemeProjector.tokenChar(1))
        assertEquals('~', TilawaV3PhonemeProjector.tokenChar(37))
        assertEquals(null, TilawaV3PhonemeProjector.tokenChar(38))
    }

    private fun enterFatihahStandby(): PrayerSessionManager {
        val pm = PrayerSessionManager()
        pm.startPrayerSession(
            PrayerSessionConfig(
                totalRakahs = 2,
                isQiyamMode = false,
                plans = listOf(
                    RakahPlan(RakahPlanType.CONTINUE_PREVIOUS),
                    RakahPlan(RakahPlanType.CONTINUE_PREVIOUS)
                )
            ),
            savedBookmark = Triple(2, 2, 1)
        )
        pm.onVerseTracked(surah = 2, ayah = 1, page = 2, progress = 1.0f)
        pm.onTakbeerOrTasmee { _, _, _ -> }
        assertEquals(PrayerPhase.FATIHAH_STANDBY, pm.currentPhase)
        return pm
    }

    @Test
    fun testPrayerSessionManagerStandbyWakeupOnProjectedFatihah() {
        val cases = listOf(
            "بiسمi|لAهi|رaحمAنi|رaحIم" to 1,
            "ءaلحaمدu|لiلAهi|رaبi|لعAلaمIن" to 2,
            "ءaرaحمAنi|رaحIم" to 3,
            "مAلiكi|يaومi|دIن" to 4,
            "ءiيAكa|نaعبuدu|وaءiيAكa|نaستaعIن" to 5,
            "ءiهدiنa|صiرAطa|لمuستaقIم" to 6,
            "صiرAطa|لaذIنa|ءaنعaمتa|عaلaيهiم" to 7
        )
        for ((rawAtomic, expectedAyah) in cases) {
            val projected = TilawaV3PhonemeProjector.project(rawAtomic)
            val pm = enterFatihahStandby()
            val detected = pm.checkStandbyWakeup(projected)
            assertEquals("Failed wakeup for raw='$rawAtomic' projected='$projected'", expectedAyah, detected)
        }
    }

    @Test
    fun testQuranSearchEngineMatchesProjectedVoiceQueries() {
        val verses = listOf(
            MushafPageRepository.MushafVerse(
                globalIndex = 1, surah = 1, ayah = 2, page = 1,
                text = "ٱلْحَمْدُ لِلَّهِ رَبِّ ٱلْعَٰلَمِينَ",
                cleanText = "الحمد لله رب العلمين",
                surahName = "الفاتحة"
            ),
            MushafPageRepository.MushafVerse(
                globalIndex = 3, surah = 1, ayah = 4, page = 1,
                text = "مَٰلِكِ يَوْمِ ٱلدِّينِ",
                cleanText = "ملك يوم الدين",
                surahName = "الفاتحة"
            ),
            MushafPageRepository.MushafVerse(
                globalIndex = 6221, surah = 112, ayah = 1, page = 604,
                text = "قُلْ هُوَ ٱللَّهُ أَحَدٌ",
                cleanText = "قل هو الله احد",
                surahName = "الإخلاص"
            )
        )
        QuranSearchEngine.resetForTesting()
        QuranSearchEngine.ensureIndexed(
            verses = verses,
            imlaeiOverrides = mapOf(
                1002 to "الحمد لله رب العالمين",
                1004 to "مالك يوم الدين",
                112001 to "قل هو الله أحد"
            )
        )

        val q1 = TilawaV3PhonemeProjector.project("قuل|هuوa|ءaلAهu|ءaحaد")
        val r1 = QuranSearchEngine.search(q1)
        assertTrue("Expected match for '$q1'", r1.results.isNotEmpty())
        assertEquals(112, r1.results.first().entry.surah)

        val q2 = TilawaV3PhonemeProjector.project("مAلiكi|يaومi")
        val r2 = QuranSearchEngine.search(q2)
        assertTrue("Expected match for '$q2'", r2.results.isNotEmpty())
        assertEquals(1, r2.results.first().entry.surah)
        assertEquals(4, r2.results.first().entry.ayah)

        val q3 = TilawaV3PhonemeProjector.project("ءaلحaمدu|لiلAهi|رaبi")
        val r3 = QuranSearchEngine.search(q3)
        assertNotNull(r3.results.firstOrNull())
        assertFalse(r3.results.isEmpty())
        assertEquals(1, r3.results.first().entry.surah)
        assertEquals(2, r3.results.first().entry.ayah)
    }
}
