package com.mushafqiyam.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowForward
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mushafqiyam.MushafPageRepository
import com.mushafqiyam.QuranVocabularyFilter
import com.mushafqiyam.search.QuranSearchEngine
import com.mushafqiyam.search.SearchHistoryManager
import com.mushafqiyam.search.SearchResultItem
import com.mushafqiyam.ui.theme.LocalMushafColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

sealed interface SearchDisplayItem {
    val globalIndex: Int
    val surah: Int
    val ayah: Int
    val page: Int
    val surahName: String
    val uthmaniText: String
    val isExactMatch: Boolean

    data class TextMatch(
        val item: SearchResultItem
    ) : SearchDisplayItem {
        override val globalIndex: Int get() = item.entry.globalIndex
        override val surah: Int get() = item.entry.surah
        override val ayah: Int get() = item.entry.ayah
        override val page: Int get() = item.entry.page
        override val surahName: String get() = item.entry.surahName
        override val uthmaniText: String get() = item.entry.uthmaniText
        override val isExactMatch: Boolean get() = item.matchTier == 0
    }

    data class VoiceMatch(
        val match: QuranVocabularyFilter.VoiceVerseMatch
    ) : SearchDisplayItem {
        override val globalIndex: Int get() = match.verse.globalIndex
        override val surah: Int get() = match.verse.surah
        override val ayah: Int get() = match.verse.ayah
        override val page: Int get() = match.verse.page
        override val surahName: String get() = match.surahName
        override val uthmaniText: String get() = match.verse.text
        override val isExactMatch: Boolean get() = match.matchTier == 0
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SearchScreen(
    onNavigateBack: () -> Unit,
    onSelectVerse: (page: Int, surah: Int, ayah: Int) -> Unit,
    isVoiceListening: Boolean,
    voiceStreamingText: String,
    onStartVoiceListening: () -> Unit,
    onStopVoiceListening: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val focusManager = LocalFocusManager.current
    val colors = MaterialTheme.colorScheme
    val extra = LocalMushafColors.current

    var searchQuery by remember { mutableStateOf("") }
    var displayedResults by remember { mutableStateOf<List<SearchDisplayItem>>(emptyList()) }
    var totalMatchesCount by remember { mutableIntStateOf(0) }
    var searchElapsedMs by remember { mutableLongStateOf(0L) }
    var isVoiceModeActive by remember { mutableStateOf(false) }
    var recentSearches by remember {
        mutableStateOf(SearchHistoryManager.loadRecentSearches(context))
    }

    // Ensure QuranSearchEngine index is ready with authoritative Quran Android Imla'i text
    LaunchedEffect(Unit) {
        if (!QuranSearchEngine.isReady) {
            withContext(Dispatchers.IO) {
                QuranSearchEngine.ensureIndexed(
                    verses = MushafPageRepository.getAllVerses(),
                    context = context
                )
            }
        }
    }

    // Debounced Text Search (120ms) + save query once user finishes typing (~1000ms idle)
    LaunchedEffect(searchQuery) {
        if (searchQuery.isNotBlank()) {
            if (isVoiceListening) {
                onStopVoiceListening()
            }
            isVoiceModeActive = false
            delay(120) // Debounce typing
            val response = QuranSearchEngine.search(searchQuery, limit = 150)
            displayedResults = response.results.map { SearchDisplayItem.TextMatch(it) }
            totalMatchesCount = response.totalMatches
            searchElapsedMs = response.elapsedMs

            if (response.normalizedQuery.length >= 2 && response.totalMatches > 0) {
                delay(1000)
                recentSearches = SearchHistoryManager.addSearchQuery(context, searchQuery)
            }
        } else if (!isVoiceModeActive) {
            displayedResults = emptyList()
            totalMatchesCount = 0
            searchElapsedMs = 0L
        }
    }

    // Live Voice Search Updates from AudioRecognizer
    LaunchedEffect(voiceStreamingText, isVoiceListening) {
        if (isVoiceListening || (isVoiceModeActive && voiceStreamingText.isNotBlank())) {
            isVoiceModeActive = true
            if (voiceStreamingText.isNotBlank()) {
                val voiceResponse = QuranVocabularyFilter.searchAllMatchingVerses(voiceStreamingText, limit = 150)
                if (voiceResponse.results.isNotEmpty()) {
                    displayedResults = voiceResponse.results.map { SearchDisplayItem.VoiceMatch(it) }
                    totalMatchesCount = voiceResponse.totalMatches
                    searchElapsedMs = voiceResponse.elapsedMs
                }
            }
        }
    }

    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
        Scaffold(
            topBar = {
                TopAppBar(
                    title = {
                        Text(
                            text = "البحث في القرآن الكريم",
                            fontWeight = FontWeight.Bold,
                            fontSize = 19.sp,
                            color = colors.onBackground
                        )
                    },
                    navigationIcon = {
                        IconButton(onClick = {
                            if (isVoiceListening) onStopVoiceListening()
                            onNavigateBack()
                        }) {
                            Icon(
                                imageVector = Icons.Default.ArrowForward,
                                contentDescription = "رجوع",
                                tint = colors.onBackground
                            )
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = colors.background)
                )
            },
            containerColor = colors.background
        ) { paddingValues ->
            Column(
                modifier = modifier
                    .fillMaxSize()
                    .padding(paddingValues)
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                // Search Input Box with Mic trailing button
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    placeholder = {
                        Text(
                            text = if (isVoiceListening) "جاري الاستماع للتلاوة..." else "ابحث بكلمة أو آية بالرسم الإملائي أو العثماني...",
                            fontSize = 14.sp
                        )
                    },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Default.Search,
                            contentDescription = null,
                            tint = colors.primary
                        )
                    },
                    trailingIcon = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (searchQuery.isNotBlank()) {
                                IconButton(onClick = { searchQuery = "" }) {
                                    Icon(
                                        imageVector = Icons.Default.Close,
                                        contentDescription = "مسح",
                                        tint = colors.onSurfaceVariant
                                    )
                                }
                            }

                            // Voice Search Button
                            IconButton(
                                onClick = {
                                    if (isVoiceListening) {
                                        onStopVoiceListening()
                                    } else {
                                        searchQuery = "" // Clear text query when starting voice
                                        onStartVoiceListening()
                                    }
                                }
                            ) {
                                Icon(
                                    imageVector = if (isVoiceListening) Icons.Default.GraphicEq else Icons.Outlined.Mic,
                                    contentDescription = "البحث الصوتي",
                                    tint = if (isVoiceListening) extra.listeningWaveAccent else colors.primary,
                                    modifier = Modifier.size(24.dp)
                                )
                            }
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedContainerColor = colors.surface,
                        unfocusedContainerColor = colors.surface,
                        focusedBorderColor = if (isVoiceListening) extra.listeningWaveAccent else colors.primary,
                        unfocusedBorderColor = if (isVoiceListening) extra.listeningWaveAccent else colors.outline,
                        cursorColor = colors.primary
                    ),
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(
                        onSearch = {
                            if (searchQuery.trim().length >= 2) {
                                recentSearches = SearchHistoryManager.addSearchQuery(context, searchQuery)
                            }
                            focusManager.clearFocus()
                        }
                    )
                )

                // Voice Listening Active Banner
                if (isVoiceListening) {
                    Spacer(modifier = Modifier.height(10.dp))
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(14.dp),
                        color = colors.surfaceVariant,
                        border = BorderStroke(1.dp, colors.secondary.copy(alpha = 0.7f))
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                                Icon(
                                    imageVector = Icons.Default.Mic,
                                    contentDescription = null,
                                    tint = colors.secondary,
                                    modifier = Modifier.size(20.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Column {
                                    Text(
                                        text = "جاري الإنصات لتلاوتك...",
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = colors.onSurface
                                    )
                                    if (voiceStreamingText.isNotBlank()) {
                                        Text(
                                            text = "المقروء: $voiceStreamingText",
                                            fontSize = 12.sp,
                                            color = colors.primary,
                                            maxLines = 1
                                        )
                                    }
                                }
                            }

                            Button(
                                onClick = onStopVoiceListening,
                                colors = ButtonDefaults.buttonColors(containerColor = colors.error),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                                shape = RoundedCornerShape(10.dp)
                            ) {
                                Icon(Icons.Default.Stop, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("إيقاف", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))

                // Results Counter & Stats Badge
                if (displayedResults.isNotEmpty()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 4.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        val countText = if (totalMatchesCount > displayedResults.size) {
                            "عرض ${displayedResults.size} من أصل $totalMatchesCount نتيجة"
                        } else {
                            "تم العثور على $totalMatchesCount آية مطابقة"
                        }
                        Text(
                            text = countText,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium,
                            color = colors.onSurfaceVariant
                        )
                        if (searchElapsedMs > 0) {
                            Text(
                                text = "${searchElapsedMs}ms",
                                fontSize = 11.sp,
                                color = colors.onSurfaceVariant.copy(alpha = 0.7f)
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                }

                // Results List or Placeholder/Empty State
                if (displayedResults.isNotEmpty()) {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        contentPadding = PaddingValues(bottom = 16.dp)
                    ) {
                        items(displayedResults, key = { it.globalIndex }) { result ->
                            SearchResultCard(
                                item = result,
                                onClick = {
                                    if (isVoiceListening) onStopVoiceListening()
                                    when (result) {
                                        is SearchDisplayItem.TextMatch -> {
                                            if (searchQuery.trim().length >= 2) {
                                                recentSearches = SearchHistoryManager.addSearchQuery(context, searchQuery)
                                            }
                                        }
                                        is SearchDisplayItem.VoiceMatch -> {
                                            val cleanPhrase = QuranSearchEngine.getCleanSnippetForVerse(
                                                surah = result.surah,
                                                ayah = result.ayah,
                                                maxWords = 4
                                            )
                                            if (cleanPhrase.isNotBlank()) {
                                                recentSearches = SearchHistoryManager.addSearchQuery(context, cleanPhrase)
                                            }
                                        }
                                    }
                                    onSelectVerse(result.page, result.surah, result.ayah)
                                }
                            )
                        }
                    }
                } else if (searchQuery.isNotBlank() || (isVoiceModeActive && voiceStreamingText.isNotBlank() && !isVoiceListening)) {
                    // Empty Results State
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                        contentAlignment = Alignment.Center
                    ) {
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth(0.9f)
                                .padding(16.dp),
                            shape = RoundedCornerShape(16.dp),
                            color = colors.surface,
                            border = BorderStroke(1.dp, colors.outline.copy(alpha = 0.6f))
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(24.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Text(
                                    text = "لم يتم العثور على نتائج مطابقة",
                                    fontSize = 16.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = colors.onSurface
                                )
                                Spacer(modifier = Modifier.height(8.dp))
                                Text(
                                    text = "تأكد من كتابة الكلمات بدقة، أو ابحث بجزء أصغر من الآية.",
                                    fontSize = 13.sp,
                                    color = colors.onSurfaceVariant,
                                    textAlign = TextAlign.Center
                                )
                            }
                        }
                    }
                } else if (!isVoiceListening) {
                    // Initial State: Recent Searches (up to 5 queries)
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f)
                            .padding(top = 14.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        if (recentSearches.isNotEmpty()) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 4.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "عمليات البحث الأخيرة",
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = colors.onSurfaceVariant
                                )
                                TextButton(
                                    onClick = {
                                        recentSearches = SearchHistoryManager.clearAll(context)
                                    },
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                                ) {
                                    Text(
                                        text = "مسح الكل",
                                        fontSize = 12.sp,
                                        color = colors.error,
                                        fontWeight = FontWeight.Medium
                                    )
                                }
                            }

                            Spacer(modifier = Modifier.height(8.dp))

                            Column(
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                recentSearches.forEach { queryItem ->
                                    Surface(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable {
                                                recentSearches = SearchHistoryManager.addSearchQuery(context, queryItem)
                                                searchQuery = queryItem
                                            },
                                        shape = RoundedCornerShape(14.dp),
                                        color = colors.surface,
                                        border = BorderStroke(1.dp, colors.outline.copy(alpha = 0.6f))
                                    ) {
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(horizontal = 12.dp, vertical = 6.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.SpaceBetween
                                        ) {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                modifier = Modifier.weight(1f)
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Default.History,
                                                    contentDescription = null,
                                                    tint = colors.secondary,
                                                    modifier = Modifier.size(18.dp)
                                                )
                                                Spacer(modifier = Modifier.width(10.dp))
                                                Text(
                                                    text = queryItem,
                                                    fontSize = 14.sp,
                                                    fontWeight = FontWeight.Medium,
                                                    color = colors.onSurface,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                            IconButton(
                                                onClick = {
                                                    recentSearches = SearchHistoryManager.removeSearchQuery(context, queryItem)
                                                },
                                                modifier = Modifier.size(32.dp)
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Default.Close,
                                                    contentDescription = "حذف",
                                                    tint = colors.onSurfaceVariant,
                                                    modifier = Modifier.size(16.dp)
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        } else {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .weight(1f),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = "اكتب كلمة أو آية للبحث، أو اضغط أيقونة الميكروفون للبحث الصوتي.",
                                    fontSize = 13.sp,
                                    color = colors.onSurfaceVariant,
                                    textAlign = TextAlign.Center,
                                    modifier = Modifier.padding(horizontal = 24.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SearchResultCard(
    item: SearchDisplayItem,
    onClick: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    val extra = LocalMushafColors.current
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(14.dp),
        color = colors.surface,
        border = BorderStroke(1.dp, colors.outline.copy(alpha = 0.6f))
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp)
        ) {
            // Header: Surah Name & Ayah, Page Pill, Match badge
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = "${item.surahName} — آية ${item.ayah}",
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold,
                        color = colors.primary
                    )
                    if (item.isExactMatch) {
                        Spacer(modifier = Modifier.width(8.dp))
                        Box(
                            modifier = Modifier
                                .background(colors.surfaceVariant, RoundedCornerShape(6.dp))
                                .padding(horizontal = 6.dp, vertical = 2.dp)
                        ) {
                            Text(
                                text = "تطابق تام",
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                                color = colors.secondary
                            )
                        }
                    }
                }

                // Page badge
                Box(
                    modifier = Modifier
                        .background(colors.surfaceVariant, RoundedCornerShape(8.dp))
                        .padding(horizontal = 8.dp, vertical = 3.dp)
                ) {
                    Text(
                        text = "ص ${item.page}",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        color = colors.onSurfaceVariant
                    )
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            // Uthmani Verse Text with clean highlighting
            val styledText = remember(item, extra.activeHighlightFill, colors.onSurface) {
                if (item is SearchDisplayItem.TextMatch && item.item.highlightRanges.isNotEmpty()) {
                    buildHighlightedUthmaniString(
                        fullText = item.item.entry.uthmaniText,
                        highlightRanges = item.item.highlightRanges,
                        highlightBg = extra.activeHighlightFill,
                        highlightFg = colors.onSurface
                    )
                } else {
                    AnnotatedString(item.uthmaniText)
                }
            }

            Text(
                text = styledText,
                fontSize = 17.sp,
                color = colors.onSurface,
                lineHeight = 28.sp,
                textAlign = TextAlign.Start
            )
        }
    }
}

private fun buildHighlightedUthmaniString(
    fullText: String,
    highlightRanges: List<IntRange>,
    highlightBg: Color,
    highlightFg: Color
): AnnotatedString {
    return buildAnnotatedString {
        append(fullText)
        for (range in highlightRanges) {
            val start = range.first.coerceIn(0, fullText.length)
            val end = (range.last + 1).coerceIn(start, fullText.length)
            if (start < end) {
                addStyle(
                    style = SpanStyle(
                        background = highlightBg,
                        color = highlightFg,
                        fontWeight = FontWeight.Bold
                    ),
                    start = start,
                    end = end
                )
            }
        }
    }
}
