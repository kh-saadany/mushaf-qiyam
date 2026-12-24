package com.mushafqiyam.search

import android.content.Context
import com.mushafqiyam.AppLogger
import com.mushafqiyam.MushafPageRepository
import java.io.BufferedReader
import java.io.InputStreamReader
import kotlin.system.measureTimeMillis

data class SearchVerseEntry(
    val globalIndex: Int,
    val surah: Int,
    val ayah: Int,
    val page: Int,
    val surahName: String,
    val uthmaniText: String,
    val imlaeiText: String,
    val normalizedImlai: String,
    val normalizedUthmani: String
)

data class SearchResultItem(
    val entry: SearchVerseEntry,
    val matchTier: Int, // 0 = Exact word/boundary match, 1 = Substring match
    val highlightRanges: List<IntRange>
)

data class SearchResponse(
    val query: String,
    val normalizedQuery: String,
    val results: List<SearchResultItem>,
    val totalMatches: Int,
    val elapsedMs: Long
)

object QuranSearchEngine {

    private const val TAG = "QuranSearchEngine"
    private const val IMLAEI_ASSET_FILE = "quran-imlaei.tsv"
    private const val IMLAEI_BASMALLAH = "بسم الله الرحمن الرحيم "

    @Volatile
    private var isIndexed = false

    @Volatile
    private var indexedVerses: Array<SearchVerseEntry> = emptyArray()

    @Volatile
    private var surahAyahToEntryIndex: Map<Int, Int> = emptyMap()

    private val lock = Any()

    val isReady: Boolean
        get() = isIndexed

    internal fun resetForTesting() {
        synchronized(lock) {
            isIndexed = false
            indexedVerses = emptyArray()
            surahAyahToEntryIndex = emptyMap()
        }
    }

    /**
     * Loads the authoritative standard Imla'i verse map extracted from Quran Android (`quran.ar.db`).
     */
    private fun loadImlaiMapFromAssets(context: Context): Map<Int, String> {
        val map = HashMap<Int, String>(6236)
        try {
            context.assets.open(IMLAEI_ASSET_FILE).use { inputStream ->
                BufferedReader(InputStreamReader(inputStream, Charsets.UTF_8)).use { reader ->
                    var line = reader.readLine()
                    while (line != null) {
                        val t1 = line.indexOf('\t')
                        if (t1 > 0) {
                            val t2 = line.indexOf('\t', t1 + 1)
                            if (t2 > t1) {
                                val surah = line.substring(0, t1).toIntOrNull()
                                val ayah = line.substring(t1 + 1, t2).toIntOrNull()
                                if (surah != null && ayah != null) {
                                    map[surah * 1000 + ayah] = line.substring(t2 + 1)
                                }
                            }
                        }
                        line = reader.readLine()
                    }
                }
            }
            AppLogger.i(TAG, "Loaded ${map.size} authoritative Imla'i verses from $IMLAEI_ASSET_FILE")
        } catch (t: Throwable) {
            AppLogger.w(TAG, "Could not load $IMLAEI_ASSET_FILE, falling back to heuristic Imla'i normalization: ${t.message}")
        }
        return map
    }

