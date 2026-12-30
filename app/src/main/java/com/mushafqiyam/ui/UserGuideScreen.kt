package com.mushafqiyam.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowForward
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mushafqiyam.ui.theme.AppIcons

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun UserGuideScreen(
    onNavigateBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = MaterialTheme.colorScheme

    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
        Scaffold(
            topBar = {
                TopAppBar(
                    title = {
                        Text(
                            text = "دليل الاستخدام",
                            fontWeight = FontWeight.Bold,
                            fontSize = 19.sp,
                            color = colors.onBackground
                        )
                    },
                    navigationIcon = {
                        IconButton(onClick = onNavigateBack) {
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
            LazyColumn(
                modifier = modifier
                    .fillMaxSize()
                    .padding(paddingValues)
                    .padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                contentPadding = PaddingValues(top = 6.dp, bottom = 24.dp)
            ) {
                item(key = "section_prep") {
                    GuideSectionCard(
                        title = "1. قبل البدء (أفضل إعداد للاستماع)",
                        icon = AppIcons.HelpOutline
                    ) {
                        GuideBullet("ضع الهاتف أو التابلت على حامل أمامك في مستوى النظر، واقرأ بصوت واضح ومعتدل.")
                        GuideBullet("يعمل التطبيق محلياً بالكامل على جهازك دون حاجة للاتصال بالإنترنت أثناء التلاوة أو الصلاة.")
                    }
                }

                item(key = "section_recitation") {
                    GuideSectionCard(
                        title = "2. التلاوة الحرة والحفظ («بدء التلاوة»)",
                        icon = Icons.Default.PlayArrow
                    ) {
                        GuideBullet("التتبع التلقائي: ابدأ القراءة من أي موضع؛ يتعرف التطبيق على الآية ويظلّلها ويقلب الصفحات تلقائياً مع تقدم تلاوتك.")
                        GuideBullet("فهم التظليل: تُظلّل الآية بلون خفيف، ويُمَيّز السطر الذي تقرؤه حالياً بدرجة أغمق لسهولة متابعة العين.")
                        GuideBullet("الانتقال اليدوي لآية: عند إيقاف الميكروفون يكفي نقرة واحدة على أي آية، أما أثناء عمل الميكروفون فيتطلب الأمر نقرتين متتاليتين (نقراً مزدوجاً) للحماية من اللمس غير المقصود.")
                        GuideBullet("حفظ مرجعية سريعة: الضغط المطوّل على أي آية يحفظها مباشرة في قائمة المرجعيات.")
                    }
                }

                item(key = "section_prayer") {
                    GuideSectionCard(
                        title = "3. وضع الصلاة («بدء الصلاة»)",
                        icon = AppIcons.AutoStories
                    ) {
                        GuideBullet("يعمل التطبيق تلقائياً بنظام صلاة القيام (ركعتين ركعتين متتابعتين).")
                        GuideBullet("الفاتحة ثم السورة: تبدأ كل ركعة بسورة الفاتحة، وبعد «ولا الضالين» أو «آمين» ينتقل المصحف تلقائياً إلى الموضع المحدد في خطتك (استكمال آخر موضع توقفت عنده، أو سورة وآية محددة، أو اكتشاف تلقائي من صوتك).")
                        GuideBullet("الحفظ التلقائي عند الركوع: عند الركوع (بالتكبير أو التسميع أو صمت 10 ثوانٍ) يحفظ التطبيق تلقائياً آخر آية وصلت إليها ويعود لصفحة الفاتحة استعداداً للركعة التالية، ثم يكمل في الركعة الثانية والشفع التالي من حيث توقفت.")
                    }
                }

                item(key = "section_controls") {
                    GuideSectionCard(
                        title = "4. شريط التحكم وأوضاع العرض",
                        icon = AppIcons.FormatLineSpacing
                    ) {
                        GuideIconRow(
                            icon = AppIcons.MicNone,
                            label = "الميكروفون:",
                            description = "تشغيل وإيقاف الاستماع والتتبع الصوتي."
                        )
                        GuideIconRow(
                            icon = AppIcons.AutoStories,
                            label = "وضع القراءة:",
                            description = "التبديل بين تقليب الصفحات أفقياً والتمرير الرأسي المستمر."
                        )
                        GuideIconRow(
                            icon = AppIcons.MenuBook,
                            label = "الانتقال السريع:",
                            description = "اضغط اسم السورة أو رقم الصفحة (أو أيقونة المصحف أفقياً) للانتقال لأي سورة أو صفحة."
                        )
                        GuideIconRow(
                            icon = AppIcons.LightMode,
                            label = "المظهر:",
                            description = "التبديل بلمسة واحدة بين النهاري والدافئ والليلي."
                        )
                        GuideIconRow(
                            icon = AppIcons.BookmarkAdd,
                            label = "حفظ مرجعية:",
                            description = "حفظ الآية الحالية في قائمة المرجعيات."
                        )
                        GuideBullet("الوضع الأفقي التلقائي: عند تدوير الهاتف أفقياً يتحول تلقائياً للتمرير الرأسي لتكبير الخط، بينما يعرض التابلت صفحتين متجاورتين كالمصحف المفتوح.")
                    }
                }

                item(key = "section_search_bookmarks") {
                    GuideSectionCard(
                        title = "5. البحث والمرجعيات",
                        icon = Icons.Default.Search
                    ) {
                        GuideBullet("البحث النصي والصوتي: ابحث بكتابة جزء من الآية (بالرسم الإملائي أو العثماني)، أو اضغط أيقونة الميكروفون واقرأ جزءاً من الآية للوصول إليها فوراً.")
                        GuideBullet("المرجعيات: يعرض «موضع القراءة الأخير» لاستئناف وردك بضغطة واحدة، بالإضافة إلى جميع الآيات التي حفظتها.")
                    }
                }

                item(key = "section_settings") {
                    GuideSectionCard(
                        title = "6. الإعدادات وجودة التعرف الصوتي",
                        icon = Icons.Default.Settings
                    ) {
                        GuideBullet("خطة الصلاة: حدّد من الإعدادات نقطة البداية للركعة الأولى والثانية.")
                        GuideBullet("ترقية المحرك الصوتي: يتيح التطبيق تحميل «النموذج الأقوى» (65 MB) لرفع دقة التعرف على الأجهزة ذات المواصفات المناسبة، مع توصية تلقائية تظهر حسب ذاكرة وسرعة جهازك وإمكانية الرجوع للنموذج الخفيف في أي وقت.")
                    }
                }
            }
        }
    }
}

@Composable
private fun GuideSectionCard(
    title: String,
    icon: ImageVector,
    content: @Composable ColumnScope.() -> Unit
) {
    val colors = MaterialTheme.colorScheme
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = colors.surface,
        border = BorderStroke(1.dp, colors.outline.copy(alpha = 0.6f))
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(30.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(colors.surfaceVariant),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = colors.primary,
                        modifier = Modifier.size(18.dp)
                    )
                }
                Text(
                    text = title,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                    color = colors.primary
                )
            }
            content()
        }
    }
}

@Composable
private fun GuideBullet(text: String) {
    val colors = MaterialTheme.colorScheme
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(
            text = "•",
            fontSize = 14.sp,
            fontWeight = FontWeight.Bold,
            color = colors.secondary,
            modifier = Modifier.padding(top = 1.dp)
        )
        Text(
            text = text,
            fontSize = 13.sp,
            color = colors.onSurface,
            lineHeight = 20.sp,
            modifier = Modifier.weight(1f)
        )
    }
}

@Composable
private fun GuideIconRow(
    icon: ImageVector,
    label: String,
    description: String
) {
    val colors = MaterialTheme.colorScheme
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Box(
            modifier = Modifier
                .size(32.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(colors.surfaceVariant),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = colors.onSurface,
                modifier = Modifier.size(18.dp)
            )
        }
        Text(
            text = "$label $description",
            fontSize = 13.sp,
            color = colors.onSurface,
            lineHeight = 19.sp,
            modifier = Modifier.weight(1f)
        )
    }
}
