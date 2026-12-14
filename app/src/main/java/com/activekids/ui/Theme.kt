package com.activekids.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import com.activekids.R
import com.activekids.i18n.AppLanguage

private val Colors = darkColorScheme(
    primary = Color(0xFF60A5FA),
    onPrimary = Color(0xFF0B1220),
    secondary = Color(0xFFFACC15),
    background = Color(0xFF0B1220),
    surface = Color(0xFF111A2E),
    surfaceVariant = Color(0xFF1B2640),
    error = Color(0xFFF87171),
)

val WarningColor = Color(0xFFFDE047)

private val VazirmatnFontFamily = FontFamily(
    Font(R.font.vazirmatn_regular, FontWeight.Normal),
    Font(R.font.vazirmatn_semibold, FontWeight.Medium),
    Font(R.font.vazirmatn_semibold, FontWeight.SemiBold),
    Font(R.font.vazirmatn_bold, FontWeight.Bold),
)

private fun persianTypography(base: Typography): Typography = Typography(
    displayLarge = base.displayLarge.copy(fontFamily = VazirmatnFontFamily),
    displayMedium = base.displayMedium.copy(fontFamily = VazirmatnFontFamily),
    displaySmall = base.displaySmall.copy(fontFamily = VazirmatnFontFamily),
    headlineLarge = base.headlineLarge.copy(fontFamily = VazirmatnFontFamily),
    headlineMedium = base.headlineMedium.copy(fontFamily = VazirmatnFontFamily),
    headlineSmall = base.headlineSmall.copy(fontFamily = VazirmatnFontFamily),
    titleLarge = base.titleLarge.copy(fontFamily = VazirmatnFontFamily),
    titleMedium = base.titleMedium.copy(fontFamily = VazirmatnFontFamily),
    titleSmall = base.titleSmall.copy(fontFamily = VazirmatnFontFamily),
    bodyLarge = base.bodyLarge.copy(fontFamily = VazirmatnFontFamily),
    bodyMedium = base.bodyMedium.copy(fontFamily = VazirmatnFontFamily),
    bodySmall = base.bodySmall.copy(fontFamily = VazirmatnFontFamily),
    labelLarge = base.labelLarge.copy(fontFamily = VazirmatnFontFamily),
    labelMedium = base.labelMedium.copy(fontFamily = VazirmatnFontFamily),
    labelSmall = base.labelSmall.copy(fontFamily = VazirmatnFontFamily),
)

@Composable
fun ActiveKidsTheme(
    language: AppLanguage = AppLanguage.ENGLISH,
    content: @Composable () -> Unit,
) {
    val defaultTypo = Typography()
    val typography = remember(language) {
        if (language == AppLanguage.PERSIAN) persianTypography(defaultTypo) else defaultTypo
    }
    val direction = if (language.isRtl) LayoutDirection.Rtl else LayoutDirection.Ltr
    CompositionLocalProvider(LocalLayoutDirection provides direction) {
        MaterialTheme(colorScheme = Colors, typography = typography, content = content)
    }
}