    /**
     * Lazy, thread-safe single-pass indexer of all 6,236 verses.
     * Uses the authoritative Quran Android Imla'i dataset when context/overrides are supplied,
     * falling back to Uthmani-to-Imla'i normalization for isolated unit tests.
     */
    fun ensureIndexed(
        verses: List<MushafPageRepository.MushafVerse>,
        context: Context? = null,
        imlaeiOverrides: Map<Int, String> = emptyMap()
    ) {
        if (isIndexed) return
        synchronized(lock) {
            if (isIndexed) return
            val imlaeiMap = when {
                imlaeiOverrides.isNotEmpty() -> imlaeiOverrides
                context != null -> loadImlaiMapFromAssets(context)
                else -> emptyMap()
            }
            val indexMap = HashMap<Int, Int>(verses.size)
            val array = Array(verses.size) { i ->
                val v = verses[i]
                val sName = MushafPageRepository.getSurahName(v.surah)
                val key = v.surah * 1000 + v.ayah
                val imlaeiRaw = imlaeiMap[key].orEmpty()
                val imlaiNorm = if (imlaeiRaw.isNotBlank()) {
                    normalizeQuery(imlaeiRaw)
                } else {
                    normalizeImlaiFromUthmani(v.text)
                }
                val uthmaniNorm = normalizeUthmaniClean(v.cleanText)
                indexMap[key] = i
                SearchVerseEntry(
                    globalIndex = v.globalIndex,
                    surah = v.surah,
                    ayah = v.ayah,
                    page = v.page,
                    surahName = sName,
                    uthmaniText = v.text,
                    imlaeiText = imlaeiRaw,
                    normalizedImlai = imlaiNorm,
                    normalizedUthmani = uthmaniNorm
                )
            }
            surahAyahToEntryIndex = indexMap
            indexedVerses = array
            isIndexed = true
        }
    }

    /**
     * Returns a clean Imla'i snippet (first [maxWords] words, without Basmalah prefix on ayah 1
     * for non-Fatihah/non-Tawbah surahs) for storing clean recent search history from voice selections.
     */
    fun getCleanSnippetForVerse(surah: Int, ayah: Int, maxWords: Int = 4): String {
        if (!isIndexed) return ""
        val idx = surahAyahToEntryIndex[surah * 1000 + ayah] ?: return ""
        val entry = indexedVerses.getOrNull(idx) ?: return ""
        var base = entry.imlaeiText.ifBlank { normalizeUthmaniClean(entry.uthmaniText) }.trim()
        if (surah != 1 && surah != 9 && ayah == 1 && base.startsWith(IMLAEI_BASMALLAH)) {
            base = base.removePrefix(IMLAEI_BASMALLAH).trim()
        }
        val words = base.split(' ').filter { it.isNotBlank() }
        return words.take(maxWords).joinToString(" ")
    }

    private fun normalizeArabicChar(ch: Char): Char = when (ch) {
        'أ', 'إ', 'آ', 'ٱ', 'ء' -> 'ا'
        'ة' -> 'ه'
        'ى', 'ي', 'ئ' -> 'ي'
        'ؤ' -> 'و'
        ' ', '\t', '\n', '\r' -> ' '
        else -> ch
    }

    /**
     * Normalizes keyboard user input and clean Imla'i text for search matching.
     * Preserves Muqattaat letters (الم, طه, يس) literally.
     */
    fun normalizeQuery(raw: String): String {
        if (raw.isBlank()) return ""
        val sb = StringBuilder(raw.length)
        var lastSpace = false

        for (i in 0 until raw.length) {
            val ch = raw[i]

            // Skip Tashkeel, dagger alef (preserves Muqattaat like طٰهٰ -> طه, يـٰسٓ -> يس),
            // Tatweel, punctuation, and BOM
            if (isTashkeelOrPunctuation(ch)) continue

            val normalized = normalizeArabicChar(ch)

            if (normalized == ' ') {
                if (!lastSpace && sb.isNotEmpty()) {
                    sb.append(' ')
                    lastSpace = true
                }
            } else {
                sb.append(normalized)
                lastSpace = false
            }
        }
        return sb.toString().trim()
    }

