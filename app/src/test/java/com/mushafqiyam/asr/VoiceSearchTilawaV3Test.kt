package com.mushafqiyam.asr

import com.mushafqiyam.MushafPageRepository
import com.mushafqiyam.QuranVocabularyFilter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class VoiceSearchTilawaV3Test {

    private val testVerses = listOf(
        MushafPageRepository.MushafVerse(
            page = 446, surah = 37, surahName = "الصافات", ayah = 1,
            text = "بِسْمِ ٱللَّهِ ٱلرَّحْمَٰنِ ٱلرَّحِيمِ وَٱلصَّٰٓفَّٰتِ صَفًّۭا",
            cleanText = "بسم الله الرحمن الرحيم والصفت صفا",
            globalIndex = 0
        ),
        MushafPageRepository.MushafVerse(
            page = 585, surah = 80, surahName = "عبس", ayah = 33,
            text = "فَإِذَا جَآءَتِ ٱلصَّآخَّةُ",
            cleanText = "فاذا جاءت الصاخه",
            globalIndex = 1
        ),
        MushafPageRepository.MushafVerse(
            page = 600, surah = 101, surahName = "القارعة", ayah = 1,
            text = "بِسْمِ ٱللَّهِ ٱلرَّحْمَٰنِ ٱلرَّحِيمِ ٱلْقَارِعَةُ",
            cleanText = "بسم الله الرحمن الرحيم القارعه",
            globalIndex = 2
        ),
        MushafPageRepository.MushafVerse(
            page = 600, surah = 101, surahName = "القارعة", ayah = 2,
            text = "مَا ٱلْقَارِعَةُ",
            cleanText = "ما القارعه",
            globalIndex = 3
        ),
        MushafPageRepository.MushafVerse(
            page = 600, surah = 101, surahName = "القارعة", ayah = 3,
            text = "وَمَآ أَدْرَىٰكَ مَا ٱلْقَارِعَةُ",
            cleanText = "وما ادريك ما القارعه",
            globalIndex = 4
        ),
        MushafPageRepository.MushafVerse(
            page = 601, surah = 103, surahName = "العصر", ayah = 2,
            text = "إِنَّ ٱلْإِنسَٰنَ لَفِى خُسْرٍ",
            cleanText = "ان الانسن لفي خسر",
            globalIndex = 5
        )
    )

    @Suppress("UNCHECKED_CAST")
    @Before
    fun seedRepositoryAndFilter() {
        val allVersesField = MushafPageRepository::class.java.getDeclaredField("allVersesList")
        allVersesField.isAccessible = true
        val list = allVersesField.get(MushafPageRepository) as ArrayList<MushafPageRepository.MushafVerse>
        list.clear()
        list.addAll(testVerses)

        val loadedField = QuranVocabularyFilter::class.java.getDeclaredField("isFullMushafLoaded")
        loadedField.isAccessible = true
        loadedField.setBoolean(QuranVocabularyFilter, false)
        QuranVocabularyFilter.initializeFullMushaf(testVerses)
    }

    @Test
    fun testQueryVariantsCoverTaaMarboutaWaqfAndShamsi() {
        val v1 = QuranVocabularyFilter.buildVoiceSearchQueryVariants("اصاخت")
        assertTrue(v1.contains("اصاخت"))
        assertTrue(v1.contains("اصاخه"))
        assertTrue(v1.contains("صاخت"))
        assertTrue(v1.contains("صاخه"))

        val v2 = QuranVocabularyFilter.buildVoiceSearchQueryVariants("اصاخاه")
        assertTrue(v2.contains("اصاخه"))
        assertTrue(v2.contains("صاخه"))

        val v3 = QuranVocabularyFilter.buildVoiceSearchQueryVariants("القارعت")
        assertTrue(v3.contains("القارعه"))
    }

    @Test
    fun testFieldLogSingleWordAndConnectedVoiceSearchQueries() {
        val rSakhahWasl = QuranVocabularyFilter.searchAllMatchingVerses("اصاخت")
        assertTrue("Expected match for 'اصاخت'", rSakhahWasl.results.isNotEmpty())
        assertEquals(80, rSakhahWasl.results.first().verse.surah)
        assertEquals(33, rSakhahWasl.results.first().verse.ayah)

        val rSakhahWaqf = QuranVocabularyFilter.searchAllMatchingVerses("اصاخاه")
        assertTrue("Expected match for 'اصاخاه'", rSakhahWaqf.results.isNotEmpty())
        assertEquals(80, rSakhahWaqf.results.first().verse.surah)
        assertEquals(33, rSakhahWaqf.results.first().verse.ayah)

        val rSaffat = QuranVocabularyFilter.searchAllMatchingVerses("اصافت")
        assertTrue("Expected match for 'اصافت'", rSaffat.results.isNotEmpty())
        assertEquals(37, rSaffat.results.first().verse.surah)
        assertEquals(1, rSaffat.results.first().verse.ayah)

        val rQariah = QuranVocabularyFilter.searchAllMatchingVerses("القارعت")
        assertTrue("Expected 3 matches for 'القارعت', got ${rQariah.results.size}", rQariah.results.size >= 3)
        assertTrue(rQariah.results.all { it.verse.surah == 101 })

        val rAsr = QuranVocabularyFilter.searchAllMatchingVerses("ان لانسان لفي خسر")
        assertTrue("Expected match for 'ان لانسان لفي خسر'", rAsr.results.isNotEmpty())
        assertEquals(103, rAsr.results.first().verse.surah)
        assertEquals(2, rAsr.results.first().verse.ayah)
    }
}
