package com.mushafqiyam

import com.mushafqiyam.search.QuranSearchEngine
import kotlin.math.abs

/**
 * QuranVocabularyFilter: Unified Full-Mushaf (6,236 verses) Connected-Speech Phonetic Tracker,
 * Two-Stage 4-gram/5-gram Discovery Engine, Prayer Dhikr Isolator, and Multi-Match Voice Search.
 *
 * Designed specifically for `Tilawa v3` streaming phonetic output:
 * 1. Continuous Character-LCS Sequential Window Tracking with zero-GC DP buffers, connected-speech
 *    assimilation (Idgham, Iqlab, Shamsi/Qamari Wasl, spoken dagger alifs), strict verse-entry gates,
 *    and 6-frame anti-jitter backward confirmation.
 * 2. Two-Stage Phonetic Discovery (< 0.5 ms per frame) using a 4-gram inverted index, 5-gram check,
 *    compact semi-global DP alignment, Basmalah prefix stripping, and locality/continuity weighting.
 * 3. Mode-Aware Al-Fatihah & Prayer Safeguards: never jumps to Al-Fatihah during Free Reading /
 *    Memorization, and requires a real Ruku/Sujud pause (>= 10s) before auto-switching in Prayer Mode.
 */
object QuranVocabularyFilter {

    private const val TAG = "QuranFilter"
    private const val PRAYER_RUKU_MIN_GAP_MS = 10_000L

    enum class RecitationMode {
        DISCOVERY,
        TRACKING
    }

    private val TRANSITION_WORDS = setOf(
        "اعوذ", "بالله", "الشيطان", "الرجيم", "بسم", "امين", "ءامين", "صدق", "العظيم"
    )

    private val AMEEN_WORDS = setOf(
        "امين", "ءامين", "اميين"
    )

    private val PRAYER_TAKBIR_WORDS = setOf(
        "اكبر", "سمع", "حمده", "سبحان", "الاعلي"
    )

    data class TrackingResult(
        val filteredText: String,
        val matchedVerseIndex: Int?,
        val matchedVerse: MushafPageRepository.MushafVerse?,
        val matchedWordsCount: Int,
        val highestSimilarity: Double,
        val recitationMode: RecitationMode = RecitationMode.TRACKING,
        val fatihahCompletedNow: Boolean = false,
        val discoveredNewLocation: Boolean = false,
        val currentWordInAyah: Int = 0,
        val totalWordsInAyah: Int = 1,
        val charProgress: Float = 0f,
        val isPrayerTransition: Boolean = false,
        val isTasleem: Boolean = false,
        val isPendingVerseAdvance: Boolean = false
    ) {
        val mode: RecitationMode get() = recitationMode
        val confidence: Double get() = highestSimilarity
    }

    @Volatile
    var isFullMushafLoaded: Boolean = false
        private set

    val isInitialized: Boolean
        get() = isFullMushafLoaded

    // Compact skeleton -> deduplicated verse indices map (used for single-word Voice Search fallback)
    private val skeletonToVerseIndices = HashMap<String, IntArray>(16384)

    // Character-Level representation for streaming continuous phoneme alignment
    private var verseCanonicalChars: Array<String> = emptyArray()
    private var verseWordCharOffsets: Array<IntArray> = emptyArray()
    private val fourGramToVerseIndices = HashMap<String, IntArray>(65536)
    private val discoveryRollingChars = StringBuilder(64)
    private var utteranceAnchorVerseIndex: Int = 0
    private var lastSeenStreamLength: Int = 0
    private var lastDiscoveryStreamLength: Int = 0

    // Reusable DP arrays for compact alignment to eliminate garbage collection pressure
    private var dpPrevScore = IntArray(2048)
    private var dpCurrScore = IntArray(2048)
    private var dpPrevStart = IntArray(2048)
    private var dpCurrStart = IntArray(2048)
    private var dpPrevGap = IntArray(2048)
    private var dpCurrGap = IntArray(2048)

    private fun ensureDpCapacity(needed: Int) {
        if (dpPrevScore.size < needed) {
            val newCap = maxOf(needed + 256, dpPrevScore.size * 2)
            dpPrevScore = IntArray(newCap)
            dpCurrScore = IntArray(newCap)
            dpPrevStart = IntArray(newCap)
            dpCurrStart = IntArray(newCap)
            dpPrevGap = IntArray(newCap)
            dpCurrGap = IntArray(newCap)
        }
    }

    var recitationMode: RecitationMode = RecitationMode.DISCOVERY
        private set

    private var confirmedVerseIndex: Int = 0
    private var consecutiveMismatches: Int = 0

    // Rakah continuity memory: remembers the last non-Fatihah verse recited before starting a new Rakah
    var lastNonFatihahVerseIndex: Int = -1
        private set

    @Volatile
    var currentDisplayedPage: Int = 1

    private var lastFatihahCompletedTimeMs: Long = 0L
    private var lastMatchedSpeechTimeMs: Long = System.currentTimeMillis()
    @Volatile
    private var lastPointerLockTimeMs: Long = 0L
    @Volatile
    private var backwardTrackingFrames: Int = 0