    /**
     * Normalizes Uthmani diacritized text into standard modern Imla'i spelling:
     * - وٰ -> ا (الصلوة -> الصلاة)
     * - ىٰ -> ي (موسىٰ -> موسي)
     * - ٰ -> ا (الصرٰط -> الصراط)
     * - Unifies Hamzas and Alef variants.
     */
    fun normalizeImlaiFromUthmani(textWithTashkeel: String): String {
        if (textWithTashkeel.isBlank()) return ""
        val sb = StringBuilder(textWithTashkeel.length)
        var lastSpace = false
        val len = textWithTashkeel.length

        var i = 0
        while (i < len) {
            val ch = textWithTashkeel[i]

            // Check digraphs with dagger alef: وٰ or ىٰ
            if (ch == 'و' || ch == 'ى') {
                // Look ahead skipping intermediate harakat for dagger alef \u0670
                var j = i + 1
                while (j < len && isDiacriticOnly(textWithTashkeel[j])) {
                    if (textWithTashkeel[j] == '\u0670') break
                    j++
                }
                if (j < len && textWithTashkeel[j] == '\u0670') {
                    if (ch == 'و') {
                        sb.append('ا')
                    } else {
                        sb.append('ي')
                    }
                    lastSpace = false
                    i = j + 1
                    continue
                }
            }

            if (ch == 'ء') {
                var j = i + 1
                while (j < len && isDiacriticOnly(textWithTashkeel[j])) {
                    j++
                }
                if (j < len && textWithTashkeel[j] == 'ا') {
                    sb.append('ا')
                    lastSpace = false
                    i = j + 1
                    continue
                }
            }

            if (ch == '\u0670') {
                sb.append('ا')
                lastSpace = false
                i++
                continue
            }

            if (isTashkeelOrPunctuation(ch)) {
                i++
                continue
            }

            val mapped = normalizeArabicChar(ch)

            if (mapped == ' ') {
                if (!lastSpace && sb.isNotEmpty()) {
                    sb.append(' ')
                    lastSpace = true
                }
            } else {
                sb.append(mapped)
                lastSpace = false
            }
            i++
        }
        return sb.toString().trim()
    }

    /**
     * Normalizes cleanText (Uthmani without dagger alefs):
     * Preserves standard words where dagger alef is not typed: الرحمن, ذلك, هذا, طه, يس, الم.
     */
    fun normalizeUthmaniClean(cleanText: String): String {
        if (cleanText.isBlank()) return ""
        val sb = StringBuilder(cleanText.length)
        var lastSpace = false

        for (i in 0 until cleanText.length) {
            val ch = cleanText[i]
            if (isTashkeelOrPunctuation(ch)) continue

            val mapped = normalizeArabicChar(ch)

            if (mapped == ' ') {
                if (!lastSpace && sb.isNotEmpty()) {
                    sb.append(' ')
                    lastSpace = true
                }
            } else {
                sb.append(mapped)
                lastSpace = false
            }
        }
        return sb.toString().trim()
    }

    /**
     * Executes fast offline search over all 6,236 indexed verses.
     * Returns matching verses ranked by MatchTier (Word Boundary Tier 0 before Substring Tier 1)
     * and ordered by globalIndex ASC within each tier.
     */
    fun search(rawQuery: String, limit: Int = 150): SearchResponse {
        val q = normalizeQuery(rawQuery)
        if (q.length < 2 || !isIndexed) {
            return SearchResponse(
                query = rawQuery,
                normalizedQuery = q,
                results = emptyList(),
                totalMatches = 0,
                elapsedMs = 0L
            )
        }

        val tier0Entries = ArrayList<SearchVerseEntry>()
        val tier1Entries = ArrayList<SearchVerseEntry>()
        var totalMatches = 0

        val combined = ArrayList<SearchResultItem>()
        val elapsed = measureTimeMillis {
            val verses = indexedVerses
            for (i in 0 until verses.size) {
                val entry = verses[i]
                val tier = matchTier(entry, q)
                if (tier >= 0) {
                    totalMatches++
                    if (tier == 0) {
                        tier0Entries.add(entry)
                    } else {
                        tier1Entries.add(entry)
                    }
                }
            }

            val cap = limit.coerceAtMost(totalMatches)
            for (entry in tier0Entries) {
                if (combined.size >= cap) break
                combined.add(buildResultItem(entry, 0, q))
            }
            for (entry in tier1Entries) {
                if (combined.size >= cap) break
                combined.add(buildResultItem(entry, 1, q))
            }
        }

        return SearchResponse(
            query = rawQuery,
            normalizedQuery = q,
            results = combined,
            totalMatches = totalMatches,
            elapsedMs = elapsed
        )
    }

