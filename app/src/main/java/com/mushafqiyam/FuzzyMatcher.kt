package com.mushafqiyam

import kotlin.math.max

object FuzzyMatcher {

    private val MUQATTAAT_MAP = mapOf(
        "الم" to "الف لام ميم",
        "المص" to "الف لام ميم صاد",
        "الر" to "الف لام را",
        "المر" to "الف لام ميم را",
        "كهيعص" to "كاف ها يا عين صاد",
        "طه" to "طا ها",
        "طسم" to "طا سين ميم",
        "طس" to "طا سين",
        "يس" to "يا سين",
        "ص" to "صاد",
        "حم" to "حا ميم",
        "عسق" to "عين سين قاف",
        "ق" to "قاف",
        "ن" to "نون"
    )

    private fun isRemovableDiacritic(ch: Char): Boolean {
        return (ch in '\u064B'..'\u065F') ||
            (ch in '\u0617'..'\u061A') ||
            (ch in '\u06D6'..'\u06ED') ||
            ch == '\u0670' ||
            ch == '\uFEFF'
    }

    /**
     * Expands Quranic disjointed letters (الحروف المقطعة) into their spoken phonetic word forms.
     * e.g., "الم" -> "الف لام ميم", "الر" -> "الف لام را", "حم" -> "حا ميم".
     * Fast path avoids splitting when no standalone short/Muqattaat word can exist.
     */
    fun expandMuqattaat(text: String): String {
        if (text.isBlank()) return text
        var mayContainCandidate = false
        var tokenLen = 0
        for (i in 0 until text.length) {
            val c = text[i]
            if (c == ' ') {
                if (tokenLen in 1..5) {
                    mayContainCandidate = true
                    break
                }
                tokenLen = 0
            } else {
                tokenLen++
            }
        }
        if (tokenLen in 1..5) mayContainCandidate = true
        if (!mayContainCandidate) return text

        var hasMuqattaat = false
        for (k in MUQATTAAT_MAP.keys) {
            if (text.contains(k)) {
                hasMuqattaat = true
                break
            }
        }
        if (!hasMuqattaat) return text

        val words = text.split(' ')
        var modified = false
        val sb = StringBuilder(text.length + 16)
        for (idx in words.indices) {
            val w = words[idx]
            val exp = MUQATTAAT_MAP[w.trim()]
            if (idx > 0) sb.append(' ')
            if (exp != null) {
                modified = true
                sb.append(exp)
            } else {
                sb.append(w)
            }
        }
        return if (modified) sb.toString() else text
    }

    /**
     * Single-pass zero-Regex Arabic normalizer across both Uthmani and Imla'i scripts:
     * - Removes BOM, Tashkeel (diacritics), dagger alef, and Quranic tajweed/pause marks
     * - Expands Quranic disjointed letters (الم -> الف لام ميم)
     * - Normalizes Alef/Hamza forms (أ, إ, آ, ٱ, ء -> ا, ؤ -> و, ئ -> ي)
     * - Normalizes Taa Marbouta (ة -> ه) and Alef Maqsura (ى -> ي)
     */
    fun normalizeArabic(text: String): String {
        if (text.isBlank()) return ""

        // Pass 1: Strip diacritics & BOM without Regex allocations
        val strippedBuilder = StringBuilder(text.length)
        for (i in 0 until text.length) {
            val ch = text[i]
            if (!isRemovableDiacritic(ch)) {
                strippedBuilder.append(ch)
            }
        }
        if (strippedBuilder.isEmpty()) return ""

        val expanded = expandMuqattaat(strippedBuilder.toString())

        // Pass 2: Map Arabic character variants, strip non-Arabic chars, and collapse whitespace
        val out = StringBuilder(expanded.length)
        var lastWasSpace = true
        for (i in 0 until expanded.length) {
            val raw = expanded[i]
            if (raw.isWhitespace()) {
                if (!lastWasSpace && out.isNotEmpty()) {
                    out.append(' ')
                    lastWasSpace = true
                }
                continue
            }
            val mapped = when (raw) {
                'إ', 'أ', 'آ', 'ٱ', 'ء' -> 'ا'
                'ؤ' -> 'و'
                'ئ', 'ى' -> 'ي'
                'ة' -> 'ه'
                else -> raw
            }
            if (mapped in '\u0621'..'\u064A') {
                out.append(mapped)
                lastWasSpace = false
            }
        }
        if (out.isNotEmpty() && out[out.length - 1] == ' ') {
            out.setLength(out.length - 1)
        }
        return out.toString()
    }

    /**
     * Produces an orthography-agnostic skeleton of a normalized Arabic word to bridge
     * Uthmani (dagger-alif omitted in cleanText, e.g. العلمين, الصرط, الكتب, الصلوه)
     * and Imla'i ASR output (العالمين, الصراط, الكتاب, الصلاه).
     */
    fun skeletonWord(word: String): String {
        if (word.length <= 2) return word
        var w = word
        if (w.endsWith("وه") && w.length >= 4) {
            w = w.substring(0, w.length - 2) + "اه"
        }
        val prefixLen = when {
            w.startsWith("وال") || w.startsWith("فال") || w.startsWith("بال") || w.startsWith("كال") -> 3
            w.startsWith("ال") || w.startsWith("لل") -> 2
            else -> 1
        }
        if (w.length <= prefixLen + 1) return w
        val sb = StringBuilder(w.length)
        sb.append(w, 0, prefixLen)
        for (i in prefixLen until w.length) {
            val ch = w[i]
            if (ch != 'ا') {
                sb.append(ch)
            }
        }
        return if (sb.length >= 2) sb.toString() else w
    }

    /**
     * Compares two normalized Arabic words, accounting for both exact Levenshtein similarity
     * and Uthmani/Imla'i skeleton equivalence (e.g. العالمين == العلمين, الصراط == الصرط).
     */
    fun wordSimilarity(s1: String, s2: String): Double {
        if (s1 == s2) return 1.0
        val directSim = normalizedLevenshtein(s1, s2)
        if (directSim >= 0.92) return directSim
        val sk1 = skeletonWord(s1)
        val sk2 = skeletonWord(s2)
        if (sk1 == sk2 && sk1.length >= 2) return 0.98
        val skelSim = normalizedLevenshtein(sk1, sk2) * 0.96
        return max(directSim, skelSim)
    }

    fun normalizedLevenshtein(s1: String, s2: String): Double {
        val maxLen = max(s1.length, s2.length)
        if (maxLen == 0) return 1.0
        val dist = levenshteinDistance(s1, s2)
        return 1.0 - (dist.toDouble() / maxLen.toDouble())
    }

    private fun levenshteinDistance(lhs: CharSequence, rhs: CharSequence): Int {
        val len0 = lhs.length + 1
        val len1 = rhs.length + 1
        var cost = IntArray(len0)
        var newCost = IntArray(len0)

        for (i in 0 until len0) cost[i] = i

        for (j in 1 until len1) {
            newCost[0] = j
            for (i in 1 until len0) {
                val match = if (lhs[i - 1] == rhs[j - 1]) 0 else 1
                val costReplace = cost[i - 1] + match
                val costInsert = cost[i] + 1
                val costDelete = newCost[i - 1] + 1
                newCost[i] = minOf(costInsert, costDelete, costReplace)
            }
            val swap = cost
            cost = newCost
            newCost = swap
        }
        return cost[len0 - 1]
    }
}