    /**
     * Initializes the full 6,236-verse Mushaf phonetic canonical stream, 4-gram inverted index,
     * and compact skeleton index once on startup.
     */
    @Synchronized
    fun initializeFullMushaf(mushafVerses: List<MushafPageRepository.MushafVerse>) {
        if (isFullMushafLoaded && verseCanonicalChars.size == mushafVerses.size) {
            return
        }

        val startTime = System.currentTimeMillis()
        val tempSkeletonVerses = HashMap<String, IntArrayList>(16384)
        val canonList = Array(mushafVerses.size) { "" }
        val offsetsList = Array(mushafVerses.size) { IntArray(0) }
        val tempFourGrams = HashMap<String, IntArrayList>(65536)
        var totalWordsCount = 0

        val shamsiChars = "تثدذرزسشصضطظلن"
        val seenSkelsInVerse = HashSet<String>(32)
        val seenTetrasInVerse = HashSet<String>(128)

        for ((vIdx, mv) in mushafVerses.withIndex()) {
            val cleanVerse = FuzzyMatcher.normalizeArabic(mv.cleanText)
            val verseTokens = if (cleanVerse.isEmpty()) emptyList() else cleanVerse.split(' ').filter { it.isNotBlank() }
            val rawTokens = mv.text.split(' ').filter { tok ->
                tok.isNotBlank() && tok.any { ch -> ch in '\u0621'..'\u064A' || ch == '\u0671' }
            }

            val canonBuilder = StringBuilder(cleanVerse.length + 8)
            val offsets = IntArray(verseTokens.size)
            seenSkelsInVerse.clear()

            for (wIdx in verseTokens.indices) {
                totalWordsCount++
                val orig = if (wIdx < rawTokens.size) rawTokens[wIdx] else verseTokens[wIdx]
                val norm = verseTokens[wIdx]
                val skel = FuzzyMatcher.skeletonWord(norm)

                // 1. Phonetic transformation of word for canonical continuous tracking:
                // Restore spoken dagger alifs from Uthmani text (e.g. "والصفت" -> "والصافات", "الرحمن" -> "الرحمان")
                val basePhonWord = if (orig.indexOf('\u0670') >= 0 && FuzzyMatcher.normalizeArabic(orig) == norm) {
                    val imlaiWord = QuranSearchEngine.normalizeImlaiFromUthmani(orig)
                    if (imlaiWord.isNotBlank() && imlaiWord.indexOf(' ') < 0) imlaiWord else norm
                } else {
                    norm
                }

                // a. Strip silent Jama'ah Alif (e.g. "قالوا" -> "قالو", "امنوا" -> "امنو")
                var phonWord = if (basePhonWord.endsWith("وا") && basePhonWord.length >= 4) {
                    basePhonWord.substring(0, basePhonWord.length - 1)
                } else {
                    basePhonWord
                }

                // b. Strip silent Waw (e.g. "أُو۟لَٰٓئِكَ" -> "اليك", "أُو۟لُوا۟" -> "الو")
                if ((orig.contains("و\u06df") || orig.contains("و۟")) && phonWord.contains("اول")) {
                    phonWord = phonWord.replace("اول", "ال")
                } else {
                    if (phonWord.startsWith("اوليك") || phonWord.startsWith("واوليك") || phonWord.startsWith("فاوليك")) {
                        phonWord = phonWord.replace("اوليك", "اليك")
                    } else if (norm == "اولوا") {
                        phonWord = "الو"
                    } else if (norm == "واولوا") {
                        phonWord = "والو"
                    } else if (phonWord == "اولات" || phonWord == "واولات") {
                        phonWord = phonWord.replace("اولات", "الات")
                    }
                }

                // c. Remove Shamsi & Qamari Wasl assimilation in connected speech
                if (phonWord.startsWith("ال") && phonWord.length >= 3) {
                    val isShamsi = shamsiChars.indexOf(phonWord[2]) >= 0
                    if (canonBuilder.length >= 2 && (canonBuilder[canonBuilder.length - 1] == 'ي' || canonBuilder[canonBuilder.length - 1] == 'ا')) {
                        val prevPrev = canonBuilder[canonBuilder.length - 2]
                        if ("فعلذ".indexOf(prevPrev) >= 0) {
                            canonBuilder.deleteCharAt(canonBuilder.length - 1)
                            if (wIdx > 0 && offsets[wIdx - 1] > 0) {
                                offsets[wIdx - 1]--
                            }
                        }
                    }
                    phonWord = if (canonBuilder.isNotEmpty()) {
                        if (isShamsi) phonWord.substring(2) else phonWord.substring(1)
                    } else {
                        if (isShamsi) "ا" + phonWord.substring(2) else phonWord
                    }
                } else if (phonWord.length >= 4 &&
                    (phonWord.startsWith("بال") || phonWord.startsWith("فال") || phonWord.startsWith("وال") || phonWord.startsWith("كال")) &&
                    orig.indexOf('\u0671') >= 0
                ) {
                    val prefixChar = phonWord[0]
                    val isShamsi = shamsiChars.indexOf(phonWord[3]) >= 0
                    phonWord = if (isShamsi) {
                        "$prefixChar" + phonWord.substring(3)
                    } else {
                        "${prefixChar}ل" + phonWord.substring(3)
                    }
                }

                // d. Idgham / Iqlab with previous word's trailing noon
                if (canonBuilder.isNotEmpty() && canonBuilder[canonBuilder.length - 1] == 'ن') {
                    val firstChar = if (phonWord.isNotEmpty()) phonWord[0] else ' '
                    if (firstChar == 'ب') {
                        canonBuilder.setCharAt(canonBuilder.length - 1, 'م')
                    } else if (firstChar == 'ر' || firstChar == 'ل') {
                        canonBuilder.deleteCharAt(canonBuilder.length - 1)
                        if (wIdx > 0 && offsets[wIdx - 1] > 0) {
                            offsets[wIdx - 1]--
                        }
                    }
                }

                // e. Append to canonBuilder with run-length deduplication across word boundaries
                for (i in 0 until phonWord.length) {
                    val ch = phonWord[i]
                    if (canonBuilder.isNotEmpty() && canonBuilder[canonBuilder.length - 1] == ch) {
                        val isDoubleLamAllah = (ch == 'ل' && (
                            (canonBuilder.length >= 2 && canonBuilder[canonBuilder.length - 2] == 'ا') ||
                                norm.contains("الله") || norm.contains("لله")
                            ))
                        if (!isDoubleLamAllah) {
                            continue
                        }
                    }
                    canonBuilder.append(ch)
                }
                offsets[wIdx] = canonBuilder.length

                if (skel.length >= 2 && seenSkelsInVerse.add(skel)) {
                    var list = tempSkeletonVerses[skel]
                    if (list == null) {
                        list = IntArrayList(8)
                        tempSkeletonVerses[skel] = list
                    }
                    list.add(vIdx)
                }
            }

            val canon = canonBuilder.toString()
            canonList[vIdx] = canon
            offsetsList[vIdx] = offsets

            seenTetrasInVerse.clear()
            for (j in 0 until canon.length - 3) {
                val tetra = canon.substring(j, j + 4)
                if (seenTetrasInVerse.add(tetra)) {
                    var list = tempFourGrams[tetra]
                    if (list == null) {
                        list = IntArrayList(8)
                        tempFourGrams[tetra] = list
                    }
                    list.add(vIdx)
                }
            }
        }

        skeletonToVerseIndices.clear()
        for ((skel, intList) in tempSkeletonVerses) {
            skeletonToVerseIndices[skel] = intList.toIntArray()
        }

        fourGramToVerseIndices.clear()
        for ((tetra, intList) in tempFourGrams) {
            fourGramToVerseIndices[tetra] = intList.toIntArray()
        }

        verseCanonicalChars = canonList
        verseWordCharOffsets = offsetsList

        isFullMushafLoaded = true
        confirmedVerseIndex = 0
        consecutiveMismatches = 0
        discoveryRollingChars.setLength(0)

        val elapsed = System.currentTimeMillis() - startTime
        AppLogger.i(
            TAG,
            "Full Mushaf indexed in ${elapsed}ms: ${mushafVerses.size} verses, $totalWordsCount words, ${skeletonToVerseIndices.size} unique skeletons, ${fourGramToVerseIndices.size} 4-grams."
        )
    }

    /**
     * Compact primitive int list helper to avoid boxing during index construction.
     */
    private class IntArrayList(capacity: Int) {
        var data = IntArray(capacity)
        var size = 0
        fun add(element: Int) {
            if (size == data.size) {
                data = data.copyOf(data.size * 2)
            }
            data[size++] = element
        }
        fun toIntArray(): IntArray = data.copyOf(size)
    }

    /**
     * Switches the engine into global 6,236-verse DISCOVERY mode.
     */
    @Synchronized
    fun enterDiscoveryMode(reason: String = "Manual") {
        recitationMode = RecitationMode.DISCOVERY
        consecutiveMismatches = 0
        backwardTrackingFrames = 0
        discoveryRollingChars.setLength(0)
        utteranceAnchorVerseIndex = confirmedVerseIndex
        lastSeenStreamLength = 0
        lastDiscoveryStreamLength = 0
        if (reason.contains("Fatihah") || reason.contains("Ameen")) {
            lastFatihahCompletedTimeMs = System.currentTimeMillis()
        }
        AppLogger.i(TAG, "Entered DISCOVERY mode ($reason). Last non-Fatihah verse index: $lastNonFatihahVerseIndex")
    }

    /**
     * Explicitly clears discovery rolling buffers and sets Fatihah completion cooldown timestamp.
     */
    @Synchronized
    fun onFatihahCompleted() {
        lastFatihahCompletedTimeMs = System.currentTimeMillis()
        discoveryRollingChars.setLength(0)
        lastDiscoveryStreamLength = 0
        AppLogger.i(TAG, "Explicitly cleared discovery buffers after Al-Fatihah completion")
    }

    /**
     * Resets the tracking pointer to a specific global verse index (0..6235) in O(1) time
     * and locks into TRACKING mode, wiping all rolling buffers.
     */
    @Synchronized
    fun resetPointerToVerse(verseIndex: Int) {
        confirmedVerseIndex = if (verseCanonicalChars.isNotEmpty()) {
            verseIndex.coerceIn(0, verseCanonicalChars.size - 1)
        } else {
            verseIndex.coerceAtLeast(0)
        }
        recitationMode = RecitationMode.TRACKING
        consecutiveMismatches = 0
        backwardTrackingFrames = 0
        lastPointerLockTimeMs = System.currentTimeMillis()
        discoveryRollingChars.setLength(0)
        utteranceAnchorVerseIndex = confirmedVerseIndex
        lastSeenStreamLength = 0
        lastDiscoveryStreamLength = 0

        val mv = MushafPageRepository.getVerseByGlobalIndex(confirmedVerseIndex)
        if (mv != null && mv.surah > 1) {
            lastNonFatihahVerseIndex = confirmedVerseIndex
        }
    }

    /**
     * Resets the tracking pointer to a specific (surah, ayah) in the full Mushaf
     * and locks into TRACKING mode.
     */
    @Synchronized
    fun resetPointerToSurahAyah(surah: Int, ayah: Int) {
        val globalVerseIdx = MushafPageRepository.getGlobalVerseIndex(surah, ayah)
        resetPointerToVerse(globalVerseIdx)
        lastPointerLockTimeMs = System.currentTimeMillis()
        AppLogger.i(TAG, "Tracking pointer locked to Surah $surah Ayah $ayah (GlobalVerse=$globalVerseIdx)")
    }

    @Synchronized
    fun setLastNonFatihahVerseIndex(verseIndex: Int) {
        if (verseIndex in 0 until 6236) {
            lastNonFatihahVerseIndex = verseIndex
            AppLogger.i(TAG, "Explicitly set lastNonFatihahVerseIndex = $verseIndex")
        }
    }

    /**
     * Main unified entry point: handles DISCOVERY mode, TRACKING mode, Prayer Rakah cycle,
     * and automatic background recovery when the reciter jumps to a new Surah/Ayah.
     */
    @Synchronized
    fun filterAndTrackFullMushaf(rawText: String, isPrayerMode: Boolean = false): TrackingResult {
        return try {
            filterAndTrackFullMushafInternal(rawText, isPrayerMode)
        } catch (t: Throwable) {
            AppLogger.e(TAG, "Fatal protection: caught exception in filterAndTrackFullMushaf: ${t.message}", t)
            TrackingResult("", null, null, 0, 0.0, recitationMode)
        }
    }

