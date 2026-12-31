package com.kuraft.s700self.app.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.kuraft.s700self.app.R

object PosColors {
    val Primary = Color(0xFF6752A6)
    val PrimarySubtle = Color(0xFFE8E5F8)
    val Link = Color(0xFF54408B)
    val Background = Color(0xFFFDFDFF)
    val Card = Color(0xFFF8F8FA)
    val Control = Color(0xFFFFFFFF)
    val Muted = Color(0xFFF1F1F5)
    val Foreground = Color(0xFF09080E)
    val MutedForeground = Color(0xFF52515D)
    val Border = Color(0xFFD4D3DA)
    val BorderSubtle = Color(0xFFE9E9ED)
    val BorderStrong = Color(0xFFB1B0BA)
    val ControlBorder = Color(0xFF8F8E99)
    val Strong = Color(0xFF14131A)
    val Inverse = Color(0xFFFFFFFF)
    val Destructive = Color(0xFFBD423A)
    val DestructiveSubtle = Color(0xFFFFEDEB)
    val DestructiveOnSubtle = Color(0xFF892A25)
    val Warning = Color(0xFFD78B3D)
    val WarningSubtle = Color(0xFFFCEFE4)
    val WarningOnSubtle = Color(0xFF874722)
}

private val InterTight = FontFamily(
    Font(R.font.inter_tight_regular, FontWeight.Normal),
    Font(R.font.inter_tight_medium, FontWeight.Medium),
    Font(R.font.inter_tight_bold, FontWeight.Bold),
)

private val Base = TextStyle(
    fontFamily = InterTight,
    fontFeatureSettings = "tnum",
    letterSpacing = (-0.005).em,
)

private val PosTypography = Typography(
    displayLarge = Base.copy(fontSize = 56.sp, lineHeight = 64.sp, fontWeight = FontWeight.Bold),
    displayMedium = Base.copy(fontSize = 48.sp, lineHeight = 56.sp, fontWeight = FontWeight.Bold),
    displaySmall = Base.copy(fontSize = 40.sp, lineHeight = 48.sp, fontWeight = FontWeight.Bold),
    headlineLarge = Base.copy(fontSize = 32.sp, lineHeight = 40.sp, fontWeight = FontWeight.Bold),
    headlineMedium = Base.copy(fontSize = 28.sp, lineHeight = 36.sp, fontWeight = FontWeight.Bold),
    headlineSmall = Base.copy(fontSize = 24.sp, lineHeight = 32.sp, fontWeight = FontWeight.Bold),
    titleLarge = Base.copy(fontSize = 22.sp, lineHeight = 28.sp, fontWeight = FontWeight.Bold),
    titleMedium = Base.copy(fontSize = 18.sp, lineHeight = 24.sp, fontWeight = FontWeight.Bold),
    titleSmall = Base.copy(fontSize = 15.sp, lineHeight = 20.sp, fontWeight = FontWeight.Bold),
    bodyLarge = Base.copy(fontSize = 18.sp, lineHeight = 26.sp),
    bodyMedium = Base.copy(fontSize = 16.sp, lineHeight = 22.sp),
    bodySmall = Base.copy(fontSize = 14.sp, lineHeight = 20.sp),
    labelLarge = Base.copy(fontSize = 17.sp, lineHeight = 22.sp, fontWeight = FontWeight.Bold),
    labelMedium = Base.copy(fontSize = 14.sp, lineHeight = 18.sp, fontWeight = FontWeight.Medium),
    labelSmall = Base.copy(fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.Medium),
)

private val PosColorScheme = lightColorScheme(
    primary = PosColors.Primary,
    onPrimary = PosColors.Inverse,
    primaryContainer = PosColors.PrimarySubtle,
    onPrimaryContainer = PosColors.Link,
    secondary = PosColors.Link,
    onSecondary = PosColors.Inverse,
    secondaryContainer = PosColors.PrimarySubtle,
    onSecondaryContainer = PosColors.Link,
    background = PosColors.Background,
    onBackground = PosColors.Foreground,
    surface = PosColors.Background,
    onSurface = PosColors.Foreground,
    surfaceVariant = PosColors.Muted,
    onSurfaceVariant = PosColors.MutedForeground,
    surfaceContainerLowest = PosColors.Control,
    surfaceContainerLow = PosColors.Card,
    surfaceContainer = PosColors.Card,
    surfaceContainerHigh = PosColors.Control,
    surfaceContainerHighest = PosColors.Muted,
    outline = PosColors.ControlBorder,
    outlineVariant = PosColors.Border,
    error = PosColors.Destructive,
    onError = PosColors.Inverse,
    errorContainer = PosColors.DestructiveSubtle,
    onErrorContainer = PosColors.DestructiveOnSubtle,
)

private val PosShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(6.dp),
    medium = RoundedCornerShape(8.dp),
    large = RoundedCornerShape(8.dp),
    extraLarge = RoundedCornerShape(12.dp),
)

@Composable
fun S700SelfTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = PosColorScheme, typography = PosTypography, shapes = PosShapes, content = content)
}
