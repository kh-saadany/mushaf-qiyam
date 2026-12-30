package com.mushafqiyam.asr

import com.mushafqiyam.FuzzyMatcher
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

    @Suppress("UNCHECKED_CAST")
    @Test
    fun testPostLockAutoRecoverySwitchesFromHumazahToIkhlasAfter4s() {
        val extraVerses = listOf(
            MushafPageRepository.MushafVerse(
                page = 601, surah = 104, surahName = "الهمزة", ayah = 1,
                text = "وَيْلٌۭ لِّكُلِّ هُمَزَةٍۢ لُّمَزَةٍ",
                cleanText = "ويل لكل همزه لمزه", globalIndex = 18
            ),
            // Spacer verses (10 verses, 60 words) so 112:1 is strictly outside the sequential window
            // (both confirmedVerseIndex + 2 and getActiveContextWindow's lookahead) of 104:1,
            // ensuring only Auto-Recovery can reach Surah 112.
            MushafPageRepository.MushafVerse(
                page = 601, surah = 104, surahName = "الهمزة", ayah = 2,
                text = "ٱلَّذِى جَمَعَ مَالًۭا وَعَدَّدَهُۥ فِى خَزَائِنَ",
                cleanText = "الذي جمع مالا وعدده في خزائن", globalIndex = 19
            ),
            MushafPageRepository.MushafVerse(
                page = 601, surah = 104, surahName = "الهمزة", ayah = 3,
                text = "يَحْسَبُ أَنَّ مَالَهُۥٓ أَخْلَدَهُۥ سِنِينَ طَوِيلَةً",
                cleanText = "يحسب ان ماله اخلده سنين طويله", globalIndex = 20
            ),
            MushafPageRepository.MushafVerse(
                page = 601, surah = 104, surahName = "الهمزة", ayah = 4,
                text = "كَلَّا لَيُنۢبَذَنَّ فِى ٱلْحُطَمَةِ نَارٍ مُوقَدَةٍ",
                cleanText = "كلا لينبذن في الحطمه نار موقده", globalIndex = 21
            ),
            MushafPageRepository.MushafVerse(
                page = 601, surah = 104, surahName = "الهمزة", ayah = 5,
                text = "وَمَا أَدْرَاكَ مَا تِلْكَ الدَّارُ الْعَظِيمَةُ",
                cleanText = "وما ادراك ما تلك الدار العظيمه", globalIndex = 22
            ),
            MushafPageRepository.MushafVerse(
                page = 601, surah = 104, surahName = "الهمزة", ayah = 6,
                text = "تَطَّلِعُ عَلَى قُلُوبٍ تَخَافُ شَرَّ يَوْمِهَا",
                cleanText = "تطلع علي قلوب تخاف شر يومها", globalIndex = 23
            ),
            MushafPageRepository.MushafVerse(
                page = 601, surah = 104, surahName = "الهمزة", ayah = 7,
                text = "إِنَّهَا عَلَيْهِمْ مُؤْصَدَةٌ بِأَبْوَابٍ شَدِيدَةٍ مُحْكَمَةٍ",
                cleanText = "انها عليهم موصده بابواب شديده محكمه", globalIndex = 24
            ),
            MushafPageRepository.MushafVerse(
                page = 601, surah = 104, surahName = "الهمزة", ayah = 8,
                text = "عَمَدٍ مُمَدَّدَةٍ فَوْقَ سَمَاوَاتٍ بَعِيدَةٍ جِدًّا",
                cleanText = "عمد ممدده فوق سماوات بعيده جدا", globalIndex = 25
            ),
            MushafPageRepository.MushafVerse(
                page = 601, surah = 104, surahName = "الهمزة", ayah = 9,
                text = "شَجَرٌ وَنَخْلٌ وَأَعْنَابٌ وَزَيْتُونٌ وَرُمَّانٌ كَثِيرٌ",
                cleanText = "شجر ونخل واعناب وزيتون ورمان كثير", globalIndex = 26
            ),
            MushafPageRepository.MushafVerse(
                page = 601, surah = 104, surahName = "الهمزة", ayah = 10,
                text = "بَحْرٌ وَسَفِينَةٌ وَجَبَلٌ وَصَخْرٌ وَرَمْلٌ وَمَطَرٌ",
                cleanText = "بحر وسفينه وجبل وصخر ورمل ومطر", globalIndex = 27
            ),
            MushafPageRepository.MushafVerse(
                page = 601, surah = 104, surahName = "الهمزة", ayah = 11,
                text = "قَمَرٌ وَنُجُومٌ وَشَمْسٌ وَضِيَاءٌ وَلَيْلٌ وَنَهَارٌ",
                cleanText = "قمر ونجوم وشمس وضياء وليل ونهار", globalIndex = 28
            ),
            MushafPageRepository.MushafVerse(
                page = 604, surah = 112, surahName = "الإخلاص", ayah = 1,
                text = "قُلْ هُوَ ٱللَّهُ أَحَدٌ",
                cleanText = "قل هو الله احد", globalIndex = 29
            ),
            MushafPageRepository.MushafVerse(
                page = 604, surah = 112, surahName = "الإخلاص", ayah = 2,
                text = "ٱللَّهُ ٱلصَّمَدُ",
                cleanText = "الله الصمد", globalIndex = 30
            ),
            MushafPageRepository.MushafVerse(
                page = 604, surah = 112, surahName = "الإخلاص", ayah = 3,
                text = "لَمْ يَلِدْ وَلَمْ يُولَدْ",
                cleanText = "لم يلد ولم يولد", globalIndex = 31
            ),
            MushafPageRepository.MushafVerse(
                page = 604, surah = 112, surahName = "الإخلاص", ayah = 4,
                text = "وَلَمْ يَكُن لَّهُۥ كُفُوًا أَحَدٌۢ",
                cleanText = "ولم يكن له كفوا احد", globalIndex = 32
            )
        )
        val combined = testVerses + extraVerses
        val allVersesField = MushafPageRepository::class.java.getDeclaredField("allVersesList")
        allVersesField.isAccessible = true
        val list = allVersesField.get(MushafPageRepository) as ArrayList<MushafPageRepository.MushafVerse>
        list.clear()
        list.addAll(combined)

        val keyMapField = MushafPageRepository::class.java.getDeclaredField("verseKeyToGlobalIndex")
        keyMapField.isAccessible = true
        val keyMap = keyMapField.get(MushafPageRepository) as HashMap<Int, Int>
        keyMap.clear()
        combined.forEach { v -> keyMap[v.surah * 1000 + v.ayah] = v.globalIndex }

        val loadedField = QuranVocabularyFilter::class.java.getDeclaredField("isFullMushafLoaded")
        loadedField.isAccessible = true
        loadedField.setBoolean(QuranVocabularyFilter, false)
        QuranVocabularyFilter.initializeFullMushaf(combined)

        val lockTimeField = QuranVocabularyFilter::class.java.getDeclaredField("lastPointerLockTimeMs")
        lockTimeField.isAccessible = true

        // 1. Within 4s grace period (2s elapsed): Auto-Recovery must NOT switch away from 104:1
        QuranVocabularyFilter.resetPointerToSurahAyah(104, 1)
        lockTimeField.setLong(QuranVocabularyFilter, System.currentTimeMillis() - 2000L)
        val ikhlasFrames = listOf(
            "قل هو الله احد",
            "قل هو الله احد الله الصمد",
            "قل هو الله احد الله الصمد لم يلد ولم يولد",
            "قل هو الله احد الله الصمد لم يلد ولم يولد ولم يكن له كفوا احد",
            "الله الصمد لم يلد ولم يولد ولم يكن له كفوا احد"
        )
        for (frame in ikhlasFrames) {
            val res = QuranVocabularyFilter.filterAndTrackFullMushaf(frame)
            assertTrue(
                "Must NOT switch during 4s grace period (2s elapsed), got surah=${res.matchedVerse?.surah}",
                res.matchedVerse == null || res.matchedVerse?.surah == 104
            )
        }

        // 2. After 4s grace period (4.5s elapsed): Auto-Recovery MUST switch to Surah 112
        QuranVocabularyFilter.resetPointerToSurahAyah(104, 1)
        lockTimeField.setLong(QuranVocabularyFilter, System.currentTimeMillis() - 4500L)
        var discoveredSurah: Int? = null
        val ikhlasRecoveryFrames = listOf(
            "قل هو الله",
            "قل هو الله احد",
            "قل هو الله احد الله",
            "قل هو الله احد الله الصمد",
            "قل هو الله احد الله الصمد لم يلد",
            "قل هو الله احد الله الصمد لم يلد ولم يولد"
        )
        for (frame in ikhlasRecoveryFrames) {
            val res = QuranVocabularyFilter.filterAndTrackFullMushaf(frame)
            if (res.matchedVerse?.surah == 112) {
                discoveredSurah = 112
                break
            }
        }
        assertEquals(
            "Expected Auto-Recovery to switch from 104:1 to Surah 112 after 4s grace period",
            112,
            discoveredSurah
        )
    }

    @Suppress("UNCHECKED_CAST")
    @Test
    fun testMutaffifin83_6To10NeverJumpsToFatihahInFreeReadingOrWithoutRukuGap() {
        val mutaffifinVerses = listOf(
            MushafPageRepository.MushafVerse(
                page = 587, surah = 83, surahName = "المطففين", ayah = 6,
                text = "يَوْمَ يَقُومُ ٱلنَّاسُ لِرَبِّ ٱلْعَٰلَمِينَ",
                cleanText = "يوم يقوم الناس لرب العلمين", globalIndex = 18
            ),
            MushafPageRepository.MushafVerse(
                page = 588, surah = 83, surahName = "المطففين", ayah = 7,
                text = "كَلَّآ إِنَّ كِتَٰبَ ٱلْفُجَّارِ لَفِى سِجِّينٍۢ",
                cleanText = "كلا ان كتب الفجار لفي سجين", globalIndex = 19
            ),
            MushafPageRepository.MushafVerse(
                page = 588, surah = 83, surahName = "المطففين", ayah = 8,
                text = "وَمَآ أَدْرَىٰكَ مَا سِجِّينٌۭ",
                cleanText = "وما ادريك ما سجين", globalIndex = 20
            ),
            MushafPageRepository.MushafVerse(
                page = 588, surah = 83, surahName = "المطففين", ayah = 9,
                text = "كِتَٰبٌۭ مَّرْقُومٌۭ",
                cleanText = "كتب مرقوم", globalIndex = 21
            ),
            MushafPageRepository.MushafVerse(
                page = 588, surah = 83, surahName = "المطففين", ayah = 10,
                text = "وَيْلٌۭ يَوْمَئِذٍۢ لِّلْمُكَذِّبِينَ",
                cleanText = "ويل يومئذ للمكذبين", globalIndex = 22
            )
        )
        val combined = testVerses + mutaffifinVerses
        val allVersesField = MushafPageRepository::class.java.getDeclaredField("allVersesList")
        allVersesField.isAccessible = true
        (allVersesField.get(MushafPageRepository) as ArrayList<MushafPageRepository.MushafVerse>).apply {
            clear()
            addAll(combined)
        }
        val keyMapField = MushafPageRepository::class.java.getDeclaredField("verseKeyToGlobalIndex")
        keyMapField.isAccessible = true
        (keyMapField.get(MushafPageRepository) as HashMap<Int, Int>).apply {
            clear()
            combined.forEach { v -> put(v.surah * 1000 + v.ayah, v.globalIndex) }
        }
        val loadedField = QuranVocabularyFilter::class.java.getDeclaredField("isFullMushafLoaded")
        loadedField.isAccessible = true
        loadedField.setBoolean(QuranVocabularyFilter, false)
        QuranVocabularyFilter.initializeFullMushaf(combined)

        // Exact cumulative stream from field log 06:27:42 containing "العالمين" ... 14 words ... "ويل يومئذ"
        val rollingFrames = listOf(
            "يوم يقوم الناس لرب العالمين",
            "يوم يقوم الناس لرب العالمين كلا ان كتاب الفجار لفي سجين",
            "لرب العالمين كلا ان كتاب الفجار لفي سجين وما ادراك ما سجين كتاب مرقوم",
            "لرب العالمين كلا ان كتاب الفجار لفي سجين وما ادراك ما سجين كتاب مرقوم ويل يومئذ",
            "لرب العالمين كلا ان كتاب الفجار لفي سجين وما ادراك ما سجين كتاب مرقوم ويل يومئذ للمكذبين"
        )

        // 1. Free Reading / Memorization mode
        QuranVocabularyFilter.resetPointerToSurahAyah(83, 6)
        for (frame in rollingFrames) {
            val res = QuranVocabularyFilter.filterAndTrackFullMushaf(frame, isPrayerMode = false)
            assertFalse(
                "Must NEVER jump from Al-Mutaffifin to Al-Fatihah in Free Reading (got ${res.matchedVerse?.surah}:${res.matchedVerse?.ayah})",
                res.matchedVerse?.surah == 1
            )
        }

        // 2. Prayer mode WITHOUT 10s Ruku gap (continuous Surah recitation)
        QuranVocabularyFilter.resetPointerToSurahAyah(83, 6)
        for (frame in rollingFrames) {
            val res = QuranVocabularyFilter.filterAndTrackFullMushaf(frame, isPrayerMode = true)
            assertFalse(
                "Must NEVER jump from Al-Mutaffifin to Al-Fatihah mid-Surah without 10s Ruku gap (got ${res.matchedVerse?.surah}:${res.matchedVerse?.ayah})",
                res.matchedVerse?.surah == 1
            )
        }
    }

    @Test
    fun testPrayerModeSwitchesToFatihahOnlyAfter10sRukuGap() {
        val lastSpeechField = QuranVocabularyFilter::class.java.getDeclaredField("lastMatchedSpeechTimeMs")
        lastSpeechField.isAccessible = true
        val lockTimeField = QuranVocabularyFilter::class.java.getDeclaredField("lastPointerLockTimeMs")
        lockTimeField.isAccessible = true

        // 1. In Free Reading mode, even after 15s pause, direct Rakah-Fatihah shortcut must stay disabled
        QuranVocabularyFilter.resetPointerToSurahAyah(79, 40)
        val now = System.currentTimeMillis()
        lockTimeField.setLong(QuranVocabularyFilter, now - 15000L)
        lastSpeechField.setLong(QuranVocabularyFilter, now - 15000L)
        val freeRes = QuranVocabularyFilter.filterAndTrackFullMushaf("الحمد لله رب العالمين", isPrayerMode = false)
        assertFalse("Free reading must not trigger immediate 1-frame Rakah jump to Fatihah", freeRes.matchedVerse?.surah == 1)

        // 2. In Prayer mode WITH < 10s elapsed (e.g. 3s pause), must NOT jump to Fatihah
        QuranVocabularyFilter.resetPointerToSurahAyah(79, 40)
        lockTimeField.setLong(QuranVocabularyFilter, now - 5000L)
        lastSpeechField.setLong(QuranVocabularyFilter, now - 3000L)
        val shortPauseRes = QuranVocabularyFilter.filterAndTrackFullMushaf("الحمد لله رب العالمين", isPrayerMode = true)
        assertFalse("Prayer mode must NOT jump to Fatihah after only 3s pause (< 10s Ruku gap)", shortPauseRes.matchedVerse?.surah == 1)

        // 3. In Prayer mode WITH >= 10s Ruku/Sujud gap (e.g. 12s elapsed), MUST switch to Al-Fatihah 1:2
        lastSpeechField.setLong(QuranVocabularyFilter, System.currentTimeMillis() - 12000L)
        val validRakahRes = QuranVocabularyFilter.filterAndTrackFullMushaf("الحمد لله رب العالمين", isPrayerMode = true)
        assertEquals(1, validRakahRes.matchedVerse?.surah)
        assertEquals(2, validRakahRes.matchedVerse?.ayah)
    }

    @Test
    fun testFastNormalizeArabicPreservesUthmaniAndMuqattaatEquivalence() {
        assertEquals("بسم الله الرحمن الرحيم", FuzzyMatcher.normalizeArabic("\uFEFFبِسْمِ ٱللَّهِ ٱلرَّحْمَٰنِ ٱلرَّحِيمِ"))
        assertEquals("الف لام ميم", FuzzyMatcher.normalizeArabic("الٓمٓ"))
        assertEquals("كاف ها يا عين صاد", FuzzyMatcher.normalizeArabic("كٓهيعٓصٓ"))
        assertEquals("ان الانسن لفي خسر", FuzzyMatcher.normalizeArabic("إِنَّ ٱلْإِنسَٰنَ لَفِى خُسْرٍ"))
    }
}