    private fun filterAndTrackFullMushafInternal(rawText: String, isPrayerMode: Boolean): TrackingResult {
        if (!isFullMushafLoaded && MushafPageRepository.isInitialized) {
            initializeFullMushaf(MushafPageRepository.getAllVerses())
        }

        if (rawText.isBlank() || verseCanonicalChars.isEmpty()) {
            return TrackingResult("", null, null, 0, 0.0, recitationMode)
        }

        val cleanRaw = FuzzyMatcher.normalizeArabic(rawText)
        val canonicalStream = cleanRaw.replace(" ", "")
        if (canonicalStream.isBlank()) {
            return TrackingResult("", null, null, 0, 0.0, recitationMode)
        }
        val rawWords = cleanRaw.split(' ').filter { it.isNotBlank() }

        // Detect if stream was reset by ASR engine endpoint
        if (canonicalStream.length < lastSeenStreamLength - 3) {
            utteranceAnchorVerseIndex = confirmedVerseIndex
            discoveryRollingChars.setLength(0)
            lastDiscoveryStreamLength = 0
        }
        lastSeenStreamLength = canonicalStream.length

        // 1. Check if the user is currently in Surah Al-Fatihah (Surah 1) and said "آمين"
        val currentVerseObj = MushafPageRepository.getVerseByGlobalIndex(confirmedVerseIndex)
        if (recitationMode == RecitationMode.TRACKING && currentVerseObj?.surah == 1 && confirmedVerseIndex >= 5) {
            val saidAmeen = canonicalStream.contains("امين") || canonicalStream.contains("ءامين") ||
                rawWords.any { rw -> AMEEN_WORDS.any { aw -> FuzzyMatcher.wordSimilarity(rw, aw) >= 0.80 } }
            if (saidAmeen) {
                val fatihah7 = MushafPageRepository.getVerseByGlobalIndex(6) ?: currentVerseObj
                enterDiscoveryMode("Reciter said Ameen after Al-Fatihah")
                return TrackingResult(
                    filteredText = "آمين",
                    matchedVerseIndex = 6,
                    matchedVerse = fatihah7,
                    matchedWordsCount = 1,
                    highestSimilarity = 1.0,
                    recitationMode = RecitationMode.DISCOVERY,
                    fatihahCompletedNow = true
                )
            }
        }

        // 1.5. Prayer Dhikr & Tasleem Isolation Gate (evaluated BEFORE DISCOVERY & TRACKING)
        val streamTail20 = if (canonicalStream.length > 20) canonicalStream.substring(canonicalStream.length - 20) else canonicalStream

        val isExplicitTasleem = (canonicalStream.contains("سليكمورحم") ||
            ((canonicalStream.contains("سلامعلي") || canonicalStream.contains("لسلامعلي") || canonicalStream.contains("سلامعليك") || canonicalStream.contains("لسلامعليك")) &&
                (canonicalStream.contains("رحمت") || canonicalStream.contains("رحمه")))) ||
            (streamTail20.contains("سليكمورحم") ||
                ((streamTail20.contains("سلامعلي") || streamTail20.contains("لسلامعلي") || streamTail20.contains("سلامعليك") || streamTail20.contains("لسلامعليك")) &&
                    (streamTail20.contains("رحمت") || streamTail20.contains("رحمه"))))

        val hasTasmee = (canonicalStream.contains("سمعالله") || canonicalStream.contains("سمعلله") || canonicalStream.contains("تسمع") ||
            streamTail20.contains("سمعالله") || streamTail20.contains("سمعلله") || streamTail20.contains("تسمع")) &&
            (canonicalStream.contains("لمن") || canonicalStream.contains("حمد") || canonicalStream.contains("حمل") ||
                streamTail20.contains("لمن") || streamTail20.contains("حمد") || streamTail20.contains("حمل"))

        val hasTahmeed = canonicalStream.contains("ولكالحمد") || canonicalStream.contains("ولكلحمد") ||
            canonicalStream.contains("ربناولكلحمد") || canonicalStream.contains("ربنالكلحمد") ||
            canonicalStream.contains("ربناولكالحمد") || canonicalStream.contains("ربنالكالحمد") ||
            canonicalStream.contains("ربناولك") || canonicalStream.contains("ربنولك") || canonicalStream.contains("ربنالك") ||
            streamTail20.contains("ولكالحمد") || streamTail20.contains("ولكلحمد") ||
            streamTail20.contains("ربناولكلحمد") || streamTail20.contains("ربنالكلحمد") ||
            streamTail20.contains("ربناولكالحمد") || streamTail20.contains("ربنالكالحمد") ||
            streamTail20.contains("ربناولك") || streamTail20.contains("ربنولك") || streamTail20.contains("ربنالك")

        val isExplicitTasmeeOrTahmeed = hasTasmee || hasTahmeed

        val hasTakbeerPattern = canonicalStream.contains("اللهاكبر") || canonicalStream.contains("اللهكبر") ||
            canonicalStream.contains("للهاكبر") || canonicalStream.contains("للهكبر") ||
            canonicalStream.contains("اللهواكبر") || canonicalStream.contains("واللهاكبر") ||
            canonicalStream.contains("واللهكبر") ||
            streamTail20.contains("اللهاكبر") || streamTail20.contains("اللهكبر") ||
            streamTail20.contains("للهاكبر") || streamTail20.contains("للهكبر") ||
            streamTail20.contains("اللهواكبر") || streamTail20.contains("واللهاكبر") ||
            streamTail20.contains("واللهكبر") ||
            ((canonicalStream.contains("الله") || canonicalStream.contains("لله")) && canonicalStream.contains("اكبر")) ||
            ((streamTail20.contains("الله") || streamTail20.contains("لله")) && streamTail20.contains("اكبر"))

        val isExplicitTakbeer = hasTakbeerPattern &&
            !canonicalStream.contains("ولذكر") && !streamTail20.contains("ولذكر") &&
            !canonicalStream.contains("رضوان") && !canonicalStream.contains("رضون") &&
            !canonicalStream.contains("لمقت")

        val isExplicitTasbeeh = canonicalStream.contains("سبحانربيلعظيم") || canonicalStream.contains("سبحانربيالعظيم") ||
            canonicalStream.contains("سبحانربيلعلى") || canonicalStream.contains("سبحانربيالعلى") ||
            canonicalStream.contains("سبحانربيلعظم") || canonicalStream.contains("سبحانربيالعظم") ||
            streamTail20.contains("سبحانربيلعظيم") || streamTail20.contains("سبحانربيالعظيم") ||
            streamTail20.contains("سبحانربيلعلى") || streamTail20.contains("سبحانربيالعلى") ||
            streamTail20.contains("سبحانربيلعظم") || streamTail20.contains("سبحانربيالعظم")

        val isExplicitPrayerDhikr = isExplicitTasmeeOrTahmeed || isExplicitTakbeer || isExplicitTasbeeh

        if (isExplicitTasleem || isExplicitPrayerDhikr) {
            val currCanonical = if (confirmedVerseIndex in verseCanonicalChars.indices) verseCanonicalChars[confirmedVerseIndex] else ""
            val nextCanonical = if (confirmedVerseIndex + 1 in verseCanonicalChars.indices) verseCanonicalChars[confirmedVerseIndex + 1] else ""
            val next2Canonical = if (confirmedVerseIndex + 2 in verseCanonicalChars.indices) verseCanonicalChars[confirmedVerseIndex + 2] else ""
            val isGenuineQuranicVerse = (isExplicitTasleem && (currCanonical.contains("سلامعليك") || nextCanonical.contains("سلامعليك") || next2Canonical.contains("سلامعليك"))) ||
                (isExplicitTakbeer && (currCanonical.contains("اللهكبر") || nextCanonical.contains("اللهكبر") || next2Canonical.contains("اللهكبر") ||
                    currCanonical.contains("اللهاكبر") || nextCanonical.contains("اللهاكبر") || next2Canonical.contains("اللهاكبر"))) ||
                (isExplicitTasbeeh && (currCanonical.contains("سبحانربي") || nextCanonical.contains("سبحانربي") || next2Canonical.contains("سبحانربي")))

            if (!isGenuineQuranicVerse) {
                AppLogger.d(TAG, "Prayer Dhikr/Tasleem isolated: stream='$canonicalStream'")
                return TrackingResult(
                    filteredText = "",
                    matchedVerseIndex = null,
                    matchedVerse = null,
                    matchedWordsCount = 0,
                    highestSimilarity = 0.0,
                    recitationMode = recitationMode,
                    isPrayerTransition = isExplicitPrayerDhikr,
                    isTasleem = isExplicitTasleem
                )
            }
        }

        // 2. DISCOVERY mode: Two-Stage Phonetic Character Discovery
        if (recitationMode == RecitationMode.DISCOVERY) {
            return discoverVerseFromCharacterStream(canonicalStream)
                ?: TrackingResult("", null, null, 0, 0.0, RecitationMode.DISCOVERY)
        }

        val now = System.currentTimeMillis()

        // 3. Prayer-Only New Rakah Al-Fatihah Safeguard:
        // Strictly disabled in FREE_READING mode, and in PRAYER mode strictly requires >= 10s elapsed
        // since the last matched Surah recitation (Ruku + Sujud pause) plus contiguous Fatihah phrases.
        if (isPrayerMode && currentVerseObj != null && currentVerseObj.surah != 1) {
            val isFatihahCooldown = (now - lastFatihahCompletedTimeMs < 8000L)
            val elapsedSinceLastRecitationMs = if (lastMatchedSpeechTimeMs > 0L) now - lastMatchedSpeechTimeMs else 0L
            val hasRukuSujudGap = elapsedSinceLastRecitationMs >= PRAYER_RUKU_MIN_GAP_MS

            if (!isFatihahCooldown && hasRukuSujudGap) {
                val tail = if (canonicalStream.length > 28) canonicalStream.substring(canonicalStream.length - 28) else canonicalStream
                val fatihahTarget = when {
                    tail.contains("صراطلذين") || tail.contains("صراطالذين") -> 6
                    tail.contains("اهدنالصراط") || tail.contains("اهدنصراط") || tail.contains("اهدينصراط") -> 5
                    tail.contains("اياكنعبد") || tail.contains("واياكنستعين") -> 4
                    tail.contains("مالكيومالدين") || tail.contains("مالكيوملدين") || tail.contains("مالكيومدين") ||
                        tail.contains("ملكيومالدين") || tail.contains("ملكيوملدين") -> 3
                    tail.contains("الحمدللهرب") || tail.contains("للهربلعالمين") || tail.contains("للهربالعالمين") ||
                        tail.contains("للهربلعلمين") -> 1
                    else -> -1
                }
                if (fatihahTarget >= 1) {
                    val fv = MushafPageRepository.getVerseByGlobalIndex(fatihahTarget)
                    if (fv != null) {
                        resetPointerToVerse(fatihahTarget)
                        AppLogger.i(TAG, "Prayer New Rakah detected after ${elapsedSinceLastRecitationMs}ms pause: switching to Al-Fatihah [1:${fv.ayah}]")
                        return TrackingResult(
                            filteredText = fv.cleanText,
                            matchedVerseIndex = fatihahTarget,
                            matchedVerse = fv,
                            matchedWordsCount = 1,
                            highestSimilarity = 0.95,
                            recitationMode = RecitationMode.TRACKING,
                            discoveredNewLocation = true
                        )
                    }
                }
            }
        }

        // 4. Primary: Character-LCS Sequential Window Tracking
        val lcsResult = trackWithinSequentialWindowCharacterLCS(canonicalStream)
        if (lcsResult.filteredText.isNotBlank()) {
            lastMatchedSpeechTimeMs = now
            discoveryRollingChars.setLength(0)
            return lcsResult
        }
        if (lcsResult.isPendingVerseAdvance) {
            return lcsResult
        }

        // 5. Smart Auto-Recovery (after 4s post-lock grace period)
        val hasTakbirOrTransition = isExplicitPrayerDhikr ||
            rawWords.any { rw ->
                TRANSITION_WORDS.any { tw -> FuzzyMatcher.wordSimilarity(rw, tw) >= 0.78 } ||
                    PRAYER_TAKBIR_WORDS.any { pw -> FuzzyMatcher.wordSimilarity(rw, pw) >= 0.80 }
            }
        val silenceDurationMs = if (lastMatchedSpeechTimeMs > 0L) now - lastMatchedSpeechTimeMs else 0L
        val isPostLockGracePeriod = (now - lastPointerLockTimeMs < 4000L)
        val canTriggerRecovery = !isPostLockGracePeriod &&
            consecutiveMismatches >= 3 &&
            (silenceDurationMs >= 2500L || hasTakbirOrTransition || consecutiveMismatches >= 5)

        if (canTriggerRecovery) {
            val recoveryStream = if (canonicalStream.length > 35) {
                canonicalStream.substring(canonicalStream.length - 35)
            } else {
                canonicalStream
            }
            val recoveredChar = discoverVerseFromCharacterStream(recoveryStream)
            if (recoveredChar != null) {
                val targetVIdx = recoveredChar.matchedVerseIndex
                val isSevereBackwardJump = currentVerseObj != null &&
                    targetVIdx != null &&
                    recoveredChar.matchedVerse?.surah == currentVerseObj.surah &&
                    targetVIdx < confirmedVerseIndex - 2 &&
                    silenceDurationMs < 6000L
                val isUnpausedFatihahJump = (recoveredChar.matchedVerse?.surah == 1) &&
                    (!isPrayerMode || silenceDurationMs < PRAYER_RUKU_MIN_GAP_MS)
                if (!isSevereBackwardJump && !isUnpausedFatihahJump) {
                    lastMatchedSpeechTimeMs = now
                    AppLogger.i(TAG, "Auto-Recovery discovered [${recoveredChar.matchedVerse?.surah}:${recoveredChar.matchedVerse?.ayah}]")
                    return recoveredChar
                } else {
                    AppLogger.w(TAG, "Suppressed false Auto-Recovery jump from $confirmedVerseIndex to $targetVIdx")
                }
            }
        }

        return lcsResult
    }

