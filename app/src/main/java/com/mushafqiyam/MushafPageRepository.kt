package com.mushafqiyam

import android.app.ActivityManager
import android.content.Context
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.Locale

/**
 * MushafPageRepository: Manages the 604 Mushaf pages, 6,236 verses,
 * 13,766 normalized ayah highlight bounding boxes, and local device storage
 * of page images (extracted on [full] install, reused on [lite] updates).
 */
object MushafPageRepository {

    private const val TAG = "MushafRepo"
    private const val REF_WIDTH = 1200f
    private const val REF_HEIGHT = 1941f
    private const val PAGES_DIR_NAME = "mushaf_pages"
    private const val EXTRACTION_MARKER = ".extracted_v1"

    private const val CLEAN_BASMALAH_PREFIX = "بسم الله الرحمن الرحيم "
    private const val UTHMANI_BASMALAH_PREFIX = "بِسْمِ ٱللَّهِ ٱلرَّحْمَٰنِ ٱلرَّحِيمِ "

    data class MushafVerse(
        val page: Int,
        val surah: Int,
        val surahName: String,
        val ayah: Int,
        val text: String,
        val cleanText: String,
        val globalIndex: Int
    )

    data class AyahBoundingBox(
        val surah: Int,
        val ayah: Int,
        val normLeft: Float,
        val normTop: Float,
        val normRight: Float,
        val normBottom: Float
    )

    data class PageLine(
        val lineNumber: Int,
        val normTop: Float,
        val normBottom: Float,
        val boxes: List<AyahBoundingBox>
    )

    data class SurahInfo(
        val number: Int,
        val name: String,
        val startPage: Int,
        val verseCount: Int
    )

    @Volatile
    var isMetadataInitialized: Boolean = false
        private set

    @Volatile
    var isReaderAssetsInitialized: Boolean = false
        private set

    val isInitialized: Boolean
        get() = isMetadataInitialized && isReaderAssetsInitialized

    private val pagesVerses = HashMap<Int, List<MushafVerse>>(604)
    private val pagesBoxes = HashMap<Int, List<AyahBoundingBox>>(604)
    private val pagesLines = HashMap<Int, List<PageLine>>(604)
    private val allVersesList = ArrayList<MushafVerse>(6236)
    private val verseKeyToGlobalIndex = HashMap<Int, Int>(6236)
    private val surahInfoList = ArrayList<SurahInfo>(114)

    // Adaptive decoded page cache: 2 pages (~18.6 MB) on phones / low-RAM devices,
    // 4 pages (~37.2 MB) on tablets (>= 600dp) to support two-page spreads smoothly.
    private var bitmapCache = LruCache<Int, ImageBitmap>(2)

    @Synchronized
    fun configureBitmapCacheForDevice(context: Context) {
        val swDp = context.resources.configuration.smallestScreenWidthDp
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        val isLowRam = am?.isLowRamDevice == true
        val targetPages = if (swDp >= 600 && !isLowRam) 4 else 2
        synchronized(bitmapCache) {
            bitmapCache.resize(targetPages)
        }
    }

    /**
     * Fast, lightweight initialization (< 10ms) loading only verse and page metadata.
     * Safe for Welcome Screen, Search indexing, and Bookmarks.
     */
    @Synchronized
    fun initMetadataLight(context: Context): Boolean {
        if (isMetadataInitialized) return true
        return try {
            loadQuranPagesMetadata(context)
            isMetadataInitialized = true
            AppLogger.i(TAG, "Light metadata initialized: ${pagesVerses.size} pages, ${allVersesList.size} verses.")
            true
        } catch (e: Exception) {
            AppLogger.e(TAG, "Failed to initialize light metadata: ${e.message}")
            false
        }
    }

