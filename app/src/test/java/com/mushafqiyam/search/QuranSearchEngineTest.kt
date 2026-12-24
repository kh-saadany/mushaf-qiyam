package com.mushafqiyam.search

import com.mushafqiyam.MushafPageRepository
import org.junit.Assert.*
import org.junit.Test

class QuranSearchEngineTest {

    @Test
    fun testNormalizeQuery_stripsTashkeelAndUnifiesLetters() {
        assertEquals("الصراط المستقيم", QuranSearchEngine.normalizeQuery("الصِّرَاطَ المُسْتَقِيمَ"))
        assertEquals("الم", QuranSearchEngine.normalizeQuery("الٓمٓ"))
        assertEquals("طه", QuranSearchEngine.normalizeQuery("طٰهٰ"))
        assertEquals("يس", QuranSearchEngine.normalizeQuery("يـٰسٓ"))
        assertEquals("قل هو الله احد", QuranSearchEngine.normalizeQuery("قُلْ هُوَ ٱللَّهُ أَحَدٌ"))
    }

    @Test
    fun testNormalizeImlaiFromUthmani_expandsDaggerAlefsAndDigraphs() {
        // Dagger alef expansion (ٱلصِّرَٰطَ -> الصراط, ٱلْعَٰلَمِينَ -> العالمين)
        val fatihah = "ٱهْدِنَا ٱلصِّرَٰطَ ٱلْمُسْتَقِيمَ"
        val normalizedFatihah = QuranSearchEngine.normalizeImlaiFromUthmani(fatihah)
        assertEquals("اهدنا الصراط المستقيم", normalizedFatihah)

        val alemeen = "ٱلْحَمْدُ لِلَّهِ رَبِّ ٱلْعَٰلَمِينَ"
        val normalizedAlemeen = QuranSearchEngine.normalizeImlaiFromUthmani(alemeen)
        assertEquals("الحمد لله رب العالمين", normalizedAlemeen)

        // وٰ -> ا (الصلاة, الزكاة, الحياة) with ة -> ه normalization
        val salah = "يُقِيمُونَ ٱلصَّلَوٰةَ وَيُؤْتُونَ ٱلزَّكَوٰةَ"
        val normalizedSalah = QuranSearchEngine.normalizeImlaiFromUthmani(salah)
        assertEquals("يقيمون الصلاه ويوتون الزكاه", normalizedSalah)

        // ىٰ -> ي (موسىٰ, هدىٰ)
        val musa = "وَإِذْ ءَاتَيْنَا مُوسَى ٱلْكِتَٰبَ"
        val normalizedMusa = QuranSearchEngine.normalizeImlaiFromUthmani(musa)
        assertEquals("واذ اتينا موسي الكتاب", normalizedMusa)
    }

    @Test
    fun testNormalizeUthmaniClean_preservesStandardUthmaniWords() {
        assertEquals("الرحمن", QuranSearchEngine.normalizeUthmaniClean("الرحمن"))
        assertEquals("ذلك", QuranSearchEngine.normalizeUthmaniClean("ذلك"))
        assertEquals("هذا", QuranSearchEngine.normalizeUthmaniClean("هذا"))
        assertEquals("الم", QuranSearchEngine.normalizeUthmaniClean("الم"))
    }

    @Test
    fun testFindUthmaniHighlightRanges_accuratelyLocatesSpans() {
        val uthmani = "ٱهْدِنَا ٱلصِّرَٰطَ ٱلْمُسْتَقِيمَ"
        val query = "الصراط"
        val ranges = QuranSearchEngine.findUthmaniHighlightRanges(uthmani, query)

        assertEquals(1, ranges.size)
        val range = ranges[0]
        val highlighted = uthmani.substring(range)
        // Should contain ٱلصِّرَٰطَ with all diacritics intact
        assertTrue(highlighted.startsWith("ٱلصِّ"))
        assertTrue(highlighted.endsWith("طَ"))
    }