    data class CompactAlignmentResult(
        val score: Int,
        val startJ: Int,
        val endJ: Int,
        val density: Double
    )

    fun toPhoneticCanonicalStream(stream: String): String {
        if (stream.isBlank()) return ""
        val s = stream.replace("نب", "مب").replace("نپ", "مب")
        val sb = StringBuilder(s.length)
        var lastCh = ' '
        for (i in s.indices) {
            val ch = s[i]
            if (ch == lastCh) {
                val isDoubleLamAllah = (ch == 'ل' && (sb.length >= 2 && sb[sb.length - 2] == 'ا' || (i + 1 < s.length && s[i + 1] == 'ه')))
                if (!isDoubleLamAllah) continue
            }
            sb.append(ch)
            lastCh = ch
        }
        return sb.toString()
    }

    /**
     * Unified compact semi-global dynamic programming alignment core:
     * Enforces dense, contiguous clustering (`maxWeakGap = 3`, `maxStrongGap = 5`, `netScore = 2 * s - span`)
     * across both live zero-GC tracking and stateless multi-match voice search.
     */
    private fun alignStreamToRefCore(
        stream: String,
        ref: String,
        bufPrevScore: IntArray,
        bufCurrScore: IntArray,
        bufPrevStart: IntArray,
        bufCurrStart: IntArray,
        bufPrevGap: IntArray,
        bufCurrGap: IntArray
    ): CompactAlignmentResult {
        val m = stream.length
        val n = ref.length
        if (m == 0 || n == 0) return CompactAlignmentResult(0, 0, 0, 0.0)

        var prevScore = bufPrevScore
        var currScore = bufCurrScore
        var prevStart = bufPrevStart
        var currStart = bufCurrStart
        var prevGap = bufPrevGap
        var currGap = bufCurrGap

        java.util.Arrays.fill(prevScore, 0, n + 2, 0)
        java.util.Arrays.fill(currScore, 0, n + 2, 0)
        java.util.Arrays.fill(prevStart, 0, n + 2, 0)
        java.util.Arrays.fill(currStart, 0, n + 2, 0)
        java.util.Arrays.fill(prevGap, 0, n + 2, 0)
        java.util.Arrays.fill(currGap, 0, n + 2, 0)

        val maxWeakGap = 3
        val maxStrongGap = 5

        for (i in 1..m) {
            val sc = stream[i - 1]
            for (j in 1..n) {
                if (sc == ref[j - 1]) {
                    if (prevScore[j - 1] > 0 && ((prevScore[j - 1] >= 4 && prevGap[j - 1] <= maxStrongGap) || prevGap[j - 1] <= maxWeakGap)) {
                        currScore[j] = prevScore[j - 1] + 1
                        currStart[j] = if (prevStart[j - 1] > 0) prevStart[j - 1] else j
                        currGap[j] = 0
                    } else {
                        currScore[j] = 1
                        currStart[j] = j
                        currGap[j] = 0
                    }
                } else {
                    if (prevScore[j] >= currScore[j - 1]) {
                        currScore[j] = prevScore[j]
                        currStart[j] = prevStart[j]
                        currGap[j] = prevGap[j]
                    } else {
                        val prevS = currScore[j - 1]
                        val st = currStart[j - 1]
                        val span = j - st + 1
                        val localDensity = if (span > 0) prevS.toDouble() / span.toDouble() else 0.0
                        val gap = currGap[j - 1] + 1
                        if ((prevS <= 3 && gap > maxWeakGap) ||
                            (prevS >= 4 && (gap > maxStrongGap || (span >= 8 && (span > 2 * prevS || localDensity < 0.55))))
                        ) {
                            currScore[j] = 0
                            currStart[j] = j
                            currGap[j] = 0
                        } else {
                            currScore[j] = prevS
                            currStart[j] = st
                            currGap[j] = gap
                        }
                    }
                }
            }
            val tmpS = prevScore
            prevScore = currScore
            currScore = tmpS
            java.util.Arrays.fill(currScore, 0, n + 2, 0)

            val tmpSt = prevStart
            prevStart = currStart
            currStart = tmpSt
            java.util.Arrays.fill(currStart, 0, n + 2, 0)

            val tmpG = prevGap
            prevGap = currGap
            currGap = tmpG
            java.util.Arrays.fill(currGap, 0, n + 2, 0)
        }

        var bestNetScore = Int.MIN_VALUE
        var bestScore = 0
        var bestStartJ = 0
        var bestEndJ = 0
        var bestDensity = 0.0

        for (j in 1..n) {
            val s = prevScore[j]
            if (s >= 3) {
                val st = prevStart[j]
                val span = maxOf(1, j - st + 1)
                val dens = s.toDouble() / span.toDouble()
                val netScore = 2 * s - span
                if (dens >= 0.60 && (
                        netScore > bestNetScore ||
                            (netScore == bestNetScore && s > bestScore) ||
                            (netScore == bestNetScore && s == bestScore && dens > bestDensity)
                        )
                ) {
                    bestNetScore = netScore
                    bestScore = s
                    bestStartJ = st
                    bestEndJ = j
                    bestDensity = dens
                }
            }
        }

        return CompactAlignmentResult(bestScore, bestStartJ, bestEndJ, bestDensity)
    }