    private fun buildResultItem(entry: SearchVerseEntry, tier: Int, normalizedQuery: String): SearchResultItem {
        var highlights = findUthmaniHighlightRanges(entry.uthmaniText, normalizedQuery)
        if (highlights.isEmpty() && entry.imlaeiText.isNotBlank()) {
            highlights = findUthmaniHighlightRangesViaImlai(entry.uthmaniText, entry.imlaeiText, normalizedQuery)
        }
        return SearchResultItem(
            entry = entry,
            matchTier = tier,
            highlightRanges = highlights
        )
    }

    /**
     * Determines whether verse matches query:
     * Returns 0 for exact word/phrase boundary match,
     * Returns 1 for substring match,
     * Returns -1 for no match.
     */
    private fun matchTier(entry: SearchVerseEntry, q: String): Int {
        // Check normalizedImlai first
        val imlai = entry.normalizedImlai
        if (isWordBoundaryMatch(imlai, q)) return 0

        // Check normalizedUthmani
        val uthmani = entry.normalizedUthmani
        if (isWordBoundaryMatch(uthmani, q)) return 0

        if (imlai.contains(q) || uthmani.contains(q)) return 1

        return -1
    }

    private fun isWordBoundaryMatch(text: String, q: String): Boolean {
        if (text == q) return true
        if (text.startsWith("$q ")) return true
        if (text.endsWith(" $q")) return true
        if (text.contains(" $q ")) return true
        return false
    }

    /**
     * Maps match locations back to Uthmani diacritized text to highlight exact character spans
     * without stripping or corrupting Tashkeel or connecting letters.
     */
    fun findUthmaniHighlightRanges(uthmaniText: String, normalizedQuery: String): List<IntRange> {
        if (uthmaniText.isBlank() || normalizedQuery.isBlank()) return emptyList()

        // Build a mapping from normalized character index to Uthmani character index
        val uthmaniIndices = ArrayList<Int>(uthmaniText.length)
        val normBuilder = StringBuilder(uthmaniText.length)

        var i = 0
        val len = uthmaniText.length
        while (i < len) {
            val ch = uthmaniText[i]

            // Check dagger alef digraphs: وٰ or ىٰ
            if (ch == 'و' || ch == 'ى') {
                var j = i + 1
                while (j < len && isDiacriticOnly(uthmaniText[j])) {
                    if (uthmaniText[j] == '\u0670') break
                    j++
                }
                if (j < len && uthmaniText[j] == '\u0670') {
                    uthmaniIndices.add(i)
                    normBuilder.append(if (ch == 'و') 'ا' else 'ي')
                    i = j + 1
                    continue
                }
            }

            if (ch == '\u0670') {
                uthmaniIndices.add(i)
                normBuilder.append('ا')
                i++
                continue
            }

            if (isTashkeelOrPunctuation(ch)) {
                i++
                continue
            }

            val mapped = normalizeArabicChar(ch)

            uthmaniIndices.add(i)
            normBuilder.append(mapped)
            i++
        }

        val mappedNorm = normBuilder.toString()
        val query = normalizedQuery
        val ranges = ArrayList<IntRange>()

        var searchIndex = 0
        while (searchIndex <= mappedNorm.length - query.length) {
            val matchPos = mappedNorm.indexOf(query, searchIndex)
            if (matchPos < 0) break

            val matchEndPos = matchPos + query.length - 1
            if (matchPos < uthmaniIndices.size && matchEndPos < uthmaniIndices.size) {
                val uthmaniStart = uthmaniIndices[matchPos]
                var uthmaniEnd = uthmaniIndices[matchEndPos]

                // Extend uthmaniEnd to include any trailing diacritics attached to the last letter
                while (uthmaniEnd + 1 < len && isDiacriticOnly(uthmaniText[uthmaniEnd + 1])) {
                    uthmaniEnd++
                }

                ranges.add(uthmaniStart..uthmaniEnd)
            }
            searchIndex = matchPos + query.length
        }

        return ranges
    }

