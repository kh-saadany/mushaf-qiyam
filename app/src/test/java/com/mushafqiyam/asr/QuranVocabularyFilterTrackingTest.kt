package com.mushafqiyam.asr

import com.mushafqiyam.MushafPageRepository
import com.mushafqiyam.QuranVocabularyFilter
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class QuranVocabularyFilterTrackingTest {

    // Global indices 0..6 = Al-Fatihah (1:1..1:7), 7..17 = An-Nazi'at (79:34..79:44)
    private val testVerses = listOf(
        MushafPageRepository.MushafVerse(
            page = 1, surah = 1, surahName = "الفاتحة", ayah = 1,
            text = "بِسْمِ ٱللَّهِ ٱلرَّحْمَٰنِ ٱلرَّحِيمِ",
            cleanText = "بسم الله الرحمن الرحيم", globalIndex = 0
        ),
        MushafPageRepository.MushafVerse(
            page = 1, surah = 1, surahName = "الفاتحة", ayah = 2,
            text = "ٱلْحَمْدُ لِلَّهِ رَبِّ ٱلْعَٰلَمِينَ",
            cleanText = "الحمد لله رب العلمين", globalIndex = 1
        ),
        MushafPageRepository.MushafVerse(
            page = 1, surah = 1, surahName = "الفاتحة", ayah = 3,
            text = "ٱلرَّحْمَٰنِ ٱلرَّحِيمِ",
            cleanText = "الرحمن الرحيم", globalIndex = 2
        ),
        MushafPageRepository.MushafVerse(
            page = 1, surah = 1, surahName = "الفاتحة", ayah = 4,
            text = "مَٰلِكِ يَوْمِ ٱلدِّينِ",
            cleanText = "ملك يوم الدين", globalIndex = 3
        ),
        MushafPageRepository.MushafVerse(
            page = 1, surah = 1, surahName = "الفاتحة", ayah = 5,
            text = "إِيَّاكَ نَعْبُدُ وَإِيَّاكَ نَسْتَعِينُ",
            cleanText = "اياك نعبد واياك نستعين", globalIndex = 4
        ),
        MushafPageRepository.MushafVerse(
            page = 1, surah = 1, surahName = "الفاتحة", ayah = 6,
            text = "ٱهْدِنَا ٱلصِّرَٰطَ ٱلْمُسْتَقِيمَ",
            cleanText = "اهدنا الصرط المستقيم", globalIndex = 5
        ),
        MushafPageRepository.MushafVerse(
            page = 1, surah = 1, surahName = "الفاتحة", ayah = 7,
            text = "صِرَٰطَ ٱلَّذِينَ أَنْعَمْتَ عَلَيْهِمْ غَيْرِ ٱلْمَغْضُوبِ عَلَيْهِمْ وَلَا ٱلضَّآلِّينَ",
            cleanText = "صرط الذين انعمت عليهم غير المغضوب عليهم ولا الضالين", globalIndex = 6
        ),
        // An-Nazi'at 79:34..44
        MushafPageRepository.MushafVerse(
            page = 584, surah = 79, surahName = "النازعات", ayah = 34,
            text = "فَإِذَا جَآءَتِ ٱلطَّآمَّةُ ٱلْكُبْرَىٰ",
            cleanText = "فاذا جاءت الطامه الكبرى", globalIndex = 7
        ),
        MushafPageRepository.MushafVerse(
            page = 584, surah = 79, surahName = "النازعات", ayah = 35,
            text = "يَوْمَ يَتَذَكَّرُ ٱلْإِنسَٰنُ مَا سَعَىٰ",
            cleanText = "يوم يتذكر الانسن ما سعى", globalIndex = 8
        ),
        MushafPageRepository.MushafVerse(
            page = 584, surah = 79, surahName = "النازعات", ayah = 36,
            text = "وَبُرِّزَتِ ٱلْجَحِيمُ لِمَن يَرَىٰ",
            cleanText = "وبرزت الجحيم لمن يرى", globalIndex = 9
        ),
        MushafPageRepository.MushafVerse(
            page = 584, surah = 79, surahName = "النازعات", ayah = 37,
            text = "فَأَمَّا مَن طَغَىٰ",
            cleanText = "فاما من طغى", globalIndex = 10
        ),
        MushafPageRepository.MushafVerse(
            page = 584, surah = 79, surahName = "النازعات", ayah = 38,
            text = "وَءَاثَرَ ٱلْحَيَوٰةَ ٱلدُّنْيَا",
            cleanText = "وءاثر الحيوة الدنيا", globalIndex = 11
        ),
        MushafPageRepository.MushafVerse(
            page = 584, surah = 79, surahName = "النازعات", ayah = 39,
            text = "فَإِنَّ ٱلْجَحِيمَ هِىَ ٱلْمَأْوَىٰ",
            cleanText = "فان الجحيم هي الماوى", globalIndex = 12
        ),
        MushafPageRepository.MushafVerse(
            page = 584, surah = 79, surahName = "النازعات", ayah = 40,
            text = "وَأَمَّا مَنْ خَافَ مَقَامَ رَبِّهِۦ وَنَهَى ٱلنَّفْسَ عَنِ ٱلْهَوَىٰ",
            cleanText = "واما من خاف مقام ربه ونهى النفس عن الهوى", globalIndex = 13
        ),
        MushafPageRepository.MushafVerse(
            page = 584, surah = 79, surahName = "النازعات", ayah = 41,
            text = "فَإِنَّ ٱلْجَنَّةَ هِىَ ٱلْمَأْوَىٰ",
            cleanText = "فان الجنه هي الماوى", globalIndex = 14
        ),
        MushafPageRepository.MushafVerse(
            page = 584, surah = 79, surahName = "النازعات", ayah = 42,
            text = "يَسْـَٔلُونَكَ عَنِ ٱلسَّاعَةِ أَيَّانَ مُرْسَىٰهَا",
            cleanText = "يسلونك عن الساعه ايان مرساها", globalIndex = 15
        ),
        MushafPageRepository.MushafVerse(
            page = 584, surah = 79, surahName = "النازعات", ayah = 43,
            text = "فِيمَ أَنتَ مِن ذِكْرَىٰهَا",
            cleanText = "فيم انت من ذكراها", globalIndex = 16
        ),
        MushafPageRepository.MushafVerse(
            page = 584, surah = 79, surahName = "النازعات", ayah = 44,
            text = "إِلَىٰ رَبِّكَ مُنتَهَىٰهَآ",
            cleanText = "الى ربك منتهاها", globalIndex = 17
        )
    )

    @Suppress("UNCHECKED_CAST")
    @Before
    fun seed() {
        val allVersesField = MushafPageRepository::class.java.getDeclaredField("allVersesList")
        allVersesField.isAccessible = true
        val list = allVersesField.get(MushafPageRepository) as ArrayList<MushafPageRepository.MushafVerse>
        list.clear()
        list.addAll(testVerses)

        val keyMapField = MushafPageRepository::class.java.getDeclaredField("verseKeyToGlobalIndex")
        keyMapField.isAccessible = true
        val keyMap = keyMapField.get(MushafPageRepository) as HashMap<Int, Int>
        keyMap.clear()
        testVerses.forEach { v -> keyMap[v.surah * 1000 + v.ayah] = v.globalIndex }

        setRepoBool("isMetadataInitialized", true)
        setRepoBool("isReaderAssetsInitialized", true)

        val loadedField = QuranVocabularyFilter::class.java.getDeclaredField("isFullMushafLoaded")
        loadedField.isAccessible = true
        loadedField.setBoolean(QuranVocabularyFilter, false)
        QuranVocabularyFilter.initializeFullMushaf(testVerses)
    }

    @After
    fun cleanup() {
        setRepoBool("isMetadataInitialized", false)
        setRepoBool("isReaderAssetsInitialized", false)
    }

    private fun setRepoBool(name: String, value: Boolean) {
        val f = MushafPageRepository::class.java.getDeclaredField(name)
        f.isAccessible = true
        f.setBoolean(MushafPageRepository, value)
    }

    @Test
    fun testFatihahDoesNotCompleteAtAlMaghdoobAndCompletesAtAdDallin() {
        QuranVocabularyFilter.resetPointerToSurahAyah(1, 7)

        val beforeDallin = QuranVocabularyFilter.filterAndTrackFullMushaf(
            "صراط الذين انعمت عليهم غير المغضوب عليهم"
        )
        assertNotNull(beforeDallin.matchedVerse)
        assertEquals(7, beforeDallin.matchedVerse?.ayah)
        assertFalse(
            "Al-Fatihah 1:7 must NOT complete on 'غير المغضوب عليهم' before 'ولا الضالين'",
            beforeDallin.fatihahCompletedNow
        )

        val withDallin = QuranVocabularyFilter.filterAndTrackFullMushaf(
            "صراط الذين انعمت عليهم غير المغضوب عليهم ولا الضالين"
        )
        assertTrue(
            "Al-Fatihah 1:7 must complete on 'ولا الضالين' (got surah=${withDallin.matchedVerse?.surah}, ayah=${withDallin.matchedVerse?.ayah}, text='${withDallin.filteredText}', mode=${withDallin.recitationMode}, word=${withDallin.currentWordInAyah}/${withDallin.totalWordsInAyah}, prog=${withDallin.charProgress}, sim=${withDallin.highestSimilarity})",
            withDallin.fatihahCompletedNow
        )
    }

    @Test
    fun testContinuousNaziat79_34To44TracksSequentiallyWithoutJumpingTo40OrStalling() {
        QuranVocabularyFilter.resetPointerToSurahAyah(79, 34)

        val cumulativeFrames = listOf(
            "فاذا جاءت الطامة الكبرى" to 34,
            "فاذا جاءت الطامة الكبرى يوم يتذكر الانسان ما سعى" to 35,
            "فاذا جاءت الطامة الكبرى يوم يتذكر الانسان ما سعى وبرزت الجحيم لمن يرى" to 36,
            // Exact regression point from v0.8.0.2 log: must NOT jump 3 verses ahead to 79:40!
            "فاذا جاءت الطامة الكبرى يوم يتذكر الانسان ما سعى وبرزت الجحيم لمن يرى فاما من طغا" to 37,
            "وبرزت الجحيم لمن يرى فاما من طغا واثر الحياة الدنيا" to 38,
            "فاما من طغا واثر الحياة الدنيا فان الجحيم هي الماوى" to 39,
            "واثر الحياة الدنيا فان الجحيم هي الماوى واما من خاف مقام ربه ونهى النفس عن الهوى" to 40,
            "واما من خاف مقام ربه ونهى النفس عن الهوى فان الجنة هي الماوى" to 41,
            "فان الجنة هي الماوى يسالونك عن الساعة ايان مرساها" to 42,
            "يسالونك عن الساعة ايان مرساها فيما انت من ذكراها" to 43,
            "فان الجنة هي الماوى يسالونك عن الساعة ايان مرساها فيما انت من ذكراها الى ربك منتهاها" to 44
        )

        var lastMatchedAyah = 34
        for ((stream, expectedAyah) in cumulativeFrames) {
            val res = QuranVocabularyFilter.filterAndTrackFullMushaf(stream)
            val matchedAyah = res.matchedVerse?.ayah
            if (expectedAyah == 37) {
                assertTrue(
                    "At 79:37 must NOT jump ahead to 79:40 (got ayah=$matchedAyah)",
                    matchedAyah == null || matchedAyah <= 38
                )
            }
            if (matchedAyah != null) {
                assertTrue(
                    "Unexpected multi-verse forward jump at expected=$expectedAyah: last=$lastMatchedAyah -> matched=$matchedAyah (sim=${res.highestSimilarity}, word=${res.currentWordInAyah}/${res.totalWordsInAyah}, prog=${res.charProgress}, text='${res.filteredText}')",
                    matchedAyah <= lastMatchedAyah + 1 || matchedAyah <= expectedAyah
                )
                lastMatchedAyah = matchedAyah
            }
        }

        assertEquals(
            "Continuous recitation through 79:44 must finish on ayah 44 without stalling on 43",
            44,
            lastMatchedAyah
        )
    }
}