    /**
     * Full reader initialization: loads 13,766 ayah bounding boxes, line groups,
     * and ensures page PNG assets are extracted. Called only when entering recitation/reading.
     */
    @Synchronized
    fun initReaderAssets(context: Context, onProgress: ((String) -> Unit)? = null): Boolean {
        try {
            if (!isMetadataInitialized) {
                initMetadataLight(context)
            }
            if (!isReaderAssetsInitialized) {
                onProgress?.invoke("⏳ جاري تحميل إحداثيات التظليل وصفحات المصحف...")
                loadAyahBoxesMetadata(context)
                extractBundledPagesIfNeeded(context, onProgress)
                isReaderAssetsInitialized = true
                AppLogger.i(TAG, "Reader assets initialized: ${pagesBoxes.values.sumOf { it.size }} highlight boxes.")
            }
            return true
        } catch (e: Exception) {
            AppLogger.e(TAG, "Failed to initialize reader assets: ${e.message}")
            return false
        }
    }

    private fun loadQuranPagesMetadata(context: Context) {
        pagesVerses.clear()
        allVersesList.clear()
        verseKeyToGlobalIndex.clear()
        surahInfoList.clear()

        // 1. Load quran-pages.json
        val pagesJsonStr = context.assets.open("quran-pages.json").bufferedReader(Charsets.UTF_8).use { it.readText() }
        val pagesArray = JSONArray(pagesJsonStr)

        val surahStartPage = HashMap<Int, Int>()
        val surahNames = HashMap<Int, String>()
        val surahCounts = HashMap<Int, Int>()

        var globalIdx = 0
        for (i in 0 until pagesArray.length()) {
            val pageObj = pagesArray.getJSONObject(i)
            val pageNum = pageObj.getInt("page")
            val versesArr = pageObj.getJSONArray("verses")
            val verseList = ArrayList<MushafVerse>(versesArr.length())

            for (j in 0 until versesArr.length()) {
                val vObj = versesArr.getJSONObject(j)
                val surah = vObj.getInt("surah")
                val surahName = vObj.getString("surahName").replace("\uFEFF", "").trim()
                val ayah = vObj.getInt("ayah")
                var text = vObj.getString("text").replace("\uFEFF", "").trim()
                var cleanText = vObj.getString("cleanText").replace("\uFEFF", "").trim()

                // Strip prepended Basmalah on surahs 2..114 ayah 1 so verse tokens match the Mushaf highlight boxes
                if (surah > 1 && ayah == 1) {
                    if (cleanText.startsWith(CLEAN_BASMALAH_PREFIX)) {
                        cleanText = cleanText.substring(CLEAN_BASMALAH_PREFIX.length).trim()
                    }
                    if (text.startsWith(UTHMANI_BASMALAH_PREFIX)) {
                        text = text.substring(UTHMANI_BASMALAH_PREFIX.length).trim()
                    }
                }

                val currentGlobalIdx = globalIdx++
                val mv = MushafVerse(
                    page = pageNum,
                    surah = surah,
                    surahName = surahName,
                    ayah = ayah,
                    text = text,
                    cleanText = cleanText,
                    globalIndex = currentGlobalIdx
                )
                verseList.add(mv)
                allVersesList.add(mv)
                verseKeyToGlobalIndex[surah * 1000 + ayah] = currentGlobalIdx

                if (!surahStartPage.containsKey(surah)) {
                    surahStartPage[surah] = pageNum
                    surahNames[surah] = surahName
                }
                val currentMax = surahCounts[surah] ?: 0
                if (ayah > currentMax) {
                    surahCounts[surah] = ayah
                }
            }
            pagesVerses[pageNum] = verseList
        }

        for (s in 1..114) {
            surahInfoList.add(
                SurahInfo(
                    number = s,
                    name = surahNames[s] ?: "سورة $s",
                    startPage = surahStartPage[s] ?: 1,
                    verseCount = surahCounts[s] ?: 0
                )
            )
        }
    }