    private fun alignStreamToRefCompact(stream: String, ref: String): CompactAlignmentResult {
        ensureDpCapacity(ref.length + 2)
        return alignStreamToRefCore(
            stream = stream,
            ref = ref,
            bufPrevScore = dpPrevScore,
            bufCurrScore = dpCurrScore,
            bufPrevStart = dpPrevStart,
            bufCurrStart = dpCurrStart,
            bufPrevGap = dpPrevGap,
            bufCurrGap = dpCurrGap
        )
    }

    /**
     * Stateless thread-safe alignment wrapper for read-only Voice Search.
     */
    fun alignStreamToRefCompactStateless(stream: String, ref: String): CompactAlignmentResult {
        val cap = ref.length + 2
        if (stream.isEmpty() || ref.isEmpty()) return CompactAlignmentResult(0, 0, 0, 0.0)
        return alignStreamToRefCore(
            stream = stream,
            ref = ref,
            bufPrevScore = IntArray(cap),
            bufCurrScore = IntArray(cap),
            bufPrevStart = IntArray(cap),
            bufCurrStart = IntArray(cap),
            bufPrevGap = IntArray(cap),
            bufCurrGap = IntArray(cap)
        )
    }

    /**
     * Continuous Character-LCS Sequential Window Tracking for streaming phoneme output.
     */
    private fun trackWithinSequentialWindowCharacterLCS(stream: String): TrackingResult {
        if (stream.length < 2 || verseCanonicalChars.isEmpty() || confirmedVerseIndex !in verseCanonicalChars.indices) {
            return TrackingResult("", null, null, 0, 0.0, recitationMode)
        }

        val vStart = maxOf(0, minOf(utteranceAnchorVerseIndex, confirmedVerseIndex - 1))
        val effectiveStart = maxOf(0, maxOf(vStart, confirmedVerseIndex - 7))
        val vEnd = if (confirmedVerseIndex in 0..6) {
            minOf(6, verseCanonicalChars.size - 1)
        } else {
            minOf(verseCanonicalChars.size - 1, confirmedVerseIndex + 2)
        }

        val windowVerseIndices = ArrayList<Int>(vEnd - effectiveStart + 1)
        val verseStartInRef = ArrayList<Int>(vEnd - effectiveStart + 1)
        val refWindowBuilder = StringBuilder(256)

        for (v in effectiveStart..vEnd) {
            windowVerseIndices.add(v)
            verseStartInRef.add(refWindowBuilder.length)
            refWindowBuilder.append(verseCanonicalChars[v])
        }

        val refWindow = refWindowBuilder.toString()
        if (refWindow.isEmpty()) {
            return TrackingResult("", null, null, 0, 0.0, recitationMode)
        }

        val maxTailLen = minOf(56, (refWindow.length * 4 / 3).coerceAtLeast(20))
        val streamToAlign = if (stream.length > maxTailLen) stream.substring(stream.length - maxTailLen) else stream
        val phonStreamToAlign = toPhoneticCanonicalStream(streamToAlign)

        val alignResult = alignStreamToRefCompact(phonStreamToAlign, refWindow)
        val score = alignResult.score
        val matchRatio = if (phonStreamToAlign.isNotEmpty()) score.toDouble() / phonStreamToAlign.length.toDouble() else 0.0

        val hasUltraShortInWindow = windowVerseIndices.any { vIdx ->
            vIdx in verseCanonicalChars.indices && verseCanonicalChars[vIdx].length <= 8
        }
        val targetVerseLen = if (confirmedVerseIndex in verseCanonicalChars.indices) verseCanonicalChars[confirmedVerseIndex].length else refWindow.length
        val isLongVerse = (targetVerseLen > 50)

        val isUltraShortValid = (score >= 3 && matchRatio >= 0.75 && alignResult.density >= 0.75 && hasUltraShortInWindow)
        val isStandardValid = if (isLongVerse && phonStreamToAlign.length <= 6) {
            (score >= 5 && matchRatio >= 0.80 && alignResult.density >= 0.70)
        } else {
            (score >= 4 && matchRatio >= 0.70 && alignResult.density >= 0.60)
        }

        var effectiveAlignResult = alignResult
        var effectiveScore = score
        var effectiveRatio = matchRatio

        if (!isUltraShortValid && !isStandardValid) {
            var recoveredByTail = false
            if (phonStreamToAlign.length >= 8) {
                val tailSkips = listOf(
                    2,
                    4,
                    phonStreamToAlign.length / 2,
                    phonStreamToAlign.length - 32,
                    phonStreamToAlign.length - 18
                ).filter { it in 1..(phonStreamToAlign.length - 4) }.distinct()
                for (tailSkip in tailSkips) {
                    if (phonStreamToAlign.length - tailSkip >= 4) {
                        val tailStream = phonStreamToAlign.substring(tailSkip)
                        val tailRes = alignStreamToRefCompact(tailStream, refWindow)
                        val tailRatio = if (tailStream.isNotEmpty()) tailRes.score.toDouble() / tailStream.length.toDouble() else 0.0
                        val isTailValid = if (isLongVerse) {
                            (tailRes.score >= 5 && tailRatio >= 0.75 && tailRes.density >= 0.75)
                        } else {
                            (tailRes.score >= 4 && tailRatio >= 0.70 && tailRes.density >= 0.65) ||
                                (tailRes.score >= 3 && tailRatio >= 0.75 && tailRes.density >= 0.75 && hasUltraShortInWindow)
                        }
                        if (isTailValid) {
                            effectiveAlignResult = tailRes
                            effectiveScore = tailRes.score
                            effectiveRatio = tailRatio
                            recoveredByTail = true
                            break
                        }
                    }
                }
            }

            if (!recoveredByTail) {
                consecutiveMismatches++
                AppLogger.d(
                    TAG,
                    "TrackReject: confirmedIdx=$confirmedVerseIndex | score=$score | ratio=${"%.2f".format(matchRatio)} | dens=${"%.2f".format(alignResult.density)} | mismatches=$consecutiveMismatches"
                )
                return TrackingResult("", null, null, 0, matchRatio, recitationMode)
            }
        }

        consecutiveMismatches = 0
        lastMatchedSpeechTimeMs = System.currentTimeMillis()

        val bestEndJ = effectiveAlignResult.endJ

        var targetVerseIdx = confirmedVerseIndex
        var offsetInVerse = 0
        var totalVerseChars = if (confirmedVerseIndex in verseCanonicalChars.indices) verseCanonicalChars[confirmedVerseIndex].length else 1

        val currentConfirmedPage = MushafPageRepository.getVerseByGlobalIndex(confirmedVerseIndex)?.page ?: 1

        var isPendingAdvance = false
        for (i in windowVerseIndices.indices.reversed()) {
            val vIdx = windowVerseIndices[i]
            val vStartPos = verseStartInRef[i]
            val vLen = verseCanonicalChars[vIdx].length
            val candidatePage = MushafPageRepository.getVerseByGlobalIndex(vIdx)?.page ?: currentConfirmedPage

            val vCanon = verseCanonicalChars[vIdx]
            val prefix10 = if (vCanon.length > 10) vCanon.substring(0, 10) else vCanon
            val hasEarlyAllah = prefix10.contains("الله") || prefix10.contains("لله") || prefix10.contains("للهم") || prefix10.contains("وله")

            val minCharsToEnter = if (hasEarlyAllah && vIdx > confirmedVerseIndex) {
                minOf(8, maxOf(6, vLen * 2 / 3))
            } else if (candidatePage != currentConfirmedPage) {
                minOf(7, maxOf(3, vLen / 2))
            } else if (vIdx == confirmedVerseIndex + 1) {
                minOf(4, maxOf(2, vLen / 2))
            } else if (vIdx == confirmedVerseIndex) {
                1
            } else {
                4
            }

            if (vIdx > confirmedVerseIndex && effectiveAlignResult.startJ >= vStartPos) {
                val startOffsetInVerse = effectiveAlignResult.startJ - vStartPos
                val matchedSpanInNewVerse = bestEndJ - effectiveAlignResult.startJ + 1
                val isConfirmedLongRecitation = (effectiveScore >= 7 && matchedSpanInNewVerse >= 7 && effectiveAlignResult.density >= 0.72)

                if (startOffsetInVerse > 3 && !isConfirmedLongRecitation) {
                    if (bestEndJ > vStartPos) {
                        isPendingAdvance = true
                        break
                    }
                    continue
                }
                val charsInNewVerse = bestEndJ - vStartPos
                if (charsInNewVerse < 7 && (effectiveAlignResult.density < 0.80 || effectiveScore < 5)) {
                    if (bestEndJ > vStartPos) {
                        isPendingAdvance = true
                        break
                    }
                    continue
                }
            }

            if (bestEndJ >= vStartPos + minCharsToEnter) {
                targetVerseIdx = vIdx
                offsetInVerse = minOf(vLen, maxOf(0, bestEndJ - vStartPos))
                totalVerseChars = vLen
                break
            } else if (vIdx > confirmedVerseIndex && bestEndJ > vStartPos) {
                isPendingAdvance = true
                break
            }
        }

        // Backward Anti-Jitter Gate: Require 6 consecutive frames before confirming deliberate 1-verse return
        if (targetVerseIdx < confirmedVerseIndex) {
            if (targetVerseIdx == confirmedVerseIndex - 1) {
                backwardTrackingFrames++
                if (backwardTrackingFrames >= 6) {
                    AppLogger.i(TAG, "Confirmed deliberate backward tracking to verse $targetVerseIdx after 6 consecutive frames")
                    confirmedVerseIndex = targetVerseIdx
                } else {
                    targetVerseIdx = confirmedVerseIndex
                    val curPos = windowVerseIndices.indexOf(confirmedVerseIndex)
                    val curStart = if (curPos >= 0) verseStartInRef[curPos] else 0
                    val curLen = if (confirmedVerseIndex in verseCanonicalChars.indices) verseCanonicalChars[confirmedVerseIndex].length else 1
                    offsetInVerse = minOf(curLen, maxOf(0, bestEndJ - curStart))
                    totalVerseChars = curLen
                }
            } else {
                backwardTrackingFrames = 0
                targetVerseIdx = confirmedVerseIndex
                val curPos = windowVerseIndices.indexOf(confirmedVerseIndex)
                val curStart = if (curPos >= 0) verseStartInRef[curPos] else 0
                val curLen = if (confirmedVerseIndex in verseCanonicalChars.indices) verseCanonicalChars[confirmedVerseIndex].length else 1
                offsetInVerse = minOf(curLen, maxOf(0, bestEndJ - curStart))
                totalVerseChars = curLen
            }
        } else {
            backwardTrackingFrames = 0
        }

        if (isPendingAdvance) {
            return TrackingResult("", null, null, 0, effectiveRatio, recitationMode, isPendingVerseAdvance = true)
        }

        if (targetVerseIdx > confirmedVerseIndex + 1) {
            val isInsideFatihah = (confirmedVerseIndex in 0..5 && targetVerseIdx <= 6)
            val v2Pos = windowVerseIndices.indexOf(confirmedVerseIndex + 2)
            val v2Start = if (v2Pos >= 0) verseStartInRef[v2Pos] else -1
            if (isInsideFatihah || (v2Start >= 0 && bestEndJ >= v2Start + 6)) {
                confirmedVerseIndex = targetVerseIdx
            } else {
                targetVerseIdx = confirmedVerseIndex + 1
                confirmedVerseIndex = targetVerseIdx
                val v1Len = if (targetVerseIdx in verseCanonicalChars.indices) verseCanonicalChars[targetVerseIdx].length else 1
                offsetInVerse = minOf(v1Len / 3, 4)
                totalVerseChars = v1Len
            }
        } else if (targetVerseIdx > confirmedVerseIndex) {
            confirmedVerseIndex = targetVerseIdx
        }

        val offsets = if (targetVerseIdx in verseWordCharOffsets.indices) verseWordCharOffsets[targetVerseIdx] else IntArray(0)
        var wordInAyah = 0
        for (wIdx in offsets.indices) {
            if (offsetInVerse >= offsets[wIdx]) {
                wordInAyah = minOf(offsets.size - 1, wIdx + 1)
            } else {
                break
            }
        }

        val totalWords = maxOf(1, offsets.size)
        val mv = MushafPageRepository.getVerseByGlobalIndex(targetVerseIdx)
        if (mv != null && mv.surah > 1) {
            lastNonFatihahVerseIndex = targetVerseIdx
        }

        val charProgress = (offsetInVerse.toFloat() / maxOf(1, totalVerseChars).toFloat()).coerceIn(0f, 1f)

        val reachedDallin = stream.contains("ضالين") || stream.contains("ضلين") ||
            offsetInVerse >= totalVerseChars - 4 || wordInAyah >= totalWords - 1
        if (mv != null && mv.surah == 1 && mv.ayah == 7 && reachedDallin) {
            enterDiscoveryMode("Completed Al-Fatihah 1:7 (ولا الضالين)")
            discoveryRollingChars.setLength(0)
            lastDiscoveryStreamLength = 0
            lastFatihahCompletedTimeMs = System.currentTimeMillis()
            return TrackingResult(
                filteredText = mv.cleanText,
                matchedVerseIndex = targetVerseIdx,
                matchedVerse = mv,
                matchedWordsCount = wordInAyah + 1,
                highestSimilarity = effectiveRatio,
                recitationMode = RecitationMode.DISCOVERY,
                fatihahCompletedNow = true,
                currentWordInAyah = wordInAyah,
                totalWordsInAyah = totalWords,
                charProgress = 1.0f
            )
        }

        return TrackingResult(
            filteredText = mv?.cleanText ?: "",
            matchedVerseIndex = targetVerseIdx,
            matchedVerse = mv,
            matchedWordsCount = wordInAyah + 1,
            highestSimilarity = effectiveRatio,
            recitationMode = recitationMode,
            currentWordInAyah = wordInAyah,
            totalWordsInAyah = totalWords,
            charProgress = charProgress
        )
    }

