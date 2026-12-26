package com.mushafqiyam.asr

/**
 * Projects `tilawa-atomic-v3` (38 tokens) into canonical Arabic text consumed by
 * `QuranVocabularyFilter`, `PrayerSessionManager`, and `QuranSearchEngine`.
 */
object TilawaV3PhonemeProjector {

    const val VOCAB_SIZE = 38
    const val BLANK_ID = 0
    const val WORD_BOUNDARY_ID = 1
    const val FOREIGN_ID = 37

    /** Compact symbol table for IDs 1..37 (`tokenId - 1`). */
    const val COMPACT_TOKENS = "|ءبتثجحخدذرزسشصضطظعغفقكلمنهويںaiuAIU~"

    private val REGEX_LILLAH = Regex("^لiل+Aه[aiu]?$")
    private val REGEX_ALLAH = Regex("^(?:ءa)?ل+Aه[aiu]?$")
    private val REGEX_BILLAH = Regex("^بiل+Aه[aiu]?$")
    private val REGEX_WALLAH = Regex("^وaل+Aه[aiu]?$")
    private val REGEX_FALLAH = Regex("^فaل+Aه[aiu]?$")
    private val REGEX_TALLAH = Regex("^تaل+Aه[aiu]?$")

    fun tokenChar(tokenId: Int): Char? {
        if (tokenId <= BLANK_ID || tokenId >= VOCAB_SIZE) return null
        return COMPACT_TOKENS[tokenId - 1]
    }

    fun project(rawAtomicTokens: String): String {
        if (rawAtomicTokens.isBlank()) return ""

        val rawWords = rawAtomicTokens.split('|')
        val cleanRawWords = ArrayList<String>(rawWords.size)
        val projectedWords = ArrayList<String>(rawWords.size)

        for (rawWord in rawWords) {
            if (rawWord.isEmpty()) continue
            val stripped = if (rawWord.indexOf('~') >= 0) rawWord.replace("~", "") else rawWord
            if (stripped.isEmpty()) continue

            val mappedWord = mapWord(stripped)
            if (mappedWord.isNotEmpty()) {
                cleanRawWords.add(stripped)
                projectedWords.add(mappedWord)
            }
        }

        if (projectedWords.isEmpty()) return ""

        // Only apply cross-word Idgham when the previous raw atomic word ends with a
        // vowelless noon ('ن'), so voweled words like "رaحمAنi|رaحIم" keep their 'ن' and space.
        for (i in 0 until projectedWords.size - 1) {
            val prevRaw = cleanRawWords[i]
            val nextProj = projectedWords[i + 1]
            if (prevRaw.endsWith('ن') && nextProj.isNotEmpty()) {
                val nextFirst = nextProj[0]
                if (nextFirst == 'ر' || nextFirst == 'ل' || nextFirst == 'م' || nextFirst == 'ي' || nextFirst == 'و') {
                    val prevProj = projectedWords[i]
                    if (prevProj.endsWith('ن') && prevProj.length >= 2) {
                        projectedWords[i] = prevProj.substring(0, prevProj.length - 1)
                    }
                }
            }
        }

        var result = projectedWords.joinToString(" ")
        if (result.startsWith("فلحمد") || result.startsWith("ولحمد")) {
            result = result.substring(1)
        }
        return result
    }

    private fun mapWord(rawWord: String): String {
        // Surgical divine-name normalization BEFORE dropping short vowels (distinguishes ءaلAهu -> الله from ءiلAهa -> الاه)
        when {
            REGEX_LILLAH.matches(rawWord) -> return "لله"
            REGEX_ALLAH.matches(rawWord) -> return "الله"
            REGEX_BILLAH.matches(rawWord) -> return "بالله"
            REGEX_WALLAH.matches(rawWord) -> return "والله"
            REGEX_FALLAH.matches(rawWord) -> return "فالله"
            REGEX_TALLAH.matches(rawWord) -> return "تالله"
        }

        val sb = StringBuilder(rawWord.length)
        var lastChar = '\u0000'
        for (i in 0 until rawWord.length) {
            val ch = rawWord[i]
            val mapped = when (ch) {
                'ء' -> 'ا'
                'ں' -> 'ن'
                'A' -> 'ا'
                'I' -> 'ي'
                'U' -> 'و'
                'a', 'i', 'u', '~' -> continue
                else -> ch
            }
            if (mapped == lastChar) {
                val isDoubleLamAllah = mapped == 'ل' && (
                    (sb.length >= 2 && sb[sb.length - 2] == 'ا') ||
                        nextConsonantIsHaa(rawWord, i + 1)
                    )
                if (!isDoubleLamAllah) continue
            }
            sb.append(mapped)
            lastChar = mapped
        }
        return sb.toString()
    }

    private fun nextConsonantIsHaa(word: String, startIndex: Int): Boolean {
        for (j in startIndex until word.length) {
            val c = word[j]
            if (c == 'a' || c == 'i' || c == 'u' || c == 'A' || c == 'I' || c == 'U' || c == '~') {
                continue
            }
            return c == 'ه'
        }
        return false
    }
}