    private fun loadAyahBoxesMetadata(context: Context) {
        pagesBoxes.clear()
        pagesLines.clear()

        // 2. Load ayah-boxes.json
        val boxesJsonStr = context.assets.open("ayah-boxes.json").bufferedReader(Charsets.UTF_8).use { it.readText() }
        val boxesRoot = JSONObject(boxesJsonStr)
        val keys = boxesRoot.keys()
        while (keys.hasNext()) {
            val key = keys.next()
            val pageNum = key.toIntOrNull() ?: continue
            val arr = boxesRoot.getJSONArray(key)
            val boxList = ArrayList<AyahBoundingBox>(arr.length())
            for (i in 0 until arr.length()) {
                val item = arr.getJSONArray(i)
                val surah = item.getInt(0)
                val ayah = item.getInt(1)
                val minX = item.getInt(2)
                val minY = item.getInt(3)
                val maxX = item.getInt(4)
                val maxY = item.getInt(5)

                boxList.add(
                    AyahBoundingBox(
                        surah = surah,
                        ayah = ayah,
                        normLeft = (minX / REF_WIDTH).coerceIn(0f, 1f),
                        normTop = (minY / REF_HEIGHT).coerceIn(0f, 1f),
                        normRight = (maxX / REF_WIDTH).coerceIn(0f, 1f),
                        normBottom = (maxY / REF_HEIGHT).coerceIn(0f, 1f)
                    )
                )
            }
            pagesBoxes[pageNum] = boxList

            // Group boxes on this page into vertical line bands (standard 15 lines in Madani Mushaf)
            val lineGroups = ArrayList<LineAccumulator>()
            for (box in boxList) {
                val midY = (box.normTop + box.normBottom) / 2f
                val tolerance = 35f / REF_HEIGHT // ~0.018 in normalized coords
                val existing = lineGroups.firstOrNull { kotlin.math.abs(it.midY - midY) < tolerance }
                if (existing != null) {
                    existing.boxes.add(box)
                } else {
                    val acc = LineAccumulator(midY)
                    acc.boxes.add(box)
                    lineGroups.add(acc)
                }
            }
            lineGroups.sortBy { it.midY }
            val pageLinesList = lineGroups.mapIndexed { idx, acc ->
                val minTop = acc.boxes.minOf { it.normTop }
                val maxBottom = acc.boxes.maxOf { it.normBottom }
                PageLine(
                    lineNumber = idx + 1,
                    normTop = minTop,
                    normBottom = maxBottom,
                    boxes = acc.boxes.sortedByDescending { it.normRight } // RTL order on the line
                )
            }
            pagesLines[pageNum] = pageLinesList
        }

        AppLogger.i(TAG, "Loaded ${pagesVerses.size} pages, ${allVersesList.size} verses, ${pagesBoxes.values.sumOf { it.size }} highlight boxes, and ${pagesLines.values.sumOf { it.size }} lines.")
    }

    private class LineAccumulator(val midY: Float) {
        val boxes = ArrayList<AyahBoundingBox>()
    }

    private fun extractBundledPagesIfNeeded(context: Context, onProgress: ((String) -> Unit)?) {
        val bundledList = try {
            context.assets.list(PAGES_DIR_NAME)?.filter { it.endsWith(".png") } ?: emptyList()
        } catch (e: Exception) {
            emptyList()
        }

        val targetDir = File(context.filesDir, PAGES_DIR_NAME)
        if (!targetDir.exists()) {
            targetDir.mkdirs()
        }

        val markerFile = File(targetDir, EXTRACTION_MARKER)
        val lastPageFile = File(targetDir, "604.png")

        if (bundledList.size >= 600) {
            val alreadyExtracted = markerFile.exists() && lastPageFile.exists() && lastPageFile.length() > 1000L
            if (!alreadyExtracted) {
                AppLogger.i(TAG, "Detected bundled Mushaf pages (${bundledList.size} files) in APK. Extracting to device storage...")
                val buffer = ByteArray(32 * 1024)
                var count = 0
                for (fileName in bundledList.sorted()) {
                    val outFile = File(targetDir, fileName)
                    context.assets.open("$PAGES_DIR_NAME/$fileName").use { input ->
                        FileOutputStream(outFile).use { output ->
                            var read: Int
                            while (input.read(buffer).also { read = it } != -1) {
                                output.write(buffer, 0, read)
                            }
                        }
                    }
                    count++
                    if (count % 50 == 0 || count == bundledList.size) {
                        onProgress?.invoke("⏳ جاري حفظ صفحات المصحف على الجهاز ($count / ${bundledList.size})...")
                    }
                }
                markerFile.writeText("${bundledList.size}")
                bitmapCache.evictAll()
                AppLogger.i(TAG, "Successfully extracted $count Mushaf pages to ${targetDir.absolutePath}")
            } else {
                AppLogger.i(TAG, "Mushaf pages already extracted on device (${targetDir.absolutePath}).")
            }
        } else {
            val localCount = targetDir.listFiles { f -> f.name.endsWith(".png") }?.size ?: 0
            AppLogger.i(TAG, "Lite build mode: Found $localCount locally stored Mushaf pages in ${targetDir.absolutePath}")
        }
    }