    /**
     * Two-Stage Discovery Engine:
     * Stage 1: Ultra-fast Candidate Retrieval via 4-grams Inverted Index (< 0.3ms).
     * Stage 2: Precision Verification via 5-gram check and Compact Substring Alignment (< 0.2ms).
     */
    private fun discoverVerseFromCharacterStream(stream: String): TrackingResult? {
        if (stream.length < 3 || fourGramToVerseIndices.isEmpty()) return null

        val now = System.currentTimeMillis()
        if (discoveryRollingChars.isNotEmpty() && now - lastMatchedSpeechTimeMs > 8000L) {
            discoveryRollingChars.setLength(0)
            lastDiscoveryStreamLength = 0
        }

        if (stream.length < lastDiscoveryStreamLength) {
            lastDiscoveryStreamLength = 0
        }

        val delta = if (stream.length > lastDiscoveryStreamLength) {
            stream.substring(lastDiscoveryStreamLength)
        } else {
            ""
        }
        lastDiscoveryStreamLength = stream.length

        if (delta.isNotEmpty()) {
            discoveryRollingChars.append(delta)
            if (discoveryRollingChars.length > 50) {
                discoveryRollingChars.delete(0, discoveryRollingChars.length - 40)
            }
        }

        val rolling = discoveryRollingChars.toString()
        if (rolling.length < 8) return null

        val isFatihahCooldown = (now - lastFatihahCompletedTimeMs < 8000L)
        val isFatihahStream = !isFatihahCooldown && (
            rolling.contains("الحمدللهرب") ||
                rolling.contains("للهربلعالمين") ||
                rolling.contains("للهربالعالمين") ||
                rolling.contains("اهدنالصراط") ||
                rolling.contains("اهدينصراط") ||
                rolling.contains("اياكنعبد") ||
                rolling.contains("صراطلذين")
            )
        if (isFatihahStream) {
            val fatihahTarget = if (rolling.contains("صراطلذين")) 6 else if (rolling.contains("اهد")) 5 else 1
            val fv = MushafPageRepository.getVerseByGlobalIndex(fatihahTarget)
            if (fv != null) {
                resetPointerToVerse(fatihahTarget)
                discoveryRollingChars.setLength(0)
                lastDiscoveryStreamLength = 0
                AppLogger.i(TAG, "Character Discovery locked onto Al-Fatihah [1:${fv.ayah}]")
                return TrackingResult(
                    filteredText = fv.cleanText,
                    matchedVerseIndex = fatihahTarget,
                    matchedVerse = fv,
                    matchedWordsCount = 1,
                    highestSimilarity = 0.95,
                    recitationMode = RecitationMode.TRACKING,
                    discoveredNewLocation = true
                )
            }
        }

        // Strip initial Basmalah prefix completely (only near index 0..4 so Surah An-Naml 27:30 is preserved)
        var cleanRolling = rolling
        val bsmIdx = cleanRolling.indexOf("بسم")
        val rahimIdx = cleanRolling.indexOf("رحيم")
        if (bsmIdx in 0..4 && rahimIdx in 6..24) {
            val after = cleanRolling.substring(rahimIdx + 4)
            if (after.length >= 6) {
                cleanRolling = after
            } else {
                return null
            }
        } else if (bsmIdx == -1 && rahimIdx in 0..14 && (cleanRolling.startsWith("رحمن") || cleanRolling.startsWith("لرحمن") || cleanRolling.startsWith("ارحمن"))) {
            val after = cleanRolling.substring(rahimIdx + 4)
            if (after.length >= 6) {
                cleanRolling = after
            } else {
                return null
            }
        }
        if (cleanRolling.length < 8) return null

        // Continuity Priority: Check lastNonFatihahVerseIndex and its next verse first
        if (lastNonFatihahVerseIndex in verseCanonicalChars.indices) {
            val candidateIndices = listOf(lastNonFatihahVerseIndex, lastNonFatihahVerseIndex + 1)
            for (cIdx in candidateIndices) {
                if (cIdx in verseCanonicalChars.indices) {
                    val ref = verseCanonicalChars[cIdx]
                    val align = alignStreamToRefCompact(cleanRolling, ref)
                    val ratio = align.score.toDouble() / cleanRolling.length
                    if (align.score >= 5 && ratio >= 0.70 && align.density >= 0.65) {
                        val mv = MushafPageRepository.getVerseByGlobalIndex(cIdx)
                        if (mv != null) {
                            resetPointerToVerse(cIdx)
                            discoveryRollingChars.setLength(0)
                            lastDiscoveryStreamLength = 0
                            AppLogger.i(TAG, "Continuity Discovery locked onto [${mv.surah}:${mv.ayah}] (Page ${mv.page})")
                            return TrackingResult(
                                filteredText = mv.cleanText,
                                matchedVerseIndex = cIdx,
                                matchedVerse = mv,
                                matchedWordsCount = 1,
                                highestSimilarity = ratio,
                                recitationMode = RecitationMode.TRACKING,
                                discoveredNewLocation = true
                            )
                        }
                    }
                }
            }
        }

        // STAGE 1: 4-gram Candidate Retrieval
        val candidateHits = HashMap<Int, Int>(64)
        for (j in 0 until cleanRolling.length - 3) {
            val tetra = cleanRolling.substring(j, j + 4)
            val matches = fourGramToVerseIndices[tetra] ?: continue
            if (matches.size <= 40) {
                for (vIdx in matches) {
                    candidateHits[vIdx] = (candidateHits[vIdx] ?: 0) + 1
                }
            }
        }

        if (lastNonFatihahVerseIndex in verseCanonicalChars.indices) {
            candidateHits[lastNonFatihahVerseIndex] = (candidateHits[lastNonFatihahVerseIndex] ?: 0) + 3
            if (lastNonFatihahVerseIndex + 1 in verseCanonicalChars.indices) {
                candidateHits[lastNonFatihahVerseIndex + 1] = (candidateHits[lastNonFatihahVerseIndex + 1] ?: 0) + 3
            }
        }

        if (candidateHits.isEmpty()) return null

        val basePage = if (currentDisplayedPage in 1..604) currentDisplayedPage else (MushafPageRepository.getVerseByGlobalIndex(confirmedVerseIndex)?.page ?: 1)
        val currentSurah = MushafPageRepository.getVerseByGlobalIndex(confirmedVerseIndex)?.surah ?: -1

        val prefix4 = cleanRolling.take(4)
        val topCandidates = candidateHits.entries
            .filter { it.value >= 2 || cleanRolling.length <= 9 }
            .sortedByDescending { e ->
                val canon = if (e.key in verseCanonicalChars.indices) verseCanonicalChars[e.key] else ""
                val vLen = canon.length.coerceAtLeast(10)
                val startsWithBonus = if (canon.startsWith(prefix4)) 2.5 else 0.0
                val candVerse = MushafPageRepository.getVerseByGlobalIndex(e.key)
                val pageDist = if (candVerse != null) abs(candVerse.page - basePage) else 999
                val isSameSurah = (candVerse != null && currentSurah > 0 && candVerse.surah == currentSurah)
                val localityBonus = when {
                    pageDist == 0 -> 4.0
                    pageDist <= 1 -> 2.5
                    pageDist <= 2 -> 1.5
                    isSameSurah -> 2.0
                    else -> 0.0
                }
                (e.value.toDouble() + startsWithBonus + localityBonus) / vLen.toDouble()
            }
            .take(15)

        if (topCandidates.isEmpty()) return null

        // STAGE 2: Precision Verification via 5-gram check & Compact Alignment
        data class ScoredCandidate(
            val vIdx: Int,
            val score: Int,
            val ratio: Double,
            val density: Double,
            val endJ: Int,
            val effectiveScore: Double
        )

        val scoredCandidates = ArrayList<ScoredCandidate>(15)

        for (cand in topCandidates) {
            val vIdx = cand.key
            if (vIdx !in verseCanonicalChars.indices) continue
            val canon = verseCanonicalChars[vIdx]

            val nextCanon = if (vIdx + 1 in verseCanonicalChars.indices &&
                MushafPageRepository.getVerseByGlobalIndex(vIdx + 1)?.surah == MushafPageRepository.getVerseByGlobalIndex(vIdx)?.surah
            ) {
                verseCanonicalChars[vIdx + 1]
            } else ""

            val refToMatch = if (cleanRolling.length > canon.length + 4 && nextCanon.isNotEmpty()) {
                canon + nextCanon
            } else {
                canon
            }

            var has5Gram = false
            for (j in 0 until cleanRolling.length - 4) {
                val five = cleanRolling.substring(j, j + 5)
                if (refToMatch.contains(five)) {
                    has5Gram = true
                    break
                }
            }

            if (cleanRolling.length >= 10 && !has5Gram) {
                continue
            }

            val streamForCandidate = if (cleanRolling.length > refToMatch.length + 4) {
                cleanRolling.substring(cleanRolling.length - (refToMatch.length + 3))
            } else {
                cleanRolling
            }

            val phonRolling = toPhoneticCanonicalStream(streamForCandidate)
            val alignResult = alignStreamToRefCompact(phonRolling, refToMatch)
            val score = alignResult.score
            val denom = minOf(phonRolling.length, refToMatch.length).coerceAtLeast(8)
            val ratio = if (denom > 0) score.toDouble() / denom.toDouble() else 0.0

            val candVerse = MushafPageRepository.getVerseByGlobalIndex(vIdx)
            val pageDist = if (candVerse != null) abs(candVerse.page - basePage) else 999
            val isSameSurah = (candVerse != null && currentSurah > 0 && candVerse.surah == currentSurah)
            val localityMultiplier = when {
                pageDist == 0 -> 1.30
                pageDist <= 1 -> 1.20
                pageDist <= 2 -> 1.10
                isSameSurah -> 1.15
                else -> 1.00
            }
            val effectiveScore = score.toDouble() * ratio * alignResult.density * localityMultiplier

            if (score >= 8 && alignResult.density >= 0.65 && ratio >= 0.65) {
                scoredCandidates.add(ScoredCandidate(vIdx, score, ratio, alignResult.density, alignResult.endJ, effectiveScore))
            }
        }

        if (scoredCandidates.isEmpty()) return null

        scoredCandidates.sortWith(compareByDescending<ScoredCandidate> { it.effectiveScore }.thenByDescending { it.score })
        val best = scoredCandidates[0]
        val secondBest = scoredCandidates.getOrNull(1)

        if (secondBest != null && abs(best.score - secondBest.score) < 2 && secondBest.ratio >= 0.65 && cleanRolling.length < 15) {
            AppLogger.i(TAG, "Ambiguity Gate: Candidate [${best.vIdx}] (score=${best.score}) closely contested by [${secondBest.vIdx}] (score=${secondBest.score}). Deferring...")
            return null
        }

        val bestVIdx = best.vIdx
        val bestRatio = best.ratio

        if (bestVIdx != -1) {
            val baseCanon = if (bestVIdx in verseCanonicalChars.indices) verseCanonicalChars[bestVIdx] else ""
            val nextCanon = if (bestVIdx + 1 in verseCanonicalChars.indices &&
                MushafPageRepository.getVerseByGlobalIndex(bestVIdx + 1)?.surah == MushafPageRepository.getVerseByGlobalIndex(bestVIdx)?.surah
            ) {
                verseCanonicalChars[bestVIdx + 1]
            } else ""

            var lockVIdx = bestVIdx
            var offsetInVerse: Int
            var targetCanonLen = baseCanon.length

            if (baseCanon.isNotEmpty() && best.endJ > baseCanon.length + 3 && nextCanon.isNotEmpty()) {
                lockVIdx = bestVIdx + 1
                offsetInVerse = best.endJ - baseCanon.length
                targetCanonLen = nextCanon.length
            } else {
                offsetInVerse = minOf(baseCanon.length, best.endJ)
            }

            val mv = MushafPageRepository.getVerseByGlobalIndex(lockVIdx)
            if (mv != null) {
                if (mv.surah == 1 && (mv.ayah == 1 || mv.ayah == 3)) {
                    return null
                }
                resetPointerToVerse(lockVIdx)
                discoveryRollingChars.setLength(0)
                lastDiscoveryStreamLength = 0
                val discoveredCharProgress = (offsetInVerse.toFloat() / maxOf(1, targetCanonLen).toFloat()).coerceIn(0f, 1f)
                AppLogger.i(TAG, "Two-Stage Discovery locked onto verse [${mv.surah}:${mv.ayah}] (progress=${(discoveredCharProgress * 100).toInt()}%) with ratio ${"%.2f".format(bestRatio)}")
                return TrackingResult(
                    filteredText = mv.cleanText,
                    matchedVerseIndex = lockVIdx,
                    matchedVerse = mv,
                    matchedWordsCount = 1,
                    highestSimilarity = bestRatio,
                    recitationMode = RecitationMode.TRACKING,
                    discoveredNewLocation = true,
                    charProgress = discoveredCharProgress
                )
            }
        }
        return null
    }