    @Test
    fun testSearch_indexesAndRetrievesVersesWithDualForm() {
        val testVerses = listOf(
            MushafPageRepository.MushafVerse(
                globalIndex = 0,
                surah = 1,
                ayah = 1,
                page = 1,
                text = "بِسْمِ ٱللَّهِ ٱلرَّحْمَٰنِ ٱلرَّحِيمِ",
                cleanText = "بسم الله الرحمن الرحيم",
                surahName = "الفاتحة"
            ),
            MushafPageRepository.MushafVerse(
                globalIndex = 5,
                surah = 1,
                ayah = 6,
                page = 1,
                text = "ٱهْدِنَا ٱلصِّرَٰطَ ٱلْمُسْتَقِيمَ",
                cleanText = "اهدنا الصرط المستقيم",
                surahName = "الفاتحة"
            ),
            MushafPageRepository.MushafVerse(
                globalIndex = 7,
                surah = 2,
                ayah = 1,
                page = 2,
                text = "الٓمٓ",
                cleanText = "الم",
                surahName = "البقرة"
            ),
            MushafPageRepository.MushafVerse(
                globalIndex = 9,
                surah = 2,
                ayah = 3,
                page = 2,
                text = "ٱلَّذِينَ يُؤْمِنُونَ بِٱلْغَيْبِ وَيُقِيمُونَ ٱلصَّلَوٰةَ",
                cleanText = "الذين يؤمنون بالغيب ويقيمون الصلوة",
                surahName = "البقرة"
            )
        )

        QuranSearchEngine.resetForTesting()
        QuranSearchEngine.ensureIndexed(testVerses)

        // Query 1: "الصراط" (Standard typed Imla'i spelling should match "الصرط" in cleanText via normalizedImlai)
        val res1 = QuranSearchEngine.search("الصراط")
        assertEquals(1, res1.totalMatches)
        assertEquals(6, res1.results[0].entry.ayah)
        assertEquals(0, res1.results[0].matchTier) // Word boundary

        // Query 2: "الصلاة" (Standard typed Imla'i spelling should match "الصلوة")
        val res2 = QuranSearchEngine.search("الصلاة")
        assertEquals(1, res2.totalMatches)
        assertEquals(3, res2.results[0].entry.ayah)

        // Query 3: "الم" (Literal Muqattaat search: Surah 2:1 exact Tier 0 + Surah 1:6 "ٱلْمُسْتَقِيمَ" substring Tier 1)
        val res3 = QuranSearchEngine.search("الم")
        assertEquals(2, res3.totalMatches)
        assertEquals(1, res3.results[0].entry.ayah)
        assertEquals(0, res3.results[0].matchTier)

        // Query 4: "الرحمن" (Standard Uthmani word without dagger alef)
        val res4 = QuranSearchEngine.search("الرحمن")
        assertEquals(1, res4.totalMatches)
        assertEquals(1, res4.results[0].entry.ayah)
    }

