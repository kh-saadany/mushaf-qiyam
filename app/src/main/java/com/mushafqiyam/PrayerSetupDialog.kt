package com.mushafqiyam

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.mushafqiyam.ui.theme.AppThemeMode

@Composable
fun PrayerSetupDialog(
    savedBookmark: Triple<Int, Int, Int>?, // (page, surah, ayah)
    initialConfig: PrayerSessionConfig = PrayerSessionConfig(totalRakahs = 2, isQiyamMode = true),
    appVersion: String = MainActivity.APP_VERSION,
    themeMode: AppThemeMode = AppThemeMode.SYSTEM,
    onThemeModeChange: (AppThemeMode) -> Unit = {},
    onDismiss: () -> Unit,
    onSaveOnly: ((PrayerSessionConfig) -> Unit)? = null,
    onCheckForUpdate: () -> Unit = {},
    onStartPrayer: (PrayerSessionConfig) -> Unit
) {
    val colors = MaterialTheme.colorScheme

    val initialR1 = initialConfig.plans.getOrNull(0) ?: RakahPlan(RakahPlanType.CONTINUE_PREVIOUS)
    val initialR2 = initialConfig.plans.getOrNull(1) ?: RakahPlan(RakahPlanType.CONTINUE_PREVIOUS)

    // Plans for rakahs 1 and 2 (Prayer mode always operates as continuous 2x2 Qiyam)
    var r1Type by remember(initialConfig) { mutableStateOf(initialR1.planType) }
    var r1Surah by remember(initialConfig) {
        mutableIntStateOf(
            if (initialR1.planType == RakahPlanType.CUSTOM_SURAH_AYAH) initialR1.targetSurah
            else (savedBookmark?.second ?: 2)
        )
    }
    var r1Ayah by remember(initialConfig) {
        mutableIntStateOf(
            if (initialR1.planType == RakahPlanType.CUSTOM_SURAH_AYAH) initialR1.targetAyah
            else (savedBookmark?.third ?: 1)
        )
    }

    var r2Type by remember(initialConfig) { mutableStateOf(initialR2.planType) }
    var r2Surah by remember(initialConfig) {
        mutableIntStateOf(
            if (initialR2.planType == RakahPlanType.CUSTOM_SURAH_AYAH) initialR2.targetSurah else 2
        )
    }
    var r2Ayah by remember(initialConfig) {
        mutableIntStateOf(
            if (initialR2.planType == RakahPlanType.CUSTOM_SURAH_AYAH) initialR2.targetAyah else 1
        )
    }

    val buildConfig: () -> PrayerSessionConfig = {
        PrayerSessionConfig(
            totalRakahs = 2,
            isQiyamMode = true,
            plans = listOf(
                RakahPlan(r1Type, r1Surah, r1Ayah),
                RakahPlan(r2Type, r2Surah, r2Ayah)
            )
        )
    }

    val allSurahs = remember { MushafPageRepository.getSurahList() }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth(0.94f)
                .wrapContentHeight()
                .padding(vertical = 20.dp),
            shape = RoundedCornerShape(20.dp),
            color = colors.surface,
            border = BorderStroke(1.dp, colors.outline.copy(alpha = 0.6f)),
            shadowElevation = 8.dp
        ) {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .padding(20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = "الإعدادات",
                        fontSize = 22.sp,
                        fontWeight = FontWeight.Bold,
                        color = colors.primary,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth()
                    )

                    Spacer(modifier = Modifier.height(4.dp))

                    Text(
                        text = "اضبط المظهر وخطة التلاوة بعد سورة الفاتحة",
                        fontSize = 13.sp,
                        color = colors.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth()
                    )

                    Spacer(modifier = Modifier.height(14.dp))

                    // Appearance / Theme Mode Selector
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(14.dp),
                        color = colors.surfaceVariant,
                        border = BorderStroke(1.dp, colors.outline.copy(alpha = 0.5f))
                    ) {
                        Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
                            Text(
                                text = "المظهر",
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold,
                                color = colors.onSurface
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                listOf(
                                    AppThemeMode.SYSTEM to "تلقائي",
                                    AppThemeMode.LIGHT to "نهاري",
                                    AppThemeMode.SEPIA to "دافئ",
                                    AppThemeMode.DARK to "ليلي"
                                ).forEach { (mode, label) ->
                                    val selected = themeMode == mode
                                    Box(
                                        modifier = Modifier
                                            .weight(1f)
                                            .clip(RoundedCornerShape(10.dp))
                                            .background(if (selected) colors.primary else colors.surface)
                                            .border(
                                                1.dp,
                                                if (selected) colors.primary else colors.outline.copy(alpha = 0.6f),
                                                RoundedCornerShape(10.dp)
                                            )
                                            .clickable { onThemeModeChange(mode) }
                                            .padding(vertical = 7.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(
                                            text = label,
                                            fontSize = 12.sp,
                                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                            color = if (selected) colors.onPrimary else colors.onSurface
                                        )
                                    }
                                }
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(18.dp))

                    // Rak'ah Recitation Plans (Prayer mode always continues 2x2 Qiyam automatically)
                    Text(
                        text = "في وضع الصلاة:",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                        color = colors.onSurface,
                        modifier = Modifier.fillMaxWidth()
                    )

                    Spacer(modifier = Modifier.height(10.dp))

                    // Rak'ah 1 Card
                    RakahPlanCard(
                        rakahIndex = 1,
                        isFirstRakah = true,
                        selectedType = r1Type,
                        onTypeChange = { r1Type = it },
                        surahNumber = r1Surah,
                        onSurahChange = { r1Surah = it; r1Ayah = 1 },
                        ayahNumber = r1Ayah,
                        onAyahChange = { r1Ayah = it },
                        savedBookmark = savedBookmark,
                        allSurahs = allSurahs
                    )

                    Spacer(modifier = Modifier.height(12.dp))
                    RakahPlanCard(
                        rakahIndex = 2,
                        isFirstRakah = false,
                        selectedType = r2Type,
                        onTypeChange = { r2Type = it },
                        surahNumber = r2Surah,
                        onSurahChange = { r2Surah = it; r2Ayah = 1 },
                        ayahNumber = r2Ayah,
                        onAyahChange = { r2Ayah = it },
                        savedBookmark = savedBookmark,
                        allSurahs = allSurahs
                    )

                    Spacer(modifier = Modifier.height(24.dp))

                    // 3. Actions Row
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        OutlinedButton(
                            onClick = {
                                if (onSaveOnly != null) {
                                    onSaveOnly(buildConfig())
                                } else {
                                    onDismiss()
                                }
                            },
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp),
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, colors.outline)
                        ) {
                            Text(
                                text = if (onSaveOnly != null) "حفظ" else "إلغاء",
                                fontSize = 15.sp,
                                color = colors.onSurface
                            )
                        }

                        Button(
                            onClick = {
                                onStartPrayer(buildConfig())
                            },
                            modifier = Modifier
                                .weight(1.5f)
                                .height(48.dp),
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = colors.primary,
                                contentColor = colors.onPrimary
                            )
                        ) {
                            Text("بدء الصلاة", fontSize = 15.sp, fontWeight = FontWeight.Bold)
                        }
                    }

                    Spacer(modifier = Modifier.height(16.dp))

                    // App Information & Update Checker Card
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(14.dp),
                        color = colors.surfaceVariant,
                        border = BorderStroke(1.dp, colors.outline.copy(alpha = 0.5f))
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column {
                                Text(
                                    text = "مصحف القيام",
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 14.sp,
                                    color = colors.onSurface
                                )
                                Text(
                                    text = "الإصدار: $appVersion",
                                    fontSize = 12.sp,
                                    color = colors.onSurfaceVariant
                                )
                            }

                            OutlinedButton(
                                onClick = onCheckForUpdate,
                                shape = RoundedCornerShape(10.dp),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                                border = BorderStroke(1.dp, colors.primary),
                                colors = ButtonDefaults.outlinedButtonColors(contentColor = colors.primary)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Refresh,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = "التحقق من التحديث",
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Medium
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
private fun RakahPlanCard(
    rakahIndex: Int,
    isFirstRakah: Boolean,
    selectedType: RakahPlanType,
    onTypeChange: (RakahPlanType) -> Unit,
    surahNumber: Int,
    onSurahChange: (Int) -> Unit,
    ayahNumber: Int,
    onAyahChange: (Int) -> Unit,
    savedBookmark: Triple<Int, Int, Int>?,
    allSurahs: List<MushafPageRepository.SurahInfo>
) {
    val colors = MaterialTheme.colorScheme
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        color = colors.surfaceVariant,
        border = BorderStroke(1.dp, colors.outline.copy(alpha = 0.5f))
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Text(
                text = "الركعة $rakahIndex",
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold,
                color = colors.secondary
            )

            Spacer(modifier = Modifier.height(8.dp))

            if (isFirstRakah) {
                // Option 1: Continue from saved bookmark
                val bookmarkText = if (savedBookmark != null && savedBookmark.second > 1) {
                    val sName = MushafPageRepository.getSurahName(savedBookmark.second)
                    "البدء من آخر آية توقفت عندها [$sName آية ${savedBookmark.third} - ص ${savedBookmark.first}]"
                } else {
                    "البدء من آخر آية توقفت عندها [سورة البقرة آية 1 - ص 2]"
                }

                PlanOptionRow(
                    title = bookmarkText,
                    selected = (selectedType == RakahPlanType.CONTINUE_PREVIOUS),
                    onClick = { onTypeChange(RakahPlanType.CONTINUE_PREVIOUS) }
                )

                Spacer(modifier = Modifier.height(4.dp))

                PlanOptionRow(
                    title = "اختيار السورة والآية",
                    selected = (selectedType == RakahPlanType.CUSTOM_SURAH_AYAH),
                    onClick = { onTypeChange(RakahPlanType.CUSTOM_SURAH_AYAH) }
                )

                Spacer(modifier = Modifier.height(4.dp))

                PlanOptionRow(
                    title = "اكتشاف صوتي تلقائي",
                    selected = (selectedType == RakahPlanType.AUTO_DISCOVERY),
                    onClick = { onTypeChange(RakahPlanType.AUTO_DISCOVERY) }
                )
            } else {
                PlanOptionRow(
                    title = "استكمال تلقائي من حيث انتهت الركعة السابقة",
                    selected = (selectedType == RakahPlanType.CONTINUE_PREVIOUS),
                    onClick = { onTypeChange(RakahPlanType.CONTINUE_PREVIOUS) }
                )

                Spacer(modifier = Modifier.height(4.dp))

                PlanOptionRow(
                    title = "اختيار السورة والآية",
                    selected = (selectedType == RakahPlanType.CUSTOM_SURAH_AYAH),
                    onClick = { onTypeChange(RakahPlanType.CUSTOM_SURAH_AYAH) }
                )

                Spacer(modifier = Modifier.height(4.dp))

                PlanOptionRow(
                    title = "اكتشاف صوتي تلقائي",
                    selected = (selectedType == RakahPlanType.AUTO_DISCOVERY),
                    onClick = { onTypeChange(RakahPlanType.AUTO_DISCOVERY) }
                )
            }

            // If Custom Surah/Ayah selected, show dropdown/stepper
            if (selectedType == RakahPlanType.CUSTOM_SURAH_AYAH) {
                Spacer(modifier = Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    // Surah Picker Trigger Box
                    var showSurahPicker by remember { mutableStateOf(false) }
                    val currentSurahInfo = allSurahs.firstOrNull { it.number == surahNumber } ?: allSurahs.firstOrNull()

                    Box(
                        modifier = Modifier
                            .weight(1.5f)
                            .height(46.dp)
                            .border(1.dp, colors.outline, RoundedCornerShape(10.dp))
                            .clip(RoundedCornerShape(10.dp))
                            .background(colors.surface)
                            .clickable { showSurahPicker = true }
                            .padding(horizontal = 10.dp),
                        contentAlignment = Alignment.CenterStart
                    ) {
                        Row(
                            modifier = Modifier.fillMaxSize(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = currentSurahInfo?.name ?: "سورة $surahNumber",
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Medium,
                                color = colors.onSurface
                            )
                            Icon(Icons.Default.ArrowDropDown, contentDescription = null, tint = colors.onSurfaceVariant)
                        }
                    }

                    if (showSurahPicker) {
                        SurahSelectionDialog(
                            allSurahs = allSurahs,
                            onDismiss = { showSurahPicker = false },
                            onSelectSurah = { sNum ->
                                onSurahChange(sNum)
                                showSurahPicker = false
                            }
                        )
                    }

                    // Ayah Number Direct Input + Stepper
                    val maxAyahs = currentSurahInfo?.verseCount ?: 286
                    Row(
                        modifier = Modifier
                            .weight(1.1f)
                            .height(46.dp)
                            .border(1.dp, colors.outline, RoundedCornerShape(10.dp))
                            .clip(RoundedCornerShape(10.dp))
                            .background(colors.surface)
                            .padding(horizontal = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        IconButton(
                            onClick = { if (ayahNumber > 1) onAyahChange(ayahNumber - 1) },
                            modifier = Modifier.size(28.dp)
                        ) {
                            Text("-", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = colors.onSurface)
                        }

                        var textVal by remember(ayahNumber) { mutableStateOf(ayahNumber.toString()) }

                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("آية ", fontSize = 11.sp, color = colors.onSurfaceVariant)
                            BasicTextField(
                                value = textVal,
                                onValueChange = { newStr ->
                                    val digits = newStr.filter { it.isDigit() }
                                    textVal = digits
                                    val parsed = digits.toIntOrNull()
                                    if (parsed != null && parsed in 1..maxAyahs) {
                                        onAyahChange(parsed)
                                    }
                                },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                singleLine = true,
                                textStyle = TextStyle(
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold,
                                    textAlign = TextAlign.Center,
                                    color = colors.primary
                                ),
                                modifier = Modifier.width(36.dp)
                            )
                        }

                        IconButton(
                            onClick = { if (ayahNumber < maxAyahs) onAyahChange(ayahNumber + 1) },
                            modifier = Modifier.size(28.dp)
                        ) {
                            Text("+", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = colors.onSurface)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PlanOptionRow(
    title: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .clickable { onClick() }
            .padding(vertical = 4.dp, horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        RadioButton(
            selected = selected,
            onClick = onClick,
            colors = RadioButtonDefaults.colors(
                selectedColor = colors.primary,
                unselectedColor = colors.onSurfaceVariant
            ),
            modifier = Modifier.size(24.dp)
        )
        Spacer(modifier = Modifier.width(8.dp))
        Text(
            text = title,
            fontSize = 13.sp,
            color = if (selected) colors.primary else colors.onSurface,
            fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal
        )
    }
}

@Composable
private fun SurahSelectionDialog(
    allSurahs: List<MushafPageRepository.SurahInfo>,
    onDismiss: () -> Unit,
    onSelectSurah: (Int) -> Unit
) {
    var searchQuery by remember { mutableStateOf("") }
    val filteredSurahs = remember(searchQuery, allSurahs) {
        if (searchQuery.isBlank()) {
            allSurahs
        } else {
            val cleanQ = FuzzyMatcher.normalizeArabic(searchQuery)
            allSurahs.filter { s ->
                FuzzyMatcher.normalizeArabic(s.name).contains(cleanQ) ||
                    s.number.toString() == searchQuery.trim()
            }
        }
    }

    val colors = MaterialTheme.colorScheme
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth(0.90f)
                .height(480.dp),
            shape = RoundedCornerShape(20.dp),
            color = colors.surface,
            border = BorderStroke(1.dp, colors.outline.copy(alpha = 0.6f)),
            shadowElevation = 8.dp
        ) {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(16.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "اختر السورة",
                            fontSize = 17.sp,
                            fontWeight = FontWeight.Bold,
                            color = colors.primary
                        )
                        IconButton(onClick = onDismiss, modifier = Modifier.size(32.dp)) {
                            Icon(Icons.Default.Close, contentDescription = "إغلاق", tint = colors.onSurfaceVariant)
                        }
                    }

                    Spacer(modifier = Modifier.height(10.dp))

                    OutlinedTextField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it },
                        placeholder = { Text("ابحث باسم السورة أو رقمها...", fontSize = 13.sp) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = colors.primary,
                            unfocusedBorderColor = colors.outline,
                            cursorColor = colors.primary
                        )
                    )

                    Spacer(modifier = Modifier.height(10.dp))

                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        items(filteredSurahs, key = { it.number }) { surah ->
                            Surface(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { onSelectSurah(surah.number) },
                                shape = RoundedCornerShape(12.dp),
                                color = colors.surfaceVariant
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 12.dp, vertical = 10.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "${surah.number}. ${surah.name}",
                                        fontWeight = FontWeight.Medium,
                                        fontSize = 14.sp,
                                        color = colors.onSurface
                                    )
                                    Text(
                                        text = "${surah.verseCount} آية (ص ${surah.startPage})",
                                        fontSize = 12.sp,
                                        color = colors.secondary
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