    private data class WordToken(
        val start: Int,
        val endInclusive: Int,
        val norm: String
    )

    /**
     * Fallback highlighter when an Imla'i query (e.g. "الليل", "داوود", "يا أيها", "إبراهيم")
     * differs structurally from Uthmani orthography (e.g. "ٱلَّيْلِ", "دَاوُۥدُ", "يٰٓأَيُّهَا", "إِبْرَٰهِۦمَ").
     * Aligns matched words in [imlaeiText] monotonically back to [uthmaniText] tokens.
     */
    fun findUthmaniHighlightRangesViaImlai(
        uthmaniText: String,
        imlaeiText: String,
        normalizedQuery: String
    ): List<IntRange> {
        if (uthmaniText.isBlank() || imlaeiText.isBlank() || normalizedQuery.isBlank()) return emptyList()

        val uWords = tokenizeWords(uthmaniText, uthmaniAlignMode = true)
        val iWords = tokenizeWords(imlaeiText, uthmaniAlignMode = false)
        if (uWords.isEmpty() || iWords.isEmpty()) return emptyList()

        val iJoined = iWords.joinToString(" ") { it.norm }
        if (!iJoined.contains(normalizedQuery)) return emptyList()

        val mapping = alignImlaiToUthmaniWords(uWords, iWords)
        val matchedUthmaniIndices = LinkedHashSet<Int>()

        // Precompute word start..end offsets inside iJoined
        val wordStarts = IntArray(iWords.size)
        val wordEnds = IntArray(iWords.size)
        var cursor = 0
        for (idx in iWords.indices) {
            wordStarts[idx] = cursor
            wordEnds[idx] = cursor + iWords[idx].norm.length
            cursor = wordEnds[idx] + 1
        }

        var searchPos = 0
        while (searchPos <= iJoined.length - normalizedQuery.length) {
            val matchStart = iJoined.indexOf(normalizedQuery, searchPos)
            if (matchStart < 0) break
            val matchEnd = matchStart + normalizedQuery.length

            for (idx in iWords.indices) {
                if (wordEnds[idx] > matchStart && wordStarts[idx] < matchEnd) {
                    val uIdx = mapping[idx]
                    if (uIdx in uWords.indices) {
                        matchedUthmaniIndices.add(uIdx)
                    }
                }
            }
            searchPos = matchStart + normalizedQuery.length
        }

        if (matchedUthmaniIndices.isEmpty()) return emptyList()
        return matchedUthmaniIndices.sorted().map { uIdx ->
            uWords[uIdx].start..uWords[uIdx].endInclusive
        }
    }

    private fun tokenizeWords(text: String, uthmaniAlignMode: Boolean): List<WordToken> {
        val tokens = ArrayList<WordToken>()
        val len = text.length
        var i = 0
        while (i < len) {
            while (i < len && text[i].isWhitespace()) i++
            if (i >= len) break
            val start = i
            while (i < len && !text[i].isWhitespace()) i++
            val end = i - 1
            val rawTok = text.substring(start, i)
            if (!isPauseOrAnnotationToken(rawTok)) {
                val norm = if (uthmaniAlignMode) normalizeUthmaniWordForAlignment(rawTok) else normalizeQuery(rawTok)
                if (norm.isNotEmpty()) {
                    // Trim leading BOM from highlight start if present
                    val adjStart = if (text[start] == '\uFEFF' && start < end) start + 1 else start
                    tokens.add(WordToken(adjStart, end, norm))
                }
            }
        }
        return tokens
    }

