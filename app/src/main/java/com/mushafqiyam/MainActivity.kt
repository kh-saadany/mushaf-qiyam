package com.mushafqiyam

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import android.widget.Toast
import com.mushafqiyam.data.BookmarkRepository
import com.mushafqiyam.ui.AppScreen
import com.mushafqiyam.ui.WelcomeScreen
import com.mushafqiyam.ui.BookmarksScreen
import com.mushafqiyam.ui.SearchScreen
import com.mushafqiyam.ui.theme.AppThemeMode
import com.mushafqiyam.ui.theme.LocalMushafColors
import com.mushafqiyam.ui.theme.MushafQiyamTheme
import com.mushafqiyam.ui.theme.ThemePreferences
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.outlined.AutoStories
import androidx.compose.material.icons.outlined.BookmarkAdd
import androidx.compose.material.icons.outlined.Bookmarks
import androidx.compose.material.icons.outlined.BrightnessMedium
import androidx.compose.material.icons.outlined.DarkMode
import androidx.compose.material.icons.outlined.FormatLineSpacing
import androidx.compose.material.icons.outlined.LightMode
import androidx.compose.material.icons.outlined.MenuBook
import androidx.compose.material.icons.outlined.MicNone
import androidx.compose.material.icons.outlined.PowerSettingsNew
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import com.mushafqiyam.asr.TilawaModelManager
import com.mushafqiyam.asr.TilawaModelTier
import com.mushafqiyam.ui.UpdateCheckerDialog
import com.mushafqiyam.update.AppUpdateChecker
import com.mushafqiyam.update.UpdateCheckResult
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

sealed class ReaderTarget {
    data object Discovery : ReaderTarget()
    data class SpecificVerse(val page: Int, val surah: Int, val ayah: Int) : ReaderTarget()
    data object Prayer : ReaderTarget()
}

data class LiveSystemInsets(
    val left: Int = 0,
    val top: Int = 0,
    val right: Int = 0,
    val bottom: Int = 0
)

class MainActivity : ComponentActivity() {

    companion object {
        private const val TAG = "MushafQiyam"
        const val APP_VERSION = "0.8.1.3"

        @Volatile
        private var sharedAudioRecognizer: AudioRecognizer? = null
    }

    private var liveSystemInsets by mutableStateOf(LiveSystemInsets())

    private fun getOrCreateAudioRecognizer(): AudioRecognizer {
        var recognizer = sharedAudioRecognizer
        if (recognizer == null) {
            recognizer = AudioRecognizer(applicationContext)
            sharedAudioRecognizer = recognizer
        }
        return recognizer
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        CrashHandler.init(this)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        try {
            // Do NOT force setDecorFitsSystemWindows(false) on Android 7-14 so the OS keeps
            // the window outside the 3-button nav bar in portrait & landscape automatically.
            // On Android 15+ (where edge-to-edge is enforced by the OS), the listener on
            // android.R.id.content below supplies exact live left/top/right/bottom insets
            // on every rotation (even with android:configChanges).
            WindowCompat.getInsetsController(window, window.decorView).apply {
                isAppearanceLightStatusBars = true
                isAppearanceLightNavigationBars = true
            }
        } catch (_: Throwable) {}
        AppLogger.i(TAG, "Mushaf Qiyam App Started (Version: $APP_VERSION)")

        // Fast metadata init (< 10ms) for Surah names, verse counts, and page index
        MushafPageRepository.initMetadataLight(this)

        setContent {
            var themeMode by remember {
                mutableStateOf(ThemePreferences.loadThemeMode(this@MainActivity))
            }
            MushafQiyamTheme(themeMode = themeMode) {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background
                ) {
                    MainAppScreen(
                        getAudioRecognizer = { getOrCreateAudioRecognizer() },
                        themeMode = themeMode,
                        onThemeModeChange = { newMode ->
                            themeMode = newMode
                            ThemePreferences.saveThemeMode(this@MainActivity, newMode)
                        },
                        liveSystemInsets = liveSystemInsets
                    )
                }
            }
        }

        findViewById<android.view.View>(android.R.id.content)?.let { contentView ->
            ViewCompat.setOnApplyWindowInsetsListener(contentView) { _, insets ->
                val bars = insets.getInsets(
                    WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
                )
                liveSystemInsets = LiveSystemInsets(bars.left, bars.top, bars.right, bars.bottom)
                insets
            }
            ViewCompat.requestApplyInsets(contentView)
        }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        findViewById<android.view.View>(android.R.id.content)?.let { contentView ->
            contentView.post { ViewCompat.requestApplyInsets(contentView) }
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        sharedAudioRecognizer?.apply {
            onAudioLevel = null
            onPartialResult = null
            onMemoryUpdate = null
            onError = null
            stopListening()
        }
        if (isFinishing) {
            sharedAudioRecognizer?.release()
            sharedAudioRecognizer = null
            AppLogger.i(TAG, "Mushaf Qiyam App Destroyed (finishing; engine released)")
        } else {
            AppLogger.i(TAG, "Mushaf Qiyam Activity Recreated (keeping engine warm)")
        }
    }
}