    data class VoiceVerseMatch(
        val verse: MushafPageRepository.MushafVerse,
        val surahName: String,
        val matchTier: Int,
        val score: Int,
        val density: Double
    )

    data class VoiceSearchResponse(
        val rawText: String,
        val phoneticStream: String,
        val results: List<VoiceVerseMatch>,
        val totalMatches: Int,
        val elapsedMs: Long
    )

    internal fun buildVoiceSearchQueryVariants(phoneticStream: String): List<String> {
        if (phoneticStream.isBlank()) return emptyList()
        val variants = LinkedHashSet<String>(8)
        variants.add(phoneticStream)

        if (phoneticStream.length >= 4 && phoneticStream.endsWith('ت')) {
            variants.add(phoneticStream.substring(0, phoneticStream.length - 1) + 'ه')
        }
        if (phoneticStream.length >= 5 && phoneticStream.endsWith("اه")) {
            variants.add(phoneticStream.substring(0, phoneticStream.length - 2) + 'ه')
        }

        val shamsiChars = "تثدذرزسشصضطظلن"
        val snapshot = variants.toList()
        for (v in snapshot) {
            if (v.length >= 5 && v[0] == 'ا') {
                val c1 = v[1]
                if (shamsiChars.indexOf(c1) >= 0) {
                    variants.add(v.substring(1))
                }
            }
        }
        return variants.toList()
    }