    fun getAvailableLocalPageCount(context: Context): Int {
        val targetDir = File(context.filesDir, PAGES_DIR_NAME)
        val markerFile = File(targetDir, EXTRACTION_MARKER)
        val lastPageFile = File(targetDir, "604.png")
        if (markerFile.exists() && lastPageFile.exists() && lastPageFile.length() > 1000L) {
            val recorded = markerFile.readText().trim().toIntOrNull()
            if (recorded != null && recorded >= 600) return recorded
        }
        return targetDir.listFiles { f -> f.name.endsWith(".png") }?.size ?: 0
    }

    fun loadPageBitmap(context: Context, pageNumber: Int): ImageBitmap? {
        val p = pageNumber.coerceIn(1, 604)
        synchronized(bitmapCache) {
            bitmapCache.get(p)?.let { return it }
        }

        val fileName = String.format(Locale.US, "%03d.png", p)
        val localFile = File(File(context.filesDir, PAGES_DIR_NAME), fileName)

        val bitmap = try {
            if (localFile.exists() && localFile.length() > 0L) {
                FileInputStream(localFile).use { BitmapFactory.decodeStream(it) }
            } else {
                context.assets.open("$PAGES_DIR_NAME/$fileName").use { BitmapFactory.decodeStream(it) }
            }
        } catch (e: Exception) {
            null
        }

        return bitmap?.asImageBitmap()?.also { imgBmp ->
            synchronized(bitmapCache) {
                bitmapCache.put(p, imgBmp)
            }
        }
    }

    fun getAllVerses(): List<MushafVerse> = allVersesList

    fun getVerseByGlobalIndex(globalIndex: Int): MushafVerse? {
        return allVersesList.getOrNull(globalIndex)
    }

    fun getGlobalVerseIndex(surah: Int, ayah: Int): Int {
        return verseKeyToGlobalIndex[surah * 1000 + ayah] ?: 0
    }

    fun getVerse(surah: Int, ayah: Int): MushafVerse? {
        val idx = verseKeyToGlobalIndex[surah * 1000 + ayah] ?: return null
        return allVersesList.getOrNull(idx)
    }

    fun getPageVerses(pageNumber: Int): List<MushafVerse> {
        return pagesVerses[pageNumber.coerceIn(1, 604)] ?: emptyList()
    }

    fun getPageBoxes(pageNumber: Int): List<AyahBoundingBox> {
        return pagesBoxes[pageNumber.coerceIn(1, 604)] ?: emptyList()
    }

    fun getPageLines(pageNumber: Int): List<PageLine> {
        return pagesLines[pageNumber.coerceIn(1, 604)] ?: emptyList()
    }

    fun getAyahBoxesOnPage(pageNumber: Int, surah: Int, ayah: Int): List<AyahBoundingBox> {
        return getPageBoxes(pageNumber).filter { it.surah == surah && it.ayah == ayah }
    }