@Composable
fun MainAppScreen(
    getAudioRecognizer: () -> AudioRecognizer,
    themeMode: AppThemeMode = AppThemeMode.LIGHT,
    onThemeModeChange: (AppThemeMode) -> Unit = {},
    liveSystemInsets: LiveSystemInsets = LiveSystemInsets()
) {
    val context = LocalContext.current
    val activity = context as? ComponentActivity
    val coroutineScope = rememberCoroutineScope()
    val prefs = remember { context.getSharedPreferences("mushaf_prefs", Context.MODE_PRIVATE) }

    var currentScreen by remember { mutableStateOf<AppScreen>(AppScreen.Welcome) }
    var readerTarget by remember { mutableStateOf<ReaderTarget>(ReaderTarget.Discovery) }
    var isInitializingReaderEngine by remember { mutableStateOf(false) }
    var audioRecognizer: AudioRecognizer? by remember { mutableStateOf(null) }

    // Persistent Recitation Bookmark: load from SharedPreferences
    var savedBookmark by remember {
        val p = prefs.getInt("last_saved_page", 1)
        val s = prefs.getInt("last_saved_surah", 1)
        val a = prefs.getInt("last_saved_ayah", 1)
        mutableStateOf(Triple(p, s, a))
    }

    val saveBookmark: (Int, Int, Int) -> Unit = { p, s, a ->
        val gIdx = MushafPageRepository.getGlobalVerseIndex(s, a)
        prefs.edit()
            .putInt("last_saved_page", p)
            .putInt("last_saved_surah", s)
            .putInt("last_saved_ayah", a)
            .putInt("last_saved_global_verse", gIdx)
            .apply()
        savedBookmark = Triple(p, s, a)
        AppLogger.i("Bookmark", "Saved persistent bookmark: [Surah $s: Ayah $a, Page $p, GlobalVerse=$gIdx]")
    }

    val saveNextVerseAsBookmark: (Int, Int) -> Unit = { lastSurah, lastAyah ->
        val gIdx = MushafPageRepository.getGlobalVerseIndex(lastSurah, lastAyah)
        val nextV = if (gIdx >= 6235) { // 114:6 is index 6235
            MushafPageRepository.getVerse(2, 1) // Wrap around to Al-Baqarah 2:1
        } else {
            MushafPageRepository.getVerseByGlobalIndex(gIdx + 1) ?: MushafPageRepository.getVerse(2, 1)
        }
        if (nextV != null) {
            saveBookmark(nextV.page, nextV.surah, nextV.ayah)
            AppLogger.i("Bookmark", "Advanced next-verse bookmark saved: [Surah ${nextV.surahName}: Ayah ${nextV.ayah}, Page ${nextV.page}]")
        }
    }

    var isListening by remember { mutableStateOf(false) }
    var engineStatus by remember { mutableStateOf("⏳ جاري تهيئة المصحف والمحرك...") }
    var recognizedText by remember { mutableStateOf("") }
    var audioLevel by remember { mutableFloatStateOf(0f) }

    // Mushaf Viewer & Full-Mushaf Tracking State initialized from saved bookmark
    var currentPage by remember { mutableIntStateOf(savedBookmark.first) }
    var activeSurah by remember { mutableIntStateOf(savedBookmark.second) }
    var activeAyah by remember { mutableIntStateOf(savedBookmark.third) }
    var activeWordProgress by remember { mutableFloatStateOf(0f) }
    var isDiscoveryMode by remember { mutableStateOf(true) }
    var isScrollMode by remember { mutableStateOf(false) } // Default: Horizontal page flip mode
    var activeLineNumber by remember { mutableIntStateOf(1) }
    var activeLinePage by remember { mutableIntStateOf(savedBookmark.first) }

    // Smart Prayer Session Manager State
    val prayerManager = remember { PrayerSessionManager() }
    var savedPrayerConfig by remember {
        val r1TypeName = prefs.getString("prayer_r1_type", RakahPlanType.CONTINUE_PREVIOUS.name)
        val r2TypeName = prefs.getString("prayer_r2_type", RakahPlanType.CONTINUE_PREVIOUS.name)
        val r1Type = runCatching { RakahPlanType.valueOf(r1TypeName ?: "") }.getOrDefault(RakahPlanType.CONTINUE_PREVIOUS)
        val r2Type = runCatching { RakahPlanType.valueOf(r2TypeName ?: "") }.getOrDefault(RakahPlanType.CONTINUE_PREVIOUS)
        val r1Surah = prefs.getInt("prayer_r1_surah", savedBookmark.second).coerceIn(1, 114)
        val r1Ayah = prefs.getInt("prayer_r1_ayah", savedBookmark.third).coerceAtLeast(1)
        val r2Surah = prefs.getInt("prayer_r2_surah", 2).coerceIn(1, 114)
        val r2Ayah = prefs.getInt("prayer_r2_ayah", 1).coerceAtLeast(1)
        mutableStateOf(
            PrayerSessionConfig(
                totalRakahs = 2,
                isQiyamMode = true,
                plans = listOf(
                    RakahPlan(r1Type, r1Surah, r1Ayah),
                    RakahPlan(r2Type, r2Surah, r2Ayah)
                )
            )
        )
    }
    val savePrayerConfig: (PrayerSessionConfig) -> Unit = { config ->
        val p1 = config.plans.getOrNull(0) ?: RakahPlan(RakahPlanType.CONTINUE_PREVIOUS)
        val p2 = config.plans.getOrNull(1) ?: RakahPlan(RakahPlanType.CONTINUE_PREVIOUS)
        val normalized = PrayerSessionConfig(
            totalRakahs = 2,
            isQiyamMode = true,
            plans = listOf(p1, p2)
        )
        savedPrayerConfig = normalized
        prefs.edit()
            .putString("prayer_r1_type", p1.planType.name)
            .putInt("prayer_r1_surah", p1.targetSurah)
            .putInt("prayer_r1_ayah", p1.targetAyah)
            .putString("prayer_r2_type", p2.planType.name)
            .putInt("prayer_r2_surah", p2.targetSurah)
            .putInt("prayer_r2_ayah", p2.targetAyah)
            .apply()
    }
    var prayerBannerText by remember { mutableStateOf<String?>(null) }
    var showPrayerSetupDialog by remember { mutableStateOf(false) }
    var showQiyamNextPairDialog by remember { mutableStateOf(false) }
    var hasRecitedAnyVerse by remember { mutableStateOf(false) }
    var lastMatchedSpeechTimeMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var lastActiveRecitationStreamTimeMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var pendingCrashReport by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(Unit) {
        pendingCrashReport = CrashHandler.getPendingCrashReport(context)
    }

    // Phase 3 In-App Update Checker & Voice Search States
    var updateCheckState by remember { mutableStateOf<UpdateCheckResult>(UpdateCheckResult.Idle) }
    var isVoiceSearching by remember { mutableStateOf(false) }
    var voiceSearchText by remember { mutableStateOf("") }
    var lastVoiceSpeechTimeMs by remember { mutableLongStateOf(0L) }

    BackHandler(enabled = currentScreen != AppScreen.Welcome) {
        if (currentScreen == AppScreen.Reading) {
            if (prayerManager.appMode == AppMode.FREE_READING) {
                if (hasRecitedAnyVerse && activeWordProgress >= 0.65f) {
                    saveNextVerseAsBookmark(activeSurah, activeAyah)
                } else {
                    saveBookmark(currentPage, activeSurah, activeAyah)
                }
            } else {
                prayerManager.exitPrayerMode()
                prayerBannerText = null
            }
            audioRecognizer?.stopListening()
            isListening = false
            currentScreen = AppScreen.Welcome
        } else {
            if (currentScreen == AppScreen.Search && isVoiceSearching) {
                audioRecognizer?.stopListening()
                isVoiceSearching = false
            }
            currentScreen = AppScreen.Welcome
        }
    }

    LaunchedEffect(isScrollMode) {
        activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR
    }

    var hasMicPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.RECORD_AUDIO
            ) == PackageManager.PERMISSION_GRANTED
        )
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { isGranted ->
        hasMicPermission = isGranted
        if (isGranted) {
            AppLogger.i("UI", "Microphone permission granted")
            if (currentScreen == AppScreen.Reading) {
                val started = audioRecognizer?.startListening() == true
                isListening = started
            } else if (currentScreen == AppScreen.Search) {
                voiceSearchText = ""
                lastVoiceSpeechTimeMs = System.currentTimeMillis()
                val started = audioRecognizer?.startListening() == true
                isVoiceSearching = started
            }
        } else {
            AppLogger.w("UI", "Microphone permission denied by user")
        }
    }

    // Voice Search Silence Auto-Stop: automatically stops mic after 3500ms of post-speech silence while freezing results
    LaunchedEffect(isVoiceSearching, voiceSearchText, lastVoiceSpeechTimeMs) {
        if (isVoiceSearching && voiceSearchText.isNotBlank()) {
            while (isVoiceSearching) {
                delay(500)
                if (System.currentTimeMillis() - lastVoiceSpeechTimeMs >= 3500) {
                    audioRecognizer?.stopListening()
                    isVoiceSearching = false
                    break
                }
            }
        }
    }

    val warmupDeferred = remember { CompletableDeferred<Unit>() }

    // Startup Engine Warmup: One-time background initialization over WelcomeScreen (Strictly NO mic/AudioRecord)
    LaunchedEffect(Unit) {
        if (audioRecognizer == null) {
            audioRecognizer = getAudioRecognizer()
        }
        val needsInit = !MushafPageRepository.isReaderAssetsInitialized || !(audioRecognizer?.isEngineInitialized == true)
        if (needsInit) {
            isInitializingReaderEngine = true
        }
        try {
            withContext(Dispatchers.IO) {
                if (!MushafPageRepository.isReaderAssetsInitialized) {
                    MushafPageRepository.initReaderAssets(context) { progressMsg ->
                        engineStatus = progressMsg
                    }
                }
                if (!QuranVocabularyFilter.isInitialized) {
                    engineStatus = "⏳ جاري بناء الفهرس العكسي لكامل المصحف (6,236 آية)..."
                    QuranVocabularyFilter.initializeFullMushaf(MushafPageRepository.getAllVerses())
                }
                if (!(audioRecognizer?.isEngineInitialized == true)) {
                    engineStatus = "⏳ جاري تهيئة محرك Tilawa v3 الفونيمي..."
                    audioRecognizer?.initEngine("tilawa_v3_model")
                }
                val asrOk = audioRecognizer?.isEngineInitialized == true
                val pageCount = MushafPageRepository.getAvailableLocalPageCount(context)
                engineStatus = if (asrOk) {
                    "✅ المحرك جاهز (6,236 آية) | الصفحات المحفوظة: $pageCount / 604"
                } else {
                    "⚠️ المحرك بوضع الحماية | الصفحات المحفوظة: $pageCount / 604"
                }
            }
        } catch (e: Exception) {
            AppLogger.e("MainActivity", "Startup warmup failed: ${e.message}", e)
        } finally {
            warmupDeferred.complete(Unit)
            withContext(Dispatchers.Main) {
                isInitializingReaderEngine = false
            }
        }
    }

    // Entering Reading Screen: awaits warmup completion, applies readerTarget, starts audio recording
    LaunchedEffect(currentScreen) {
        if (currentScreen == AppScreen.Reading) {
            warmupDeferred.await()

            withContext(Dispatchers.IO) {
                when (val target = readerTarget) {
                    is ReaderTarget.SpecificVerse -> {
                        withContext(Dispatchers.Main) {
                            prayerManager.exitPrayerMode()
                            prayerBannerText = null
                            currentPage = target.page
                            activeSurah = target.surah
                            activeAyah = target.ayah
                            activeWordProgress = 0f
                            activeLineNumber = -1
                            activeLinePage = target.page
                        }
                        QuranVocabularyFilter.resetPointerToSurahAyah(target.surah, target.ayah)
                        isDiscoveryMode = false
                    }
                    is ReaderTarget.Discovery -> {
                        withContext(Dispatchers.Main) {
                            prayerManager.exitPrayerMode()
                            prayerBannerText = null
                        }
                        val savedGIdx = MushafPageRepository.getGlobalVerseIndex(savedBookmark.second, savedBookmark.third)
                        if (savedGIdx > 0) {
                            QuranVocabularyFilter.setLastNonFatihahVerseIndex(savedGIdx)
                        }
                        QuranVocabularyFilter.enterDiscoveryMode("Initial Startup")
                        isDiscoveryMode = true
                    }
                    is ReaderTarget.Prayer -> {
                        // Handled by PrayerSessionManager
                    }
                }

                if (hasMicPermission && !isListening) {
                    withContext(Dispatchers.Main) {
                        val started = audioRecognizer?.startListening() == true
                        isListening = started
                    }
                }
            }
        }
    }

    LaunchedEffect(currentPage) {
        QuranVocabularyFilter.currentDisplayedPage = currentPage
    }

    var graceEmptyFrames by remember { mutableIntStateOf(0) }

    // Page-Turn FSM and Anti-Jitter Hysteresis State
    var pendingTargetPage by remember { mutableIntStateOf(-1) }
    var pendingPageConfirmCount by remember { mutableIntStateOf(0) }
    var lastPageTurnTimeMs by remember { mutableLongStateOf(0L) }
    var earlyTurnTriggeredForPage by remember { mutableIntStateOf(-1) }

    var lastLineChangeTimeMs by remember { mutableLongStateOf(0L) }
    var backwardConfirmFrames by remember { mutableIntStateOf(0) }

    val executePrayerAction: (PrayerAction) -> Unit = { action ->
        when (action) {
            is PrayerAction.JumpToVerse -> {
                currentPage = action.page
                activeSurah = action.surah
                activeAyah = action.ayah
                activeWordProgress = 0f
                val candidateLine = MushafPageRepository.findAyahLinesOnPage(action.page, action.surah, action.ayah, 0f).first?.lineNumber
                activeLinePage = action.page
                activeLineNumber = candidateLine ?: 1
                if (action.resetTracking) {
                    QuranVocabularyFilter.resetPointerToSurahAyah(action.surah, action.ayah)
                    isDiscoveryMode = false
                }
                prayerBannerText = prayerManager.topBannerText
            }
            is PrayerAction.EnterDiscovery -> {
                QuranVocabularyFilter.enterDiscoveryMode("Prayer plan auto discovery")
                isDiscoveryMode = true
                prayerBannerText = prayerManager.topBannerText
            }
            is PrayerAction.StopListening -> {
                audioRecognizer?.stopListening()
                isListening = false
                prayerBannerText = prayerManager.topBannerText
            }
            is PrayerAction.ShowQiyamNextPairDialog -> {
                showQiyamNextPairDialog = true
                currentPage = 1
                activeSurah = 1
                activeAyah = 1
                activeWordProgress = 0f
                activeLineNumber = 1
                activeLinePage = 1
                QuranVocabularyFilter.resetPointerToSurahAyah(1, 1)
                isDiscoveryMode = false
                prayerBannerText = prayerManager.topBannerText
            }
            is PrayerAction.NoAction -> {
                prayerBannerText = prayerManager.topBannerText
            }
        }
    }

    LaunchedEffect(isListening, prayerManager.appMode) {
        while (isListening && prayerManager.appMode == AppMode.PRAYER) {
            delay(1000L)
            val action = prayerManager.checkSilenceRuku(
                lastMatchedSpeechTimeMs = lastMatchedSpeechTimeMs,
                onSaveBookmark = saveBookmark
            )
            executePrayerAction(action)
        }
    }

    val handlePartialResult: (String) -> Unit = handlePartialResult@{ rawText ->
        try {
            if (rawText.isNotBlank()) {
                // 1. Prayer Standby Wakeup Check
            if (prayerManager.appMode == AppMode.PRAYER && (prayerManager.currentPhase == PrayerPhase.FATIHAH_STANDBY || prayerManager.currentPhase == PrayerPhase.QIYAM_PAIR_COMPLETE)) {
                val wakeupAyah = prayerManager.checkStandbyWakeup(rawText)
                if (wakeupAyah == null) {
                    // Reciter in standby; highlight remains on 1:1, ignore non-Fatihah sounds
                    prayerBannerText = prayerManager.topBannerText
                    return@handlePartialResult
                } else {
                    // Woke up on Fatihah opening/verse!
                    showQiyamNextPairDialog = false
                    prayerBannerText = prayerManager.topBannerText
                    val targetAyah = wakeupAyah.coerceIn(1, 7)
                    val targetGIdx = MushafPageRepository.getGlobalVerseIndex(1, targetAyah)
                    QuranVocabularyFilter.resetPointerToVerse(targetGIdx)
                    currentPage = 1
                    activeSurah = 1
                    activeAyah = targetAyah
                    activeWordProgress = 0f
                    val candidateLine = MushafPageRepository.findAyahLinesOnPage(1, 1, targetAyah, 0f).first?.lineNumber
                    activeLineNumber = candidateLine ?: targetAyah
                    activeLinePage = 1
                    isDiscoveryMode = false
                    prayerManager.onVerseTracked(1, targetAyah, 1, 0f)
                    AppLogger.i("PrayerTransition", "Woke up from Standby at Fatihah 1:$targetAyah (line=$activeLineNumber, gIdx=$targetGIdx)")
                }
            }

            val trackingResult = QuranVocabularyFilter.filterAndTrackFullMushaf(rawText)

            val cleanStream = rawText.replace(" ", "")
            val isDhikrOrIntroductory = trackingResult.isPrayerTransition || trackingResult.isTasleem ||
                cleanStream.length < 4 ||
                rawText.contains("بسم") ||
                rawText.contains("رحمن") ||
                rawText.contains("رحمان") ||
                rawText.contains("رحيم") ||
                rawText.contains("اعوذ") ||
                rawText.contains("أعوذ") ||
                rawText.contains("شيطان") ||
                rawText.contains("امين") ||
                rawText.contains("آمين") ||
                rawText.contains("ءامين") ||
                cleanStream.startsWith("الله") ||
                cleanStream.startsWith("لله") ||
                cleanStream.startsWith("سمع") ||
                cleanStream.startsWith("سبحان") ||
                cleanStream.startsWith("ربنا") ||
                cleanStream.startsWith("ربنو") ||
                cleanStream.startsWith("سليكم") ||
                cleanStream.startsWith("سلام") ||
                cleanStream.contains("اللهاكبر") ||
                cleanStream.contains("اللهكبر") ||
                cleanStream.contains("سمعلله") ||
                cleanStream.contains("سمعالله")
            if (!isDhikrOrIntroductory) {
                lastActiveRecitationStreamTimeMs = System.currentTimeMillis()
                if (trackingResult.isPendingVerseAdvance) {
                    lastMatchedSpeechTimeMs = System.currentTimeMillis()
                }
            }

            // 2. Prayer Dhikr & Tasleem Isolation Hooks
            if (prayerManager.appMode == AppMode.PRAYER) {
                if (trackingResult.isTasleem) {
                    val action = prayerManager.onTasleem(saveBookmark)
                    executePrayerAction(action)
                    return@handlePartialResult
                }
                if (trackingResult.isPrayerTransition) {
                    val action = prayerManager.onTakbeerOrTasmee(saveBookmark)
                    executePrayerAction(action)
                    return@handlePartialResult
                }
            }

            val filteredText = trackingResult.filteredText
            isDiscoveryMode = (trackingResult.recitationMode == QuranVocabularyFilter.RecitationMode.DISCOVERY)

            val mv = trackingResult.matchedVerse
            if (filteredText.isNotBlank() && mv != null) {
                hasRecitedAnyVerse = true
                val nowMs = System.currentTimeMillis()
                lastMatchedSpeechTimeMs = nowMs

                val fullText = if (recognizedText.isEmpty()) filteredText else "$recognizedText $filteredText"
                val textWords = fullText.split(" ")
                recognizedText = if (textWords.size > 25) textWords.takeLast(25).joinToString(" ") else fullText
                AppLogger.i("ASRFilter", "Filtered Quranic text: $filteredText")

                graceEmptyFrames = 0

                val isTrackingMode = (trackingResult.recitationMode == QuranVocabularyFilter.RecitationMode.TRACKING)
                val newCharProgress = trackingResult.charProgress.coerceIn(0f, 1f)

                if (mv.page == currentPage) {
                    // --- Case 1: Match on current displayed page ---
                    val isSameVerse = (mv.surah == activeSurah && mv.ayah == activeAyah)
                    val isNextVerse = (mv.surah == activeSurah && mv.ayah == activeAyah + 1) ||
                                      (mv.surah == activeSurah + 1 && mv.ayah == 1)
                    val isBackwardVerse = (mv.surah == activeSurah && mv.ayah < activeAyah)

                    var allowVerseUpdate = true
                    if (isTrackingMode && !trackingResult.discoveredNewLocation && isBackwardVerse) {
                        backwardConfirmFrames++
                        if (backwardConfirmFrames >= 6) {
                            backwardConfirmFrames = 0
                            allowVerseUpdate = true
                            AppLogger.i("UIHighlight", "Confirmed deliberate backward jump to [$activeSurah:${mv.ayah}]")
                        } else {
                            allowVerseUpdate = false
                        }
                    } else {
                        backwardConfirmFrames = 0
                    }

                    if (allowVerseUpdate) {
                        if (isSameVerse && isTrackingMode) {
                            // Monotonic progress ratchet inside same verse
                            activeWordProgress = maxOf(activeWordProgress, newCharProgress)
                        } else {
                            activeSurah = mv.surah
                            activeAyah = mv.ayah
                            activeWordProgress = newCharProgress
                        }

                        // Proportional Line Mapping & Strict Monotonic Line Ratchet on currentPage
                        val candidateLine = MushafPageRepository.findAyahLinesOnPage(currentPage, activeSurah, activeAyah, activeWordProgress).first?.lineNumber
                        if (candidateLine != null) {
                            if (activeLinePage != currentPage) {
                                activeLinePage = currentPage
                                activeLineNumber = candidateLine
                                lastLineChangeTimeMs = nowMs
                            } else if (isTrackingMode && !trackingResult.discoveredNewLocation) {
                                // Line Dwell Hysteresis: Never bounce upward to an earlier line during tracking on same page
                                if (candidateLine > activeLineNumber) {
                                    activeLineNumber = candidateLine
                                    lastLineChangeTimeMs = nowMs
                                }
                            } else {
                                activeLineNumber = candidateLine
                                lastLineChangeTimeMs = nowMs
                            }
                        }
                        if (prayerManager.appMode == AppMode.PRAYER) {
                            prayerManager.onVerseTracked(mv.surah, mv.ayah, mv.page, activeWordProgress)
                            prayerBannerText = prayerManager.topBannerText
                        }
                    }

                    // Early Bottom-Line Proactive Page Flip: Flip DURING the recitation of the last word of the page
                    val isLastVerseOnPage = run {
                        val pageVerses = MushafPageRepository.getPageVerses(currentPage)
                        pageVerses.isNotEmpty() && pageVerses.last().let { it.surah == mv.surah && it.ayah == mv.ayah }
                    }
                    val linesPair = MushafPageRepository.findAyahLinesOnPage(currentPage, mv.surah, mv.ayah, activeWordProgress)
                    val isBottomLine = (linesPair.second == null)
                    val isLastWordOnPage = (trackingResult.currentWordInAyah >= trackingResult.totalWordsInAyah - 1)

                    val isNearEndOfPage = (isLastVerseOnPage && isBottomLine && isLastWordOnPage) &&
                        activeWordProgress >= 0.95f &&
                        currentPage < 604

                    if (isNearEndOfPage && earlyTurnTriggeredForPage != currentPage) {
                        if (pendingTargetPage == currentPage + 1) {
                            pendingPageConfirmCount++
                        } else {
                            pendingTargetPage = currentPage + 1
                            pendingPageConfirmCount = 1
                        }
                        if (pendingPageConfirmCount >= 3) {
                            val prevP = currentPage
                            currentPage = currentPage + 1
                            val nextPageVerses = MushafPageRepository.getPageVerses(currentPage)
                            if (nextPageVerses.isNotEmpty()) {
                                activeSurah = nextPageVerses.first().surah
                                activeAyah = nextPageVerses.first().ayah
                            }
                            activeWordProgress = 0f
                            activeLinePage = currentPage
                            activeLineNumber = 1
                            earlyTurnTriggeredForPage = prevP
                            lastPageTurnTimeMs = nowMs
                            pendingTargetPage = -1
                            pendingPageConfirmCount = 0
                            AppLogger.i("PageTurn", "Proactive early flip from $prevP to $currentPage during last word (progress=$activeWordProgress)")
                        }
                    } else {
                        // Reset pending counters when settled on currentPage
                        if (pendingTargetPage != currentPage + 1 || activeWordProgress < 0.70f) {
                            pendingTargetPage = -1
                            pendingPageConfirmCount = 0
                        }
                    }
                } else {
                    // --- Case 2: Match on a different page (mv.page != currentPage) ---
                    // Resolve Page-Turn FSM decision FIRST before touching activeSurah/activeAyah
                    val isBackward = (mv.page < currentPage)
                    val isSinglePageForward = (mv.page == currentPage + 1)
                    var didFlip = false

                    if (isBackward) {
                        // Issue 2 Guard: Prevent spurious backward page flip caused by reciter finishing last verse of previous page
                        val isPrevPageTail = (mv.page == currentPage - 1) && run {
                            val prevPageVerses = MushafPageRepository.getPageVerses(mv.page)
                            if (prevPageVerses.isEmpty()) false
                            else {
                                val lastV = prevPageVerses.last()
                                val isLast = (lastV.surah == mv.surah && lastV.ayah == mv.ayah)
                                val isSecondLast = if (prevPageVerses.size >= 2) {
                                    val sl = prevPageVerses[prevPageVerses.size - 2]
                                    sl.surah == mv.surah && sl.ayah == mv.ayah
                                } else false
                                isLast || isSecondLast
                            }
                        }

                        val timeSinceLastFlip = nowMs - lastPageTurnTimeMs
                        if (isPrevPageTail && isTrackingMode && timeSinceLastFlip < 15000L && !trackingResult.discoveredNewLocation) {
                            AppLogger.w("PageTurn", "Suppressed spurious backward flip to prev page tail [${mv.surah}:${mv.ayah}] on page ${mv.page} (current=$currentPage, elapsed=${timeSinceLastFlip}ms)")
                            pendingTargetPage = -1
                            pendingPageConfirmCount = 0
                        } else {
                            // Backward Lock: Reject spurious backward flips during continuous TRACKING unless explicitly discovered after silence
                            val isSafeBackward = trackingResult.discoveredNewLocation || timeSinceLastFlip >= 5000L
                            if (isSafeBackward && (!isTrackingMode || timeSinceLastFlip >= 5000L)) {
                                if (pendingTargetPage == mv.page) {
                                    pendingPageConfirmCount++
                                } else {
                                    pendingTargetPage = mv.page
                                    pendingPageConfirmCount = 1
                                }
                                if (pendingPageConfirmCount >= 3 || trackingResult.discoveredNewLocation) {
                                    val prevP = currentPage
                                    currentPage = mv.page
                                    lastPageTurnTimeMs = nowMs
                                    pendingTargetPage = -1
                                    pendingPageConfirmCount = 0
                                    didFlip = true
                                    AppLogger.i("PageTurn", "Confirmed backward page turn from $prevP to ${mv.page}")
                                }
                            } else {
                                AppLogger.w("PageTurn", "Suppressed backward jitter flip to page ${mv.page} (current=$currentPage, elapsed=${timeSinceLastFlip}ms)")
                            }
                        }
                    } else if (isSinglePageForward) {
                        // Forward Debounce: Require 2 consecutive frames or immediate flip if previous page was completed
                        val wasLastVerseOnPrevPage = run {
                            val prevPageVerses = MushafPageRepository.getPageVerses(currentPage)
                            prevPageVerses.isNotEmpty() && prevPageVerses.last().let { it.surah == activeSurah && it.ayah == activeAyah }
                        }
                        val wasPrevPageFinished = (earlyTurnTriggeredForPage == currentPage || (wasLastVerseOnPrevPage && activeWordProgress >= 0.85f))
                        if (wasPrevPageFinished) {
                            val prevP = currentPage
                            currentPage = mv.page
                            lastPageTurnTimeMs = nowMs
                            pendingTargetPage = -1
                            pendingPageConfirmCount = 0
                            didFlip = true
                            AppLogger.i("PageTurn", "Immediate forward flip to page ${mv.page} after completed previous page")
                        } else {
                            if (pendingTargetPage == mv.page) {
                                pendingPageConfirmCount++
                            } else {
                                pendingTargetPage = mv.page
                                pendingPageConfirmCount = 1
                            }
                            if (pendingPageConfirmCount >= 2) {
                                val prevP = currentPage
                                currentPage = mv.page
                                lastPageTurnTimeMs = nowMs
                                pendingTargetPage = -1
                                pendingPageConfirmCount = 0
                                didFlip = true
                                AppLogger.i("PageTurn", "Debounced forward flip from $prevP to ${mv.page}")
                            }
                        }
                    } else {
                        // Multi-page forward jump (e.g. discovery)
                        if (trackingResult.discoveredNewLocation || pendingTargetPage == mv.page) {
                            val prevP = currentPage
                            currentPage = mv.page
                            lastPageTurnTimeMs = nowMs
                            pendingTargetPage = -1
                            pendingPageConfirmCount = 0
                            didFlip = true
                            AppLogger.i("PageTurn", "Jumped to discovered page ${mv.page} from $prevP")
                        } else {
                            pendingTargetPage = mv.page
                            pendingPageConfirmCount = 1
                        }
                    }

                    // Issue 1 Resolution: Synchronize activeSurah/activeAyah and line calculation with page turn decision
                    if (didFlip) {
                        // Flip executed to mv.page: now update activeSurah, activeAyah, and compute line on new page
                        activeSurah = mv.surah
                        activeAyah = mv.ayah
                        activeWordProgress = newCharProgress
                        val candidateLine = MushafPageRepository.findAyahLinesOnPage(currentPage, activeSurah, activeAyah, activeWordProgress).first?.lineNumber
                        activeLinePage = currentPage
                        activeLineNumber = candidateLine ?: 1
                        earlyTurnTriggeredForPage = -1
                        if (prayerManager.appMode == AppMode.PRAYER) {
                            prayerManager.onVerseTracked(mv.surah, mv.ayah, mv.page, activeWordProgress)
                            prayerBannerText = prayerManager.topBannerText
                        }
                    } else {
                        // Flip deferred (waiting for debounce or suppressed):
                        // Keep highlight steady and continuous on currentPage!
                        if (mv.page > currentPage) {
                            // Forward pending: keep progress at 100% of current page tail
                            activeWordProgress = 1.0f
                        }
                        // Do NOT touch activeSurah, activeAyah, or activeLineNumber. They remain on currentPage!
                    }
                }

                    if (trackingResult.fatihahCompletedNow) {
                        QuranVocabularyFilter.onFatihahCompleted()
                        audioRecognizer?.resetStream()
                        if (prayerManager.appMode == AppMode.PRAYER) {
                            val action = prayerManager.onFatihahCompleted(savedBookmark)
                            executePrayerAction(action)
                        }
                    }
            } else {
                graceEmptyFrames++
                if (graceEmptyFrames >= 7) {
                    graceEmptyFrames = 0
                }

                if (!isDhikrOrIntroductory &&
                    prayerManager.appMode == AppMode.PRAYER && prayerManager.currentPhase == PrayerPhase.SURAH_RECITATION) {
                    val action = prayerManager.recordMismatchInTarget()
                    executePrayerAction(action)
                }
            }

            val status = if (mv != null) "MATCH" else "HOLD(miss=$graceEmptyFrames)"
            val activeLineNum = if (activeLineNumber > 0 && activeLinePage == currentPage) {
                activeLineNumber
            } else if (activeSurah > 0 && activeAyah > 0) {
                MushafPageRepository.findAyahLinesOnPage(currentPage, activeSurah, activeAyah, activeWordProgress).first?.lineNumber
            } else null
            val wordInfo = if (mv != null) "${trackingResult.currentWordInAyah}/${trackingResult.totalWordsInAyah}" else "-/-"
            AppLogger.i(
                "UIHighlight",
                "[$status] Page=$currentPage | UI=[$activeSurah:$activeAyah] | Line=${activeLineNum ?: "-"} | Prog=${(activeWordProgress * 100).toInt()}% (Word=$wordInfo) | Mode=${trackingResult.mode} | Ratio=${"%.2f".format(trackingResult.confidence)}"
            )
        }
    } catch (t: Throwable) {
        AppLogger.e("UIHighlight", "Fatal protection: exception in handlePartialResult: ${t.message}", t)
        CrashHandler.recordException(context, "handlePartialResult", "Exception in handlePartialResult", t)
    }
}

    var memoryStatus by remember { mutableStateOf("RAM: في انتظار بدء التشغيل...") }

    audioRecognizer?.onAudioLevel = { level -> audioLevel = level }
    audioRecognizer?.onPartialResult = { text ->
        try {
            if (currentScreen == AppScreen.Search) {
                voiceSearchText = text
                lastVoiceSpeechTimeMs = System.currentTimeMillis()
            } else if (currentScreen == AppScreen.Reading) {
                handlePartialResult(text)
            }
        } catch (t: Throwable) {
            AppLogger.e("UI", "Fatal protection: exception in onPartialResult callback: ${t.message}", t)
            CrashHandler.recordException(context, "onPartialResult", "Exception in onPartialResult", t)
        }
    }
    audioRecognizer?.onMemoryUpdate = { mem -> memoryStatus = mem }
    audioRecognizer?.onError = { err ->
        AppLogger.e("UI", "AudioRecognizer error: $err")
        engineStatus = "⚠️ $err"
    }

    var showDiagnosticsPanel by remember { mutableStateOf(false) }
    var showLogs by remember { mutableStateOf(false) }
    var showJumpDialog by remember { mutableStateOf(false) }

    if (pendingCrashReport != null) {
        val crashReport = pendingCrashReport ?: ""
        val colors = MaterialTheme.colorScheme
        AlertDialog(
            onDismissRequest = { /* Require user interaction to clear */ },
            containerColor = colors.surface,
            confirmButton = {
                TextButton(onClick = {
                    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                    val clip = ClipData.newPlainText("Mushaf Crash Report", crashReport)
                    clipboard?.setPrimaryClip(clip)
                    Toast.makeText(context, "تم نسخ تقرير العطل إلى الحافظة", Toast.LENGTH_SHORT).show()
                }) {
                    Text("نسخ تقرير العطل", color = colors.primary)
                }
            },
            dismissButton = {
                TextButton(onClick = {
                    CrashHandler.clearPendingCrashReport(context)
                    pendingCrashReport = null
                }) {
                    Text("إغلاق", color = colors.onSurfaceVariant)
                }
            },
            title = {
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                    Text("تقرير تشخيص عطل التطبيق", fontWeight = FontWeight.Bold, color = colors.error)
                }
            },
            text = {
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 320.dp)
                            .background(Color(0xFF1A1E1B), RoundedCornerShape(10.dp))
                            .padding(10.dp)
                            .verticalScroll(rememberScrollState())
                    ) {
                        SelectionContainer {
                            Text(
                                text = crashReport,
                                fontSize = 10.sp,
                                fontFamily = FontFamily.Monospace,
                                color = Color(0xFFECEFF1)
                            )
                        }
                    }
                }
            }
        )
    }

    if (showDiagnosticsPanel) {
        val logs by AppLogger.logs.collectAsState()
        val colors = MaterialTheme.colorScheme
        AlertDialog(
            onDismissRequest = { showDiagnosticsPanel = false },
            containerColor = colors.surface,
            confirmButton = {
                TextButton(onClick = { showDiagnosticsPanel = false }) {
                    Text("إغلاق", color = colors.primary)
                }
            },
            title = {
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                    Text("السجلات والتشخيص", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = colors.onSurface)
                }
            },
            text = {
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(4.dp)
                    ) {
                        Text(text = engineStatus, fontSize = 11.sp, fontWeight = FontWeight.Medium, color = colors.onSurface)
                        Text(text = memoryStatus, fontSize = 10.sp, color = colors.onSurfaceVariant, fontFamily = FontFamily.Monospace)
                        Spacer(modifier = Modifier.height(6.dp))
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(colors.surfaceVariant, RoundedCornerShape(8.dp))
                                .padding(8.dp)
                        ) {
                            Text(
                                text = if (recognizedText.isEmpty()) "النص المتعرف عليه سيظهر هنا..." else recognizedText,
                                fontSize = 12.sp,
                                color = if (recognizedText.isEmpty()) colors.onSurfaceVariant else colors.onSurface,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                        Spacer(modifier = Modifier.height(6.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Button(
                                onClick = { showLogs = !showLogs },
                                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = colors.primary, contentColor = colors.onPrimary),
                                modifier = Modifier.weight(1f).height(32.dp)
                            ) {
                                Text(if (showLogs) "إخفاء السجل" else "عرض السجل", fontSize = 10.sp, maxLines = 1, softWrap = false)
                            }
                            Button(
                                onClick = {
                                    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                    val logText = AppLogger.getAllLogsText()
                                    clipboard?.setPrimaryClip(ClipData.newPlainText("MushafQiyam Logs", logText))
                                    Toast.makeText(context, "تم نسخ السجلات إلى الحافظة", Toast.LENGTH_SHORT).show()
                                },
                                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = colors.secondary, contentColor = colors.onSecondary),
                                modifier = Modifier.weight(1f).height(32.dp)
                            ) {
                                Text("نسخ السجل", fontSize = 10.sp, maxLines = 1, softWrap = false)
                            }
                            Button(
                                onClick = {
                                    try {
                                        val logsDir = File(context.cacheDir, "logs").apply { mkdirs() }
                                        val logFile = File(logsDir, "mushaf_qiyam_logs.txt")
                                        logFile.writeText(AppLogger.getAllLogsText(), Charsets.UTF_8)
                                        val uri = FileProvider.getUriForFile(
                                            context,
                                            "${context.packageName}.fileprovider",
                                            logFile
                                        )
                                        val shareIntent = Intent(Intent.ACTION_SEND).apply {
                                            type = "text/plain"
                                            putExtra(Intent.EXTRA_STREAM, uri)
                                            putExtra(Intent.EXTRA_SUBJECT, "Mushaf Qiyam Logs v${MainActivity.APP_VERSION}")
                                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                        }
                                        context.startActivity(Intent.createChooser(shareIntent, "مشاركة ملف السجل"))
                                    } catch (e: Exception) {
                                        Toast.makeText(context, "تعذر مشاركة ملف السجل: ${e.message}", Toast.LENGTH_SHORT).show()
                                    }
                                },
                                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = colors.surfaceVariant, contentColor = colors.onSurfaceVariant),
                                modifier = Modifier.weight(1f).height(32.dp)
                            ) {
                                Text("مشاركة", fontSize = 10.sp, maxLines = 1, softWrap = false)
                            }
                        }
                        AnimatedVisibility(visible = showLogs) {
                            LazyColumn(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = 4.dp)
                                    .height(200.dp)
                                    .background(Color.Black, RoundedCornerShape(4.dp))
                                    .padding(6.dp)
                            ) {
                                items(logs) { entry ->
                                    val color = when (entry.level) {
                                        "ERROR" -> Color(0xFFFF5252)
                                        "WARN" -> Color(0xFFFFD740)
                                        else -> if (entry.message.contains("Confirmed") || entry.message.contains("Auto-flipped") || entry.message.contains("🎯")) Color(0xFF69F0AE) else Color(0xFFE0E0E0)
                                    }
                                    val displayText = "[${entry.timestamp}] [${entry.level}] ${entry.tag}: ${entry.message}"
                                    Text(
                                        text = displayText,
                                        fontSize = 10.sp,
                                        fontFamily = FontFamily.Monospace,
                                        color = color,
                                        modifier = Modifier.padding(vertical = 1.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        )
    }

    if (showJumpDialog) {
        SurahPagePickerDialog(
            currentPage = currentPage,
            onDismiss = { showJumpDialog = false },
            onSelectPage = { page, surah, ayah ->
                currentPage = page
                activeSurah = surah
                activeAyah = ayah
                activeWordProgress = 0f
                activeLineNumber = -1
                activeLinePage = page
                QuranVocabularyFilter.resetPointerToSurahAyah(surah, ayah)
                isDiscoveryMode = false
                showJumpDialog = false
                saveBookmark(page, surah, ayah)
            }
        )
    }

    val launchPrayerSession: (PrayerSessionConfig) -> Unit = { config ->
        readerTarget = ReaderTarget.Prayer
        currentScreen = AppScreen.Reading
        val action = prayerManager.startPrayerSession(config, savedBookmark)
        executePrayerAction(action)
        if (!hasMicPermission) {
            permissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        } else if (!isListening) {
            val started = audioRecognizer?.startListening() == true
            isListening = started
        }
    }

    if (showPrayerSetupDialog) {
        PrayerSetupDialog(
            savedBookmark = savedBookmark,
            initialConfig = savedPrayerConfig,
            appVersion = MainActivity.APP_VERSION,
            themeMode = themeMode,
            onThemeModeChange = onThemeModeChange,
            onDismiss = { showPrayerSetupDialog = false },
            onSaveOnly = { config ->
                savePrayerConfig(config)
                showPrayerSetupDialog = false
            },
            onCheckForUpdate = {
                updateCheckState = UpdateCheckResult.Checking
                coroutineScope.launch {
                    updateCheckState = AppUpdateChecker.checkForUpdate(context)
                }
            },
            onSwitchModelTier = { tier ->
                val rec = audioRecognizer
                if (rec != null && rec.isEngineInitialized) {
                    val ok = withContext(Dispatchers.IO) { rec.switchModelTier(tier) }
                    engineStatus = "✅ المحرك جاهز (${rec.activeModelTier.displayNameAr})"
                    ok
                } else {
                    TilawaModelManager.setSelectedTier(context, tier)
                    true
                }
            },
            onDeleteFullModel = {
                val rec = audioRecognizer
                withContext(Dispatchers.IO) {
                    if (rec != null && rec.isEngineInitialized && rec.activeModelTier == TilawaModelTier.FULL) {
                        rec.switchModelTier(TilawaModelTier.LITE)
                    }
                    val deleted = TilawaModelManager.deleteFullModel(context)
                    if (rec != null && rec.isEngineInitialized) {
                        withContext(Dispatchers.Main) {
                            engineStatus = "✅ المحرك جاهز (${rec.activeModelTier.displayNameAr})"
                        }
                    }
                    deleted
                }
            },
            onStartPrayer = { config ->
                savePrayerConfig(config)
                showPrayerSetupDialog = false
                launchPrayerSession(config)
            }
        )
    }

    UpdateCheckerDialog(
        state = updateCheckState,
        onDismiss = { updateCheckState = UpdateCheckResult.Idle },
        onRetry = {
            updateCheckState = UpdateCheckResult.Checking
            coroutineScope.launch {
                updateCheckState = AppUpdateChecker.checkForUpdate(context)
            }
        }
    )

    if (showQiyamNextPairDialog) {
        val nextSName = MushafPageRepository.getSurahName(prayerManager.lastReadSurah)
        QiyamNextPairDialog(
            pairIndex = prayerManager.qiyamPairIndex,
            nextSurahName = nextSName,
            nextAyah = prayerManager.lastReadAyah,
            onContinueNextPair = {
                showQiyamNextPairDialog = false
                val action = prayerManager.startNextQiyamPair()
                executePrayerAction(action)
            },
            onFinishPrayer = {
                showQiyamNextPairDialog = false
                audioRecognizer?.stopListening()
                isListening = false
                prayerManager.exitPrayerMode()
                prayerBannerText = null
                showPrayerSetupDialog = true
            }
        )
    }

    if (isInitializingReaderEngine) {
        val colors = MaterialTheme.colorScheme
        Dialog(
            onDismissRequest = {},
            properties = DialogProperties(dismissOnBackPress = false, dismissOnClickOutside = false)
        ) {
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = colors.surface,
                border = BorderStroke(1.dp, colors.outline.copy(alpha = 0.6f)),
                shadowElevation = 6.dp
            ) {
                Column(
                    modifier = Modifier
                        .padding(24.dp)
                        .fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    CircularProgressIndicator(
                        color = colors.primary,
                        strokeWidth = 3.dp,
                        modifier = Modifier.size(42.dp)
                    )
                    Spacer(modifier = Modifier.height(18.dp))
                    Text(
                        text = "جاري تهيئة النظام...",
                        fontSize = 17.sp,
                        fontWeight = FontWeight.Bold,
                        color = colors.onSurface
                    )
                }
            }
        }
    }

    when (currentScreen) {
        AppScreen.Welcome -> {
            WelcomeScreen(
                lastPage = savedBookmark.first,
                lastSurah = savedBookmark.second,
                lastAyah = savedBookmark.third,
                appVersion = MainActivity.APP_VERSION,
                themeMode = themeMode,
                onThemeModeChange = onThemeModeChange,
                onStartRecitation = {
                    readerTarget = ReaderTarget.Discovery
                    currentScreen = AppScreen.Reading
                    if (!hasMicPermission) {
                        permissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                    }
                },
                onStartPrayer = {
                    launchPrayerSession(savedPrayerConfig)
                },
                onOpenSettings = {
                    showPrayerSetupDialog = true
                },
                onOpenSearch = {
                    currentScreen = AppScreen.Search
                },
                onOpenBookmarks = {
                    currentScreen = AppScreen.Bookmarks
                }
            )
        }
        AppScreen.Bookmarks -> {
            Box(modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).safeDrawingPadding()) {
                BookmarksScreen(
                    savedBookmark = savedBookmark,
                    onNavigateBack = { currentScreen = AppScreen.Welcome },
                    onContinueRecitation = {
                        readerTarget = ReaderTarget.SpecificVerse(savedBookmark.first, savedBookmark.second, savedBookmark.third)
                        currentScreen = AppScreen.Reading
                        if (!hasMicPermission) {
                            permissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                        }
                    },
                    onSelectBookmark = { page, surah, ayah ->
                        readerTarget = ReaderTarget.SpecificVerse(page, surah, ayah)
                        currentScreen = AppScreen.Reading
                        if (!hasMicPermission) {
                            permissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                        }
                    }
                )
            }
        }
        AppScreen.Search -> {
            Box(modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).safeDrawingPadding()) {
                SearchScreen(
                    onNavigateBack = {
                        if (isVoiceSearching) {
                            audioRecognizer?.stopListening()
                            isVoiceSearching = false
                        }
                        currentScreen = AppScreen.Welcome
                    },
                    onSelectVerse = { page, surah, ayah ->
                        if (isVoiceSearching) {
                            audioRecognizer?.stopListening()
                            isVoiceSearching = false
                        }
                        readerTarget = ReaderTarget.SpecificVerse(page, surah, ayah)
                        currentScreen = AppScreen.Reading
                        if (!hasMicPermission) {
                            permissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                        }
                    },
                    isVoiceListening = isVoiceSearching,
                    voiceStreamingText = voiceSearchText,
                    onStartVoiceListening = {
                        if (!hasMicPermission) {
                            permissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                        } else {
                            voiceSearchText = ""
                            lastVoiceSpeechTimeMs = System.currentTimeMillis()
                            val started = audioRecognizer?.startListening() == true
                            isVoiceSearching = started
                        }
                    },
                    onStopVoiceListening = {
                        audioRecognizer?.stopListening()
                        isVoiceSearching = false
                    }
                )
            }
        }
        AppScreen.Reading, AppScreen.Settings -> {
            val configuration = LocalConfiguration.current
            val isLandscape = configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
            val isTablet = configuration.smallestScreenWidthDp >= 600
            val effectiveScrollMode = isScrollMode || (isLandscape && !isTablet)
            val isTwoPageSpread = !effectiveScrollMode && isLandscape && isTablet
            val colors = MaterialTheme.colorScheme
            val extra = LocalMushafColors.current
            val density = LocalDensity.current
            val composeSafe = WindowInsets.safeDrawing
            val insetLeftDp = with(density) {
                maxOf(liveSystemInsets.left, composeSafe.getLeft(this, LayoutDirection.Ltr)).toDp()
            }
            val insetTopDp = with(density) {
                maxOf(liveSystemInsets.top, composeSafe.getTop(this)).toDp()
            }
            val insetRightDp = with(density) {
                maxOf(liveSystemInsets.right, composeSafe.getRight(this, LayoutDirection.Ltr)).toDp()
            }
            val insetBottomDp = with(density) {
                maxOf(liveSystemInsets.bottom, composeSafe.getBottom(this)).toDp()
            }
            val guaranteedBottomPadding = maxOf(insetBottomDp, 48.dp)

            // Force LTR at the outer Row so the landscape navigation rail always stays on the RIGHT hand side
            // even on Arabic RTL locales (child bars/headers/rail contents explicitly declare LayoutDirection.Rtl).
            // Because LayoutDirection is Ltr here, start == physical LEFT and end == physical RIGHT.
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .background(colors.background)
                    .then(
                        if (isLandscape) {
                            Modifier.padding(
                                start = insetLeftDp,
                                top = insetTopDp,
                                end = insetRightDp,
                                bottom = insetBottomDp
                            )
                        } else {
                            Modifier.padding(
                                start = insetLeftDp,
                                top = insetTopDp,
                                end = insetRightDp
                            )
                        }
                    )
            ) {
        Column(
            modifier = Modifier.fillMaxHeight().weight(1f)
        ) {
            // Live Audio Volume Wave Bar when listening
            if (isListening) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(3.dp)
                        .background(extra.chromeBorder.copy(alpha = 0.5f))
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxHeight()
                            .fillMaxWidth(fraction = audioLevel.coerceIn(0.05f, 1.0f))
                            .background(extra.listeningWaveAccent)
                    )
                }
            }

            // Portrait Top Header: Surah Name, Page Badge, and 1-tap Theme Toggle
            if (!isLandscape) {
                Surface(
                    color = extra.chromeBackground,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column {
                        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp, vertical = 6.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                val surahText = if (MushafPageRepository.isMetadataInitialized) {
                                    MushafPageRepository.getSurahName(activeSurah)
                                } else ""
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    modifier = Modifier
                                        .weight(1f)
                                        .clickable { showJumpDialog = true }
                                ) {
                                    Text(
                                        text = surahText,
                                        fontSize = 15.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = colors.onSurface
                                    )
                                    Box(
                                        modifier = Modifier
                                            .background(colors.surfaceVariant, RoundedCornerShape(8.dp))
                                            .padding(horizontal = 8.dp, vertical = 3.dp)
                                    ) {
                                        Text(
                                            text = "ص $currentPage",
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.Medium,
                                            color = colors.primary
                                        )
                                    }
                                }

                                IconButton(
                                    onClick = { onThemeModeChange(nextThemeMode(themeMode)) },
                                    modifier = Modifier.size(36.dp)
                                ) {
                                    Icon(
                                        imageVector = themeModeIcon(themeMode),
                                        contentDescription = "تبديل المظهر",
                                        tint = colors.secondary,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                            }
                        }
                        Divider(color = extra.chromeBorder, thickness = 1.dp)
                    }
                }
            }

            // Main Interactive Mushaf Page Viewer
            val plannedTargetVerse = if (prayerManager.appMode == AppMode.PRAYER) {
                prayerManager.getPlannedTargetVerse(savedBookmark)
            } else null

            Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                MushafPageViewer(
                    currentPage = currentPage,
                    activeSurah = activeSurah,
                    activeAyah = activeAyah,
                    wordProgress = activeWordProgress,
                    activeLineNumber = activeLineNumber,
                    isScrollMode = effectiveScrollMode,
                    isTwoPageSpread = isTwoPageSpread,
                    isPrayerMode = (prayerManager.appMode == AppMode.PRAYER),
                    plannedTargetVerse = plannedTargetVerse,
                    onPageChanged = { newPage ->
                        currentPage = newPage
                        val pageVerses = MushafPageRepository.getPageVerses(newPage)
                        val hasCurrentActive = pageVerses.any { it.surah == activeSurah && it.ayah == activeAyah }
                        if (!hasCurrentActive && pageVerses.isNotEmpty()) {
                            val first = pageVerses.first()
                            activeSurah = first.surah
                            activeAyah = first.ayah
                            activeWordProgress = 0f
                            activeLineNumber = -1
                            activeLinePage = newPage
                            QuranVocabularyFilter.resetPointerToSurahAyah(first.surah, first.ayah)
                            isDiscoveryMode = false
                        }
                    },
                    onAyahTapped = { page, surah, ayah ->
                        currentPage = page
                        activeSurah = surah
                        activeAyah = ayah
                        activeWordProgress = 0f
                        activeLineNumber = -1
                        activeLinePage = page
                        QuranVocabularyFilter.resetPointerToSurahAyah(surah, ayah)
                        isDiscoveryMode = false
                    },
                    onAyahLongPressed = { page, surah, ayah ->
                        coroutineScope.launch {
                            val record = BookmarkRepository.addOrUpdateBookmark(context, page, surah, ayah)
                            Toast.makeText(context, "تم حفظ المرجعية: ${record.surahName} — آية ${record.ayah}", Toast.LENGTH_SHORT).show()
                        }
                    },
                    onFiveTap = {
                        showDiagnosticsPanel = true
                    },
                    modifier = Modifier.fillMaxSize()
                )
            }

            if (!isLandscape) {
                // Fixed Bottom Bar
                Surface(
                    color = extra.chromeBackground,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column {
                        Divider(color = extra.chromeBorder, thickness = 1.dp)
                        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 8.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceEvenly
                            ) {
                                IconButton(
                                    onClick = {
                                        if (prayerManager.appMode == AppMode.FREE_READING) {
                                            if (hasRecitedAnyVerse && activeWordProgress >= 0.65f) {
                                                saveNextVerseAsBookmark(activeSurah, activeAyah)
                                            } else {
                                                saveBookmark(currentPage, activeSurah, activeAyah)
                                            }
                                        } else {
                                            prayerManager.exitPrayerMode()
                                            prayerBannerText = null
                                        }
                                        audioRecognizer?.stopListening()
                                        isListening = false
                                        currentScreen = AppScreen.Welcome
                                    },
                                    modifier = Modifier.size(40.dp)
                                ) {
                                    Icon(Icons.Default.Close, "العودة للرئيسية", tint = colors.onSurface)
                                }

                                IconButton(
                                    onClick = {
                                        coroutineScope.launch {
                                            val record = BookmarkRepository.addOrUpdateBookmark(context, currentPage, activeSurah, activeAyah)
                                            Toast.makeText(context, "تم حفظ المرجعية: ${record.surahName} — آية ${record.ayah}", Toast.LENGTH_SHORT).show()
                                        }
                                    },
                                    modifier = Modifier.size(40.dp)
                                ) {
                                    Icon(Icons.Outlined.BookmarkAdd, "حفظ مرجعية", tint = colors.onSurface)
                                }

                                IconButton(
                                    onClick = {
                                        if (isListening) {
                                            audioRecognizer?.stopListening()
                                            isListening = false
                                        }
                                        showPrayerSetupDialog = true
                                    },
                                    modifier = Modifier.size(40.dp)
                                ) {
                                    Icon(Icons.Outlined.Settings, "الإعدادات", tint = colors.onSurface)
                                }

                                IconButton(
                                    onClick = { isScrollMode = !isScrollMode },
                                    modifier = Modifier.size(40.dp)
                                ) {
                                    Icon(if (isScrollMode) Icons.Outlined.FormatLineSpacing else Icons.Outlined.AutoStories, "وضع القراءة", tint = colors.onSurface)
                                }

                                if (!hasMicPermission) {
                                    IconButton(
                                        onClick = { permissionLauncher.launch(Manifest.permission.RECORD_AUDIO) },
                                        modifier = Modifier
                                            .size(44.dp)
                                            .clip(CircleShape)
                                            .background(colors.surfaceVariant)
                                    ) {
                                        Icon(Icons.Outlined.MicNone, "صلاحية الميكروفون", tint = colors.onSurfaceVariant)
                                    }
                                } else {
                                    IconButton(
                                        onClick = {
                                            if (isListening) {
                                                audioRecognizer?.stopListening()
                                                isListening = false
                                            } else {
                                                if (!isDiscoveryMode) {
                                                    QuranVocabularyFilter.resetPointerToSurahAyah(activeSurah, activeAyah)
                                                } else {
                                                    QuranVocabularyFilter.enterDiscoveryMode("Start Listening")
                                                }
                                                val started = audioRecognizer?.startListening() == true
                                                isListening = started
                                            }
                                        },
                                        modifier = Modifier
                                            .size(44.dp)
                                            .clip(CircleShape)
                                            .background(if (isListening) colors.primary else colors.surfaceVariant)
                                    ) {
                                        Icon(
                                            if (isListening) Icons.Default.GraphicEq else Icons.Outlined.MicNone,
                                            "استماع",
                                            tint = if (isListening) colors.onPrimary else colors.primary
                                        )
                                    }
                                }
                            }
                        }
                        Spacer(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(guaranteedBottomPadding)
                        )
                    }
                }
            }
        }

        if (isLandscape) {
            Box(
                modifier = Modifier
                    .fillMaxHeight()
                    .width(1.dp)
                    .background(extra.chromeBorder)
            )
            // Right Navigation Rail (closer to the user's right hand in landscape)
            Surface(
                color = extra.chromeBackground,
                modifier = Modifier.fillMaxHeight().width(64.dp)
            ) {
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                    Column(
                        modifier = Modifier
                            .fillMaxHeight()
                            .verticalScroll(rememberScrollState())
                            .padding(vertical = 8.dp, horizontal = 6.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.SpaceBetween
                    ) {
                        IconButton(
                            onClick = {
                                if (prayerManager.appMode == AppMode.FREE_READING) {
                                    if (hasRecitedAnyVerse && activeWordProgress >= 0.65f) {
                                        saveNextVerseAsBookmark(activeSurah, activeAyah)
                                    } else {
                                        saveBookmark(currentPage, activeSurah, activeAyah)
                                    }
                                } else {
                                    prayerManager.exitPrayerMode()
                                    prayerBannerText = null
                                }
                                audioRecognizer?.stopListening()
                                isListening = false
                                currentScreen = AppScreen.Welcome
                            },
                            modifier = Modifier.size(40.dp)
                        ) {
                            Icon(Icons.Default.Close, "العودة للرئيسية", tint = colors.onSurface)
                        }

                        IconButton(
                            onClick = {
                                onThemeModeChange(nextThemeMode(themeMode))
                            },
                            modifier = Modifier.size(40.dp)
                        ) {
                            Icon(themeModeIcon(themeMode), "تبديل المظهر", tint = colors.secondary)
                        }

                        IconButton(
                            onClick = {
                                coroutineScope.launch {
                                    val record = BookmarkRepository.addOrUpdateBookmark(context, currentPage, activeSurah, activeAyah)
                                    Toast.makeText(context, "تم حفظ المرجعية: ${record.surahName} — آية ${record.ayah}", Toast.LENGTH_SHORT).show()
                                }
                            },
                            modifier = Modifier.size(40.dp)
                        ) {
                            Icon(Icons.Outlined.BookmarkAdd, "حفظ مرجعية", tint = colors.onSurface)
                        }

                        IconButton(
                            onClick = {
                                if (isListening) {
                                    audioRecognizer?.stopListening()
                                    isListening = false
                                }
                                showPrayerSetupDialog = true
                            },
                            modifier = Modifier.size(40.dp)
                        ) {
                            Icon(Icons.Outlined.Settings, "الإعدادات", tint = colors.onSurface)
                        }

                        IconButton(
                            onClick = { isScrollMode = !isScrollMode },
                            modifier = Modifier.size(40.dp)
                        ) {
                            Icon(if (isScrollMode) Icons.Outlined.FormatLineSpacing else Icons.Outlined.AutoStories, "وضع القراءة", tint = colors.onSurface)
                        }

                        IconButton(
                            onClick = { showJumpDialog = true },
                            modifier = Modifier.size(40.dp)
                        ) {
                            Icon(Icons.Outlined.MenuBook, contentDescription = "السور", tint = colors.primary)
                        }

                        if (!hasMicPermission) {
                            IconButton(
                                onClick = { permissionLauncher.launch(Manifest.permission.RECORD_AUDIO) },
                                modifier = Modifier
                                    .size(44.dp)
                                    .clip(CircleShape)
                                    .background(colors.surfaceVariant)
                            ) {
                                Icon(Icons.Outlined.MicNone, "صلاحية الميكروفون", tint = colors.onSurfaceVariant)
                            }
                        } else {
                            IconButton(
                                onClick = {
                                    if (isListening) {
                                        audioRecognizer?.stopListening()
                                        isListening = false
                                    } else {
                                        if (!isDiscoveryMode) {
                                            QuranVocabularyFilter.resetPointerToSurahAyah(activeSurah, activeAyah)
                                        } else {
                                            QuranVocabularyFilter.enterDiscoveryMode("Start Listening")
                                        }
                                        val started = audioRecognizer?.startListening() == true
                                        isListening = started
                                    }
                                },
                                modifier = Modifier
                                    .size(44.dp)
                                    .clip(CircleShape)
                                    .background(if (isListening) colors.primary else colors.surfaceVariant)
                            ) {
                                Icon(
                                    if (isListening) Icons.Default.GraphicEq else Icons.Outlined.MicNone,
                                    "استماع",
                                    tint = if (isListening) colors.onPrimary else colors.primary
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
}
}

private fun nextThemeMode(current: AppThemeMode): AppThemeMode = when (current) {
    AppThemeMode.LIGHT -> AppThemeMode.SEPIA
    AppThemeMode.SEPIA -> AppThemeMode.DARK
    AppThemeMode.DARK -> AppThemeMode.LIGHT
}

private fun themeModeIcon(mode: AppThemeMode) = when (mode) {
    AppThemeMode.LIGHT -> Icons.Outlined.LightMode
    AppThemeMode.SEPIA -> Icons.Outlined.BrightnessMedium
    AppThemeMode.DARK -> Icons.Outlined.DarkMode
}

private fun performCompleteExit(activity: ComponentActivity?, audioRecognizer: AudioRecognizer?) {
    try {
        audioRecognizer?.release()
    } catch (_: Exception) {}
    activity?.finishAndRemoveTask()
    android.os.Process.killProcess(android.os.Process.myPid())
    kotlin.system.exitProcess(0)
}



@Composable
fun QiyamNextPairDialog(
    pairIndex: Int,
    nextSurahName: String,
    nextAyah: Int,
    onContinueNextPair: () -> Unit,
    onFinishPrayer: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    Dialog(
        onDismissRequest = {},
        properties = DialogProperties(dismissOnBackPress = false, dismissOnClickOutside = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth(0.92f)
                .wrapContentHeight()
                .padding(vertical = 16.dp),
            shape = RoundedCornerShape(20.dp),
            color = colors.surface,
            border = BorderStroke(1.dp, colors.outline.copy(alpha = 0.6f)),
            shadowElevation = 6.dp
        ) {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = "تقبل الله صلاتكم",
                        fontSize = 20.sp,
                        fontWeight = FontWeight.Bold,
                        color = colors.primary,
                        textAlign = TextAlign.Center
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    Text(
                        text = "اكتمل الشفع الحالي بنجاح. سيبدأ الشفع التالي من:\nسورة $nextSurahName (آية $nextAyah)",
                        fontSize = 15.sp,
                        color = colors.onSurface,
                        textAlign = TextAlign.Center,
                        lineHeight = 22.sp
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    Text(
                        text = "الميكروفون مستمر في الاستماع؛ يمكنك البدء بقراءة الفاتحة مباشرة للقيام للشفع التالي تلقائياً، أو الضغط على الزر أدناه.",
                        fontSize = 13.sp,
                        color = colors.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                        lineHeight = 19.sp
                    )
                    Spacer(modifier = Modifier.height(20.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Button(
                            onClick = onContinueNextPair,
                            modifier = Modifier
                                .weight(1f)
                                .height(46.dp),
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = colors.primary,
                                contentColor = colors.onPrimary
                            )
                        ) {
                            Text(
                                text = "بدء الركعتين التاليتين من حيث توقفت",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                textAlign = TextAlign.Center
                            )
                        }
                        OutlinedButton(
                            onClick = onFinishPrayer,
                            modifier = Modifier
                                .weight(1f)
                                .height(46.dp),
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, colors.outline)
                        ) {
                            Text(
                                text = "العودة لشاشة الإعدادات",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                color = colors.onSurface,
                                textAlign = TextAlign.Center
                            )
                        }
                    }
                }
            }
        }
    }
}
