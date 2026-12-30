package com.mushafqiyam

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import com.mushafqiyam.ui.theme.LocalMushafColors
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun MushafPageViewer(
    currentPage: Int,
    activeSurah: Int,
    activeAyah: Int,
    isScrollMode: Boolean,
    isTwoPageSpread: Boolean = false,
    onPageChanged: (Int) -> Unit,
    onAyahTapped: (page: Int, surah: Int, ayah: Int) -> Unit,
    onFiveTap: () -> Unit,
    wordProgress: Float = 0f,
    activeLineNumber: Int = -1,
    isListening: Boolean = false,
    isPrayerMode: Boolean = false,
    plannedTargetVerse: Triple<Int, Int, Int>? = null,
    onAyahLongPressed: ((page: Int, surah: Int, ayah: Int) -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    Box(modifier = modifier.fillMaxSize()) {
        if (isScrollMode) {
            val lazyListState = rememberLazyListState(initialFirstVisibleItemIndex = (currentPage - 1).coerceIn(0, 603))
            var viewportHeight by remember { mutableIntStateOf(0) }
            var viewportWidth by remember { mutableIntStateOf(0) }
            val estimatedPageHeight = if (viewportWidth > 0) (viewportWidth * 1941f / 1200f).toInt() else 0

            LaunchedEffect(currentPage, activeSurah, activeAyah, activeLineNumber, estimatedPageHeight, viewportHeight) {
                if (estimatedPageHeight > 0 && viewportHeight > 0) {
                    val (currentLine, _) = if (activeLineNumber > 0) {
                        val lines = MushafPageRepository.getPageLines(currentPage)
                        val line = lines.firstOrNull { it.lineNumber == activeLineNumber && it.boxes.any { b -> b.surah == activeSurah && b.ayah == activeAyah } }
                        if (line != null) {
                            val nextL = lines.firstOrNull { it.lineNumber == line.lineNumber + 1 }
                            Pair(line, nextL)
                        } else {
                            MushafPageRepository.findAyahLinesOnPage(currentPage, activeSurah, activeAyah, wordProgress)
                        }
                    } else {
                        MushafPageRepository.findAyahLinesOnPage(currentPage, activeSurah, activeAyah, wordProgress)
                    }
                    val targetNormTop = currentLine?.normTop
                        ?: MushafPageRepository.getAyahBoxesOnPage(currentPage, activeSurah, activeAyah).firstOrNull()?.normTop
                    if (targetNormTop != null) {
                        val yInPage = targetNormTop * estimatedPageHeight
                        val offset = (yInPage - (viewportHeight * 0.30f)).toInt()
                        val targetIndex = (currentPage - 1).coerceIn(0, 603)
                        val pageDiff = kotlin.math.abs(lazyListState.firstVisibleItemIndex - targetIndex)
                        if (pageDiff > 1) {
                            lazyListState.scrollToItem(targetIndex, offset)
                        } else {
                            lazyListState.animateScrollToItem(targetIndex, offset)
                        }
                    }
                }
            }

            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                LazyColumn(
                    state = lazyListState,
                    modifier = Modifier
                        .fillMaxSize()
                        .onGloballyPositioned {
                            viewportHeight = it.size.height
                            viewportWidth = it.size.width
                        }
                ) {
                    items(604) { index ->
                        val pageNum = index + 1
                        Box(modifier = Modifier.fillMaxWidth()) {
                            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                                MushafSinglePageCanvas(
                                    pageNumber = pageNum,
                                    activeSurah = activeSurah,
                                    activeAyah = activeAyah,
                                    wordProgress = wordProgress,
                                    activeLineNumber = activeLineNumber,
                                    isListening = isListening,
                                    onTapAyah = { s, a -> onAyahTapped(pageNum, s, a) },
                                    onLongPressAyah = { s, a -> onAyahLongPressed?.invoke(pageNum, s, a) },
                                    onFiveTap = onFiveTap
                                )
                            }
                        }
                    }
                }
            }
        } else {
            if (isTwoPageSpread) {
                val spreadPagerState = rememberPagerState(
                    initialPage = ((currentPage - 1) / 2).coerceIn(0, 301),
                    pageCount = { 302 }
                )

                LaunchedEffect(currentPage) {
                    val targetSpread = ((currentPage - 1) / 2).coerceIn(0, 301)
                    if (spreadPagerState.currentPage != targetSpread) {
                        val spreadDiff = kotlin.math.abs(spreadPagerState.currentPage - targetSpread)
                        if (spreadDiff > 1) {
                            spreadPagerState.scrollToPage(targetSpread)
                        } else {
                            spreadPagerState.animateScrollToPage(targetSpread)
                        }
                    }
                }

                LaunchedEffect(spreadPagerState.settledPage) {
                    val rightPage = spreadPagerState.settledPage * 2 + 1
                    val leftPage = rightPage + 1
                    if (currentPage != rightPage && currentPage != leftPage) {
                        onPageChanged(rightPage)
                    }
                }

                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                    HorizontalPager(
                        state = spreadPagerState,
                        beyondBoundsPageCount = 1,
                        modifier = Modifier.fillMaxSize()
                    ) { spreadIndex ->
                        val rightPage = spreadIndex * 2 + 1
                        val leftPage = rightPage + 1
                        Row(
                            modifier = Modifier.fillMaxSize(),
                            horizontalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Box(modifier = Modifier.weight(1f).fillMaxHeight()) {
                                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                                    MushafSinglePageCanvas(
                                        pageNumber = rightPage,
                                        activeSurah = activeSurah,
                                        activeAyah = activeAyah,
                                        wordProgress = wordProgress,
                                        activeLineNumber = activeLineNumber,
                                        isListening = isListening,
                                        onTapAyah = { s, a -> onAyahTapped(rightPage, s, a) },
                                        onLongPressAyah = { s, a -> onAyahLongPressed?.invoke(rightPage, s, a) },
                                        onFiveTap = onFiveTap
                                    )
                                }
                            }
                            Box(modifier = Modifier.weight(1f).fillMaxHeight()) {
                                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                                    MushafSinglePageCanvas(
                                        pageNumber = leftPage,
                                        activeSurah = activeSurah,
                                        activeAyah = activeAyah,
                                        wordProgress = wordProgress,
                                        activeLineNumber = activeLineNumber,
                                        isListening = isListening,
                                        onTapAyah = { s, a -> onAyahTapped(leftPage, s, a) },
                                        onLongPressAyah = { s, a -> onAyahLongPressed?.invoke(leftPage, s, a) },
                                        onFiveTap = onFiveTap
                                    )
                                }
                            }
                        }
                    }
                }
            } else {
                val pagerState = rememberPagerState(
                    initialPage = (currentPage - 1).coerceIn(0, 603),
                    pageCount = { 604 }
                )

                LaunchedEffect(currentPage) {
                    val targetIdx = (currentPage - 1).coerceIn(0, 603)
                    if (pagerState.currentPage != targetIdx) {
                        val pageDiff = kotlin.math.abs(pagerState.currentPage - targetIdx)
                        if (pageDiff > 1) {
                            pagerState.scrollToPage(targetIdx)
                        } else {
                            pagerState.animateScrollToPage(targetIdx)
                        }
                    }
                }

                LaunchedEffect(pagerState.settledPage) {
                    val newPage = pagerState.settledPage + 1
                    if (newPage != currentPage) {
                        onPageChanged(newPage)
                    }
                }

                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                    HorizontalPager(
                        state = pagerState,
                        beyondBoundsPageCount = 1,
                        modifier = Modifier.fillMaxSize()
                    ) { pageIndex ->
                        val pageNumber = pageIndex + 1
                        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                            MushafSinglePageCanvas(
                                pageNumber = pageNumber,
                                activeSurah = activeSurah,
                                activeAyah = activeAyah,
                                wordProgress = wordProgress,
                                activeLineNumber = activeLineNumber,
                                isListening = isListening,
                                onTapAyah = { s, a -> onAyahTapped(pageNumber, s, a) },
                                onLongPressAyah = { s, a -> onAyahLongPressed?.invoke(pageNumber, s, a) },
                                onFiveTap = onFiveTap
                            )
                        }
                    }
                }
            }

            // Peek Overlay: Displays upcoming text from the next page or planned prayer target
            val pageVerses = remember(currentPage, MushafPageRepository.isInitialized) {
                if (MushafPageRepository.isInitialized) MushafPageRepository.getPageVerses(currentPage) else emptyList()
            }
            val pageLines = remember(currentPage, MushafPageRepository.isInitialized) {
                if (MushafPageRepository.isInitialized) MushafPageRepository.getPageLines(currentPage) else emptyList()
            }
            val isLastVerseActive = pageVerses.lastOrNull()?.let { it.surah == activeSurah && it.ayah == activeAyah } ?: false
            val isNearBottomLine = (activeLineNumber > 0 && pageLines.isNotEmpty() && activeLineNumber >= pageLines.size - 1)
            val isNearEndTrigger = (isLastVerseActive || isNearBottomLine)

            val isBottomPeekPage = (currentPage == 1 || currentPage == 2)

            val shouldShowPeek = if (currentPage == 1 && isPrayerMode) {
                isNearEndTrigger && plannedTargetVerse != null
            } else if (isTwoPageSpread) {
                isNearEndTrigger && currentPage % 2 == 0 && currentPage < 604
            } else {
                isNearEndTrigger && currentPage < 604
            }

            val peekText = remember(shouldShowPeek, currentPage, plannedTargetVerse, isPrayerMode, MushafPageRepository.isInitialized) {
                if (shouldShowPeek && MushafPageRepository.isInitialized) {
                    if (currentPage == 1 && isPrayerMode && plannedTargetVerse != null) {
                        MushafPageRepository.getPreviewWordsFromVerse(plannedTargetVerse.second, plannedTargetVerse.third, 15)
                    } else if (currentPage < 604) {
                        val nextVerses = MushafPageRepository.getPageVerses(currentPage + 1)
                        if (nextVerses.isNotEmpty()) {
                            val allWords = nextVerses.flatMap { it.text.split(" ").filter { w -> w.isNotBlank() } }
                            val first15 = allWords.take(15).joinToString(" ")
                            "$first15..."
                        } else {
                            ""
                        }
                    } else {
                        ""
                    }
                } else {
                    ""
                }
            }

            if (shouldShowPeek && peekText.isNotEmpty()) {
                val extraColors = LocalMushafColors.current
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(
                            top = if (isBottomPeekPage) 0.dp else 16.dp,
                            bottom = if (isBottomPeekPage) 48.dp else 0.dp,
                            start = 16.dp,
                            end = 16.dp
                        ),
                    contentAlignment = if (isBottomPeekPage) Alignment.BottomCenter else Alignment.TopCenter
                ) {
                    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                        Text(
                            text = peekText,
                            color = extraColors.peekOverlayText,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Medium,
                            textAlign = TextAlign.Center,
                            modifier = Modifier
                                .background(extraColors.peekOverlayBg, RoundedCornerShape(12.dp))
                                .border(1.dp, extraColors.chromeBorder, RoundedCornerShape(12.dp))
                                .padding(horizontal = 16.dp, vertical = 9.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun MushafSinglePageCanvas(
    pageNumber: Int,
    activeSurah: Int,
    activeAyah: Int,
    wordProgress: Float = 0f,
    activeLineNumber: Int = -1,
    isListening: Boolean = false,
    onTapAyah: (surah: Int, ayah: Int) -> Unit,
    onLongPressAyah: ((surah: Int, ayah: Int) -> Unit)? = null,
    onFiveTap: () -> Unit
) {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    var pageBitmap by remember(pageNumber) { mutableStateOf<ImageBitmap?>(null) }
    var isLoading by remember(pageNumber) { mutableStateOf(true) }

    LaunchedEffect(pageNumber, MushafPageRepository.isInitialized) {
        isLoading = true
        pageBitmap = withContext(Dispatchers.IO) {
            MushafPageRepository.loadPageBitmap(context, pageNumber)
        }
        isLoading = false
    }

    val (currentLine, _) = remember(pageNumber, activeSurah, activeAyah, activeLineNumber, MushafPageRepository.isInitialized) {
        if (MushafPageRepository.isInitialized) {
            val pageLines = MushafPageRepository.getPageLines(pageNumber)
            if (activeLineNumber > 0) {
                val line = pageLines.firstOrNull { it.lineNumber == activeLineNumber && it.boxes.any { b -> b.surah == activeSurah && b.ayah == activeAyah } }
                if (line != null) {
                    val nextL = pageLines.firstOrNull { it.lineNumber == line.lineNumber + 1 }
                    Pair(line, nextL)
                } else {
                    MushafPageRepository.findAyahLinesOnPage(pageNumber, activeSurah, activeAyah, wordProgress)
                }
            } else {
                MushafPageRepository.findAyahLinesOnPage(pageNumber, activeSurah, activeAyah, wordProgress)
            }
        } else {
            Pair(null, null)
        }
    }

    val allAyahBoxes = remember(pageNumber, activeSurah, activeAyah, MushafPageRepository.isInitialized) {
        if (MushafPageRepository.isInitialized && activeSurah > 0 && activeAyah > 0) {
            MushafPageRepository.getAyahBoxesOnPage(pageNumber, activeSurah, activeAyah)
        } else {
            emptyList()
        }
    }

    val activeLineBoxes = remember(currentLine, allAyahBoxes, activeSurah, activeAyah) {
        val inCurrentLine = currentLine?.boxes
            ?.filter { it.surah == activeSurah && it.ayah == activeAyah }
            .orEmpty()
        if (inCurrentLine.isNotEmpty()) inCurrentLine else allAyahBoxes
    }

    val otherAyahLineBoxes = remember(allAyahBoxes, activeLineBoxes) {
        if (allAyahBoxes.size <= activeLineBoxes.size) {
            emptyList()
        } else {
            allAyahBoxes.filter { box -> activeLineBoxes.none { it == box } }
        }
    }

    var tapCount by remember { mutableIntStateOf(0) }
    var lastTapTime by remember { mutableLongStateOf(0L) }
    var prevTapOffset by remember { mutableStateOf(Offset.Zero) }
    val currentIsListening by rememberUpdatedState(isListening)

    val extra = LocalMushafColors.current
    val colors = MaterialTheme.colorScheme
    val pageColorFilter = remember(extra.isDarkPages, extra.isSepiaPages) {
        when {
            extra.isDarkPages -> ColorFilter.colorMatrix(
                ColorMatrix(
                    floatArrayOf(
                        -0.83f, 0f, 0f, 0f, 228f,
                        0f, -0.82f, 0f, 0f, 228f,
                        0f, 0f, -0.80f, 0f, 220f,
                        0f, 0f, 0f, 1f, 0f
                    )
                )
            )
            extra.isSepiaPages -> ColorFilter.colorMatrix(
                ColorMatrix(
                    floatArrayOf(
                        0.96f, 0f, 0f, 0f, 0f,
                        0f, 0.92f, 0f, 0f, 0f,
                        0f, 0f, 0.84f, 0f, 0f,
                        0f, 0f, 0f, 1f, 0f
                    )
                )
            )
            else -> null
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 2.dp),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .fillMaxHeight()
                .aspectRatio(1200f / 1941f)
                .clip(RoundedCornerShape(10.dp))
                .background(extra.pageBackground)
                .border(1.dp, extra.chromeBorder.copy(alpha = 0.7f), RoundedCornerShape(10.dp))
                .pointerInput(pageNumber) {
                    detectTapGestures(
                        onTap = { tapOffset ->
                            val now = System.currentTimeMillis()
                            val prevOffsetSnapshot = prevTapOffset
                            if (now - lastTapTime < 450L) {
                                tapCount++
                            } else {
                                tapCount = 1
                            }
                            lastTapTime = now
                            prevTapOffset = tapOffset

                            if (tapCount >= 5) {
                                tapCount = 0
                                onFiveTap()
                            } else if (!currentIsListening && tapCount == 1 && size.width > 0 && size.height > 0) {
                                val normX = (tapOffset.x / size.width.toFloat()).coerceIn(0f, 1f)
                                val normY = (tapOffset.y / size.height.toFloat()).coerceIn(0f, 1f)
                                val hit = MushafPageRepository.findTappedAyah(pageNumber, normX, normY)
                                if (hit != null) {
                                    onTapAyah(hit.first, hit.second)
                                }
                            } else if (currentIsListening && tapCount == 2 && size.width > 0 && size.height > 0) {
                                // Guard against accidental single touches while actively listening:
                                // require a deliberate double-tap within 450ms and 72dp radius.
                                val dx = tapOffset.x - prevOffsetSnapshot.x
                                val dy = tapOffset.y - prevOffsetSnapshot.y
                                val maxSlopPx = 72.dp.toPx()
                                if (dx * dx + dy * dy <= maxSlopPx * maxSlopPx) {
                                    val normX = (tapOffset.x / size.width.toFloat()).coerceIn(0f, 1f)
                                    val normY = (tapOffset.y / size.height.toFloat()).coerceIn(0f, 1f)
                                    val hit = MushafPageRepository.findTappedAyah(pageNumber, normX, normY)
                                    if (hit != null) {
                                        onTapAyah(hit.first, hit.second)
                                    }
                                }
                            }
                        },
                        onLongPress = { pressOffset ->
                            if (size.width > 0 && size.height > 0) {
                                val normX = (pressOffset.x / size.width.toFloat()).coerceIn(0f, 1f)
                                val normY = (pressOffset.y / size.height.toFloat()).coerceIn(0f, 1f)
                                val hit = MushafPageRepository.findTappedAyah(pageNumber, normX, normY)
                                if (hit != null) {
                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                    onLongPressAyah?.invoke(hit.first, hit.second)
                                }
                            }
                        }
                    )
                }
        ) {
            val bmp = pageBitmap
            if (bmp != null) {
                Image(
                    bitmap = bmp,
                    contentDescription = "صفحة المصحف $pageNumber",
                    contentScale = ContentScale.FillBounds,
                    colorFilter = pageColorFilter,
                    modifier = Modifier.fillMaxSize()
                )

                Canvas(modifier = Modifier.fillMaxSize()) {
                    val w = size.width
                    val h = size.height
                    val cornerRadius = CornerRadius(6.dp.toPx(), 6.dp.toPx())
                    val strokeWidth = 1.5.dp.toPx()

                    val ayahSpanFill = extra.activeHighlightFill.copy(
                        alpha = (extra.activeHighlightFill.alpha * 0.45f).coerceAtLeast(0.08f)
                    )
                    val ayahSpanBorder = extra.activeHighlightBorder.copy(alpha = 0.25f)

                    // 1. Draw remaining lines of the same multi-line ayah with a lighter shade
                    for (box in otherAyahLineBoxes) {
                        val left = box.normLeft * w
                        val top = box.normTop * h
                        val boxW = (box.normRight - box.normLeft) * w
                        val boxH = (box.normBottom - box.normTop) * h

                        drawRoundRect(
                            color = ayahSpanFill,
                            topLeft = Offset(left, top),
                            size = Size(boxW, boxH),
                            cornerRadius = cornerRadius
                        )

                        drawRoundRect(
                            color = ayahSpanBorder,
                            topLeft = Offset(left, top),
                            size = Size(boxW, boxH),
                            cornerRadius = cornerRadius,
                            style = Stroke(width = strokeWidth * 0.7f)
                        )
                    }

                    // 2. Draw active ayah segment on the current line (or whole ayah if single-line)
                    for (box in activeLineBoxes) {
                        val left = box.normLeft * w
                        val top = box.normTop * h
                        val boxW = (box.normRight - box.normLeft) * w
                        val boxH = (box.normBottom - box.normTop) * h

                        drawRoundRect(
                            color = extra.activeHighlightFill,
                            topLeft = Offset(left, top),
                            size = Size(boxW, boxH),
                            cornerRadius = cornerRadius
                        )

                        drawRoundRect(
                            color = extra.activeHighlightBorder,
                            topLeft = Offset(left, top),
                            size = Size(boxW, boxH),
                            cornerRadius = cornerRadius,
                            style = Stroke(width = strokeWidth)
                        )
                    }
                }
            } else if (isLoading) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = colors.primary)
                }
            } else {
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(24.dp),
                        verticalArrangement = Arrangement.Center,
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            text = "صورة الصفحة $pageNumber غير متوفرة على الجهاز",
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold,
                            color = colors.error,
                            textAlign = TextAlign.Center
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = "يرجى تثبيت النسخة الكاملة [full] مرة واحدة لنسخ صفحات المصحف الـ 604 إلى ذاكرة الجهاز.",
                            fontSize = 13.sp,
                            color = colors.onSurfaceVariant,
                            textAlign = TextAlign.Center
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun SurahPagePickerDialog(
    currentPage: Int,
    onDismiss: () -> Unit,
    onSelectPage: (page: Int, surah: Int, ayah: Int) -> Unit
) {
    var pageInput by remember { mutableStateOf(currentPage.toString()) }
    var searchQuery by remember { mutableStateOf("") }
    val surahs = remember { MushafPageRepository.getSurahList() }

    val filteredSurahs = remember(searchQuery, surahs) {
        if (searchQuery.isBlank()) {
            surahs
        } else {
            val cleanQ = FuzzyMatcher.normalizeArabic(searchQuery)
            surahs.filter { s ->
                FuzzyMatcher.normalizeArabic(s.name).contains(cleanQ) ||
                    s.number.toString() == searchQuery.trim()
            }
        }
    }

    val colors = MaterialTheme.colorScheme
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.surface,
        titleContentColor = colors.onSurface,
        textContentColor = colors.onSurface,
        shape = RoundedCornerShape(20.dp),
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("إغلاق", color = colors.primary, fontWeight = FontWeight.Medium)
            }
        },
        title = {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                Text(
                    text = "الانتقال السريع إلى سورة أو صفحة",
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Bold,
                    color = colors.onSurface,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        text = {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(380.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedTextField(
                            value = pageInput,
                            onValueChange = { pageInput = it.filter { ch -> ch.isDigit() }.take(3) },
                            label = { Text("رقم الصفحة (1 - 604)", fontSize = 12.sp) },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            singleLine = true,
                            shape = RoundedCornerShape(12.dp),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = colors.primary,
                                unfocusedBorderColor = colors.outline,
                                focusedLabelColor = colors.primary,
                                cursorColor = colors.primary
                            ),
                            modifier = Modifier.weight(1f)
                        )
                        Button(
                            onClick = {
                                val target = pageInput.toIntOrNull()?.coerceIn(1, 604) ?: currentPage
                                val firstVerse = MushafPageRepository.getPageVerses(target).firstOrNull()
                                onSelectPage(
                                    target,
                                    firstVerse?.surah ?: 1,
                                    firstVerse?.ayah ?: 1
                                )
                            },
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = colors.primary,
                                contentColor = colors.onPrimary
                            )
                        ) {
                            Text("انتقال", fontWeight = FontWeight.Bold)
                        }
                    }

                    Spacer(modifier = Modifier.height(8.dp))

                    OutlinedTextField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it },
                        label = { Text("بحث باسم السورة أو رقمها...", fontSize = 12.sp) },
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = colors.primary,
                            unfocusedBorderColor = colors.outline,
                            focusedLabelColor = colors.primary,
                            cursorColor = colors.primary
                        ),
                        modifier = Modifier.fillMaxWidth()
                    )

                    Spacer(modifier = Modifier.height(10.dp))

                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        items(filteredSurahs) { surah ->
                            Surface(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        onSelectPage(surah.startPage, surah.number, 1)
                                    },
                                shape = RoundedCornerShape(12.dp),
                                color = colors.surfaceVariant
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 12.dp, vertical = 9.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "${surah.number}. ${surah.name}",
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 14.sp,
                                        color = colors.onSurface
                                    )
                                    Text(
                                        text = "ص ${surah.startPage} (${surah.verseCount} آية)",
                                        fontSize = 12.sp,
                                        color = colors.secondary,
                                        fontWeight = FontWeight.Medium
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    )
}