    /**
     * Finds the lines that contain parts of the given Ayah on the given page.
     * Takes wordProgress (fraction 0.0f..1.0f) to determine which line inside multi-line Ayahs is currently active.
     * Returns a pair of: (Current matching Line, Next upcoming Line if any)
     */
    fun findAyahLinesOnPage(pageNumber: Int, surah: Int, ayah: Int, wordProgress: Float = 0f): Pair<PageLine?, PageLine?> {
        val lines = getPageLines(pageNumber)
        val matchingIndices = lines.mapIndexedNotNull { idx, line ->
            if (line.boxes.any { it.surah == surah && it.ayah == ayah }) idx else null
        }
        if (matchingIndices.isEmpty()) return Pair(null, null)

        if (matchingIndices.size == 1) {
            val activeLineIdx = matchingIndices[0]
            return Pair(lines[activeLineIdx], lines.getOrNull(activeLineIdx + 1))
        }

        // Proportional Box-Width Line Mapping:
        // Calculate the total horizontal width of this Ayah's boxes on each line
        val lineWidths = matchingIndices.map { idx ->
            val line = lines[idx]
            line.boxes.filter { it.surah == surah && it.ayah == ayah }
                .sumOf { (it.normRight - it.normLeft).toDouble() }
                .toFloat()
        }

        val totalAyahWidth = lineWidths.sum().coerceAtLeast(0.001f)
        val clampedProgress = wordProgress.coerceIn(0f, 0.999f)

        // Find active line based on cumulative horizontal width ratio
        var cumulativeWidth = 0f
        var chosenIndex = matchingIndices.last()
        for (i in matchingIndices.indices) {
            cumulativeWidth += lineWidths[i]
            val cumulativeFraction = cumulativeWidth / totalAyahWidth
            // Add 0.08f hysteresis margin so highlight stays on current line until its last word is fully pronounced
            if (clampedProgress < (cumulativeFraction + 0.08f) || i == matchingIndices.size - 1) {
                chosenIndex = matchingIndices[i]
                break
            }
        }

        val currentLine = lines[chosenIndex]
        val nextLine = lines.getOrNull(chosenIndex + 1)
        return Pair(currentLine, nextLine)
    }

    fun getSurahList(): List<SurahInfo> = surahInfoList

    fun getSurahInfo(surahNumber: Int): SurahInfo? {
        return surahInfoList.firstOrNull { it.number == surahNumber }
    }

    fun getSurahName(surahNumber: Int): String {
        return surahInfoList.firstOrNull { it.number == surahNumber }?.name ?: "سورة $surahNumber"
    }

    fun getPreviewWordsFromVerse(surah: Int, ayah: Int, wordLimit: Int = 15): String {
        val startGIdx = getGlobalVerseIndex(surah, ayah)
        val firstVerse = getVerseByGlobalIndex(startGIdx) ?: return ""
        val collectedWords = ArrayList<String>(wordLimit)
        var currIdx = startGIdx
        while (currIdx < allVersesList.size && collectedWords.size < wordLimit) {
            val v = allVersesList[currIdx]
            if (v.surah != firstVerse.surah) break
            val words = v.text.split(" ").filter { it.isNotBlank() }
            for (w in words) {
                collectedWords.add(w)
                if (collectedWords.size >= wordLimit) break
            }
            currIdx++
        }
        return if (collectedWords.isNotEmpty()) collectedWords.joinToString(" ") + "..." else ""
    }

    fun findTappedAyah(pageNumber: Int, normX: Float, normY: Float): Pair<Int, Int>? {
        val boxes = getPageBoxes(pageNumber)
        if (boxes.isEmpty()) return null

        val directHit = boxes.firstOrNull { b ->
            normX in b.normLeft..b.normRight && normY in b.normTop..b.normBottom
        }
        if (directHit != null) {
            return Pair(directHit.surah, directHit.ayah)
        }

        val sameLineBoxes = boxes.filter { b ->
            normY in (b.normTop - 0.015f)..(b.normBottom + 0.015f)
        }
        if (sameLineBoxes.isNotEmpty()) {
            val closestHoriz = sameLineBoxes.minByOrNull { b ->
                when {
                    normX < b.normLeft -> b.normLeft - normX
                    normX > b.normRight -> normX - b.normRight
                    else -> 0f
                }
            }
            if (closestHoriz != null) {
                return Pair(closestHoriz.surah, closestHoriz.ayah)
            }
        }

        return null
    }
}