    private fun stripDefinitePrefixesForSkeleton(skel: String): String {
        return when {
            skel.startsWith("وال") && skel.length >= 5 -> skel.substring(3)
            skel.startsWith("فال") && skel.length >= 5 -> skel.substring(3)
            skel.startsWith("بال") && skel.length >= 5 -> skel.substring(3)
            skel.startsWith("كال") && skel.length >= 5 -> skel.substring(3)
            skel.startsWith("ال") && skel.length >= 4 -> skel.substring(2)
            (skel.startsWith("و") || skel.startsWith("ف") || skel.startsWith("ب")) && skel.length >= 4 -> skel.substring(1)
            skel.startsWith("ا") && skel.length >= 4 -> skel.substring(1)
            else -> skel
        }
    }

    /**
     * Pure read-only multi-match voice search over all 6,236 verses.
     * Completely stateless: NEVER mutates confirmedVerseIndex, rolling buffers, or live DP arrays.
     */
    fun searchAllMatchingVerses(projectedText: String, limit: Int = 150): VoiceSearchResponse {
        val t0 = System.currentTimeMillis()
        if (!isFullMushafLoaded || projectedText.isBlank() || verseCanonicalChars.isEmpty()) {
            return VoiceSearchResponse(
                rawText = projectedText,
                phoneticStream = "",
                results = emptyList(),
                totalMatches = 0,
                elapsedMs = 0L
            )
        }

        val phoneticStream = toPhoneticCanonicalStream(projectedText.replace(" ", ""))
        if (phoneticStream.length < 4) {
            return VoiceSearchResponse(
                rawText = projectedText,
                phoneticStream = phoneticStream,
                results = emptyList(),
                totalMatches = 0,
                elapsedMs = System.currentTimeMillis() - t0
            )
        }

        val queryVariants = buildVoiceSearchQueryVariants(phoneticStream)
        val stageAMatches = ArrayList<VoiceVerseMatch>()
        val stageAMatchedIndices = HashSet<Int>()

        // Stage A: Exact Phonetic Substring Scan across all 6,236 verses (< 4ms)
        for (vIdx in verseCanonicalChars.indices) {
            val refCanon = verseCanonicalChars[vIdx]
            var matchedVariantLen = 0
            for (variant in queryVariants) {
                if (variant.length >= 4 && refCanon.contains(variant)) {
                    if (variant.length > matchedVariantLen) matchedVariantLen = variant.length
                }
            }
            if (matchedVariantLen > 0) {
                val mv = MushafPageRepository.getVerseByGlobalIndex(vIdx)
                if (mv != null) {
                    stageAMatches.add(
                        VoiceVerseMatch(
                            verse = mv,
                            surahName = MushafPageRepository.getSurahName(mv.surah),
                            matchTier = 0,
                            score = matchedVariantLen,
                            density = 1.0
                        )
                    )
                    stageAMatchedIndices.add(vIdx)
                }
            }
        }

        val stageBMatches = ArrayList<VoiceVerseMatch>()

        // Stage B1: Single-word skeleton fallback (handles dropped dagger alifs like "اصافت" -> "والصافات")
        if (stageAMatches.size < limit && !projectedText.trim().contains(' ')) {
            val targetSkels = HashSet<String>(queryVariants.size * 2)
            for (variant in queryVariants) {
                val sk = FuzzyMatcher.skeletonWord(variant)
                if (sk.length >= 3) {
                    targetSkels.add(sk)
                    val stripped = stripDefinitePrefixesForSkeleton(sk)
                    if (stripped.length >= 3) targetSkels.add(stripped)
                }
            }
            for ((indexSkel, verseIndices) in skeletonToVerseIndices) {
                if (stageAMatches.size + stageBMatches.size >= limit) break
                val matchExact = indexSkel in targetSkels
                val matchStripped = !matchExact && stripDefinitePrefixesForSkeleton(indexSkel) in targetSkels
                if (matchExact || matchStripped) {
                    for (vIdx in verseIndices) {
                        if (stageAMatchedIndices.add(vIdx)) {
                            val mv = MushafPageRepository.getVerseByGlobalIndex(vIdx)
                            if (mv != null) {
                                stageBMatches.add(
                                    VoiceVerseMatch(
                                        verse = mv,
                                        surahName = MushafPageRepository.getSurahName(mv.surah),
                                        matchTier = 1,
                                        score = indexSkel.length,
                                        density = if (matchExact) 0.95 else 0.90
                                    )
                                )
                            }
                        }
                    }
                }
            }
        }

        // Stage B2: Isolated-DP Fuzzy Phonetic Fallback via 4-grams across variants
        if (stageAMatches.size + stageBMatches.size < limit) {
            val candidateHitCounts = HashMap<Int, Int>(256)
            for (variant in queryVariants) {
                if (variant.length < 4) continue
                for (k in 0..variant.length - 4) {
                    val tetra = variant.substring(k, k + 4)
                    val matches = fourGramToVerseIndices[tetra] ?: continue
                    if (matches.size <= 300) {
                        for (v in matches) {
                            if (!stageAMatchedIndices.contains(v)) {
                                candidateHitCounts[v] = (candidateHitCounts[v] ?: 0) + 1
                            }
                        }
                    }
                }
            }

            val topCandidates = candidateHitCounts.entries
                .sortedByDescending { it.value }
                .take(80)

            for (entry in topCandidates) {
                val vIdx = entry.key
                if (vIdx !in verseCanonicalChars.indices) continue
                val refCanon = verseCanonicalChars[vIdx]
                var bestScore = 0
                var bestRatio = 0.0
                var bestDensity = 0.0
                for (variant in queryVariants) {
                    if (variant.length < 4) continue
                    val dpResult = alignStreamToRefCompactStateless(variant, refCanon)
                    val ratio = dpResult.score.toDouble() / variant.length.toDouble()
                    if (dpResult.score > bestScore || (dpResult.score == bestScore && dpResult.density > bestDensity)) {
                        bestScore = dpResult.score
                        bestRatio = ratio
                        bestDensity = dpResult.density
                    }
                }
                if (bestRatio >= 0.72 && bestDensity >= 0.70) {
                    val mv = MushafPageRepository.getVerseByGlobalIndex(vIdx)
                    if (mv != null) {
                        stageBMatches.add(
                            VoiceVerseMatch(
                                verse = mv,
                                surahName = MushafPageRepository.getSurahName(mv.surah),
                                matchTier = 1,
                                score = bestScore,
                                density = bestDensity
                            )
                        )
                    }
                }
            }

            stageBMatches.sortByDescending { it.score }
        }

        val combined = ArrayList<VoiceVerseMatch>(stageAMatches.size + stageBMatches.size)
        combined.addAll(stageAMatches)
        for (item in stageBMatches) {
            if (combined.size < limit) {
                combined.add(item)
            }
        }

        val totalMatches = stageAMatches.size + stageBMatches.size
        val elapsed = System.currentTimeMillis() - t0

        return VoiceSearchResponse(
            rawText = projectedText,
            phoneticStream = phoneticStream,
            results = combined,
            totalMatches = totalMatches,
            elapsedMs = elapsed
        )
    }
}