    private fun normalizeUthmaniWordForAlignment(word: String): String {
        val sb = StringBuilder(word.length)
        var i = 0
        val len = word.length
        while (i < len) {
            val ch = word[i]
            if (ch == 'و' || ch == 'ى') {
                var j = i + 1
                while (j < len && isDiacriticOnly(word[j])) {
                    if (word[j] == '\u0670') break
                    j++
                }
                if (j < len && word[j] == '\u0670') {
                    sb.append(if (ch == 'و') 'ا' else 'ي')
                    i = j + 1
                    continue
                }
            }
            when (ch) {
                '\u0670' -> sb.append('ا')
                '\u06E5' -> sb.append('و')
                '\u06E6', '\u06E7' -> sb.append('ي')
                else -> if (!isTashkeelOrPunctuation(ch)) {
                    val mapped = normalizeArabicChar(ch)
                    if (mapped != ' ') sb.append(mapped)
                }
            }
            i++
        }
        return sb.toString()
    }

    private fun alignImlaiToUthmaniWords(uWords: List<WordToken>, iWords: List<WordToken>): IntArray {
        val n = uWords.size
        val m = iWords.size
        val mapping = IntArray(m) { -1 }
        if (n == m) {
            for (idx in 0 until m) mapping[idx] = idx
            return mapping
        }

        var ui = 0
        var ii = 0
        while (ii < m && ui < n) {
            val un = uWords[ui].norm
            val inw = iWords[ii].norm
            if (un == inw) {
                mapping[ii] = ui
                ui++; ii++
            } else if (ii + 1 < m && un == inw + iWords[ii + 1].norm) {
                mapping[ii] = ui
                mapping[ii + 1] = ui
                ui++; ii += 2
            } else if (ui + 1 < n && un + uWords[ui + 1].norm == inw) {
                mapping[ii] = ui
                ui += 2; ii++
            } else if (ii + 1 < m && ui + 1 < n && uWords[ui + 1].norm == iWords[ii + 1].norm) {
                mapping[ii] = ui
                ui++; ii++
            } else if (ii + 2 < m && ui + 1 < n && uWords[ui + 1].norm == iWords[ii + 2].norm) {
                mapping[ii] = ui
                mapping[ii + 1] = ui
                ui++; ii += 2
            } else if (ui + 2 < n && ii + 1 < m && uWords[ui + 2].norm == iWords[ii + 1].norm) {
                mapping[ii] = ui
                ui += 2; ii++
            } else {
                mapping[ii] = ui
                ui++; ii++
            }
        }
        while (ii < m && n > 0) {
            mapping[ii] = n - 1
            ii++
        }
        return mapping
    }

    private fun isPauseOrAnnotationToken(token: String): Boolean {
        if (token.isEmpty()) return true
        for (ch in token) {
            if (!isTashkeelOrPunctuation(ch) && ch != '\u06DE' && ch != '\u06E9') {
                return false
            }
        }
        return true
    }

    private fun isDiacriticOnly(ch: Char): Boolean {
        return (ch in '\u064B'..'\u065F') || // Harakat: Fatha, Damma, Kasra, Shadda, Sukun
                (ch in '\u0610'..'\u061A') || // Quranic auxiliary annotations
                (ch in '\u06D6'..'\u06ED') || // Quranic pause marks and small letters
                ch == '\u0640' ||              // Tatweel
                ch == '\u0670'                // Dagger alef
    }

    private fun isTashkeelOrPunctuation(ch: Char): Boolean {
        if (isDiacriticOnly(ch)) return true
        return ch in listOf('،', '؛', '؟', '!', '.', ':', '«', '»', '(', ')', '[', ']', '{', '}', '—', '-', '\uFEFF')
    }
}