    @Test
    fun testSearch_quranAndroidImlaiDatasetFixesUthmaniGapsAndHighlights() {
        val testVerses = listOf(
            MushafPageRepository.MushafVerse(
                globalIndex = 6058,
                surah = 92,
                ayah = 1,
                page = 595,
                text = "بِسْمِ ٱللَّهِ ٱلرَّحْمَٰنِ ٱلرَّحِيمِ وَٱلَّيْلِ إِذَا يَغْشَىٰ",
                cleanText = "بسم الله الرحمن الرحيم واليل اذا يغشي",
                surahName = "الليل"
            ),
            MushafPageRepository.MushafVerse(
                globalIndex = 257,
                surah = 2,
                ayah = 251,
                page = 41,
                text = "فَهَزَمُوهُم بِإِذْنِ ٱللَّهِ وَقَتَلَ دَاوُۥدُ جَالُوتَ",
                cleanText = "فهزموهم باذن الله وقتل داود جالوت",
                surahName = "البقرة"
            ),
            MushafPageRepository.MushafVerse(
                globalIndex = 27,
                surah = 2,
                ayah = 21,
                page = 4,
                text = "يَٰٓأَيُّهَا ٱلنَّاسُ ٱعْبُدُوا۟ رَبَّكُمُ",
                cleanText = "يأيها الناس اعبدوا ربكم",
                surahName = "البقرة"
            ),
            MushafPageRepository.MushafVerse(
                globalIndex = 136,
                surah = 2,
                ayah = 130,
                page = 20,
                text = "وَمَن يَرْغَبُ عَن مِّلَّةِ إِبْرَٰهِۦمَ إِلَّا مَن سَفِهَ نَفْسَهُۥ",
                cleanText = "ومن يرغب عن مله ابرهم الا من سفه نفسه",
                surahName = "البقرة"
            ),
            MushafPageRepository.MushafVerse(
                globalIndex = 25,
                surah = 2,
                ayah = 19,
                page = 4,
                text = "أَوْ كَصَيِّبٍۢ مِّنَ ٱلسَّمَآءِ فِيهِ ظُلُمَٰتٌۭ",
                cleanText = "او كصيب من السماء فيه ظلمت",
                surahName = "البقرة"
            )
        )

        val imlaeiOverrides = mapOf(
            92 * 1000 + 1 to "بسم الله الرحمن الرحيم والليل إذا يغشى",
            2 * 1000 + 251 to "فهزموهم بإذن الله وقتل داوود جالوت",
            2 * 1000 + 21 to "يا أيها الناس اعبدوا ربكم",
            2 * 1000 + 130 to "ومن يرغب عن ملة إبراهيم إلا من سفه نفسه",
            2 * 1000 + 19 to "أو كصيب من السماء فيه ظلمات"
        )

        QuranSearchEngine.resetForTesting()
        QuranSearchEngine.ensureIndexed(testVerses, imlaeiOverrides = imlaeiOverrides)

        // 1. "الليل" (previously failed due to single lam + shadda in Uthmani ٱلَّيْلِ)
        val layl = QuranSearchEngine.search("الليل")
        assertEquals(1, layl.totalMatches)
        assertEquals(92, layl.results[0].entry.surah)
        assertTrue(layl.results[0].highlightRanges.isNotEmpty())
        val laylHighlighted = layl.results[0].entry.uthmaniText.substring(layl.results[0].highlightRanges[0])
        assertEquals("وَٱلَّيْلِ", laylHighlighted)

        // 2. "داوود" (small waw \u06E5)
        val dawud = QuranSearchEngine.search("داوود")
        assertEquals(1, dawud.totalMatches)
        assertEquals(251, dawud.results[0].entry.ayah)
        assertEquals("دَاوُۥدُ", dawud.results[0].entry.uthmaniText.substring(dawud.results[0].highlightRanges[0]))

        // 3. "يا أيها" (1 joined Uthmani token يَٰٓأَيُّهَا vs 2 Imla'i tokens)
        val yaAyyuha = QuranSearchEngine.search("يا أيها")
        assertEquals(1, yaAyyuha.totalMatches)
        assertEquals(21, yaAyyuha.results[0].entry.ayah)
        assertEquals("يَٰٓأَيُّهَا", yaAyyuha.results[0].entry.uthmaniText.substring(yaAyyuha.results[0].highlightRanges[0]))

        // 4. "ابراهيم" (Al-Baqarah small yaa إِبْرَٰهِۦمَ)
        val ibrahim = QuranSearchEngine.search("ابراهيم")
        assertEquals(1, ibrahim.totalMatches)
        assertEquals(130, ibrahim.results[0].entry.ayah)
        assertEquals("إِبْرَٰهِۦمَ", ibrahim.results[0].entry.uthmaniText.substring(ibrahim.results[0].highlightRanges[0]))

        // 5. "السماء" (trailing hamza 'ء' normalization parity)
        val sama = QuranSearchEngine.search("السماء")
        assertEquals(1, sama.totalMatches)
        assertEquals(19, sama.results[0].entry.ayah)

        // 6. Clean snippet strips Basmalah on surah != 1,9 ayah 1
        assertEquals("والليل إذا يغشى", QuranSearchEngine.getCleanSnippetForVerse(92, 1, maxWords = 4))
    }

    @Test
    fun testSearchHistoryManager_capsAtFiveAndDeduplicates() {
        var list = emptyList<String>()
        list = SearchHistoryManager.addQueryToList(list, "ا") // too short -> ignored
        assertEquals(0, list.size)

        list = SearchHistoryManager.addQueryToList(list, "الليل")
        list = SearchHistoryManager.addQueryToList(list, "داوود")
        list = SearchHistoryManager.addQueryToList(list, "الصراط")
        list = SearchHistoryManager.addQueryToList(list, "إبراهيم")
        list = SearchHistoryManager.addQueryToList(list, "يا أيها")
        list = SearchHistoryManager.addQueryToList(list, "السماء")
        assertEquals(5, list.size)
        assertEquals(listOf("السماء", "يا أيها", "إبراهيم", "الصراط", "داوود"), list)

        // Selecting existing item promotes it to top without duplicating
        list = SearchHistoryManager.addQueryToList(list, "الصراط")
        assertEquals(5, list.size)
        assertEquals("الصراط", list[0])

        list = SearchHistoryManager.removeQueryFromList(list, "الصراط")
        assertEquals(4, list.size)
        assertFalse(list.contains("الصراط"))
    }
}
