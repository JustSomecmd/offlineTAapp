package io.github.justsomecmd.savedvideos.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val Light =
    lightColorScheme(
        primary = Color(0xFFA63A25),
        onPrimary = Color.White,
        primaryContainer = Color(0xFFFFDAD2),
        onPrimaryContainer = Color(0xFF3F0400),
        secondaryContainer = Color(0xFFFBE0D8),
        onSecondaryContainer = Color(0xFF2C1510),
        background = Color(0xFFFFF8F5),
        onBackground = Color(0xFF231917),
        surface = Color(0xFFFFF8F5),
        onSurface = Color(0xFF231917),
        surfaceVariant = Color(0xFFF1DFDA),
        onSurfaceVariant = Color(0xFF5E4A45),
        surfaceContainerLow = Color(0xFFFFF1EC),
        surfaceContainer = Color(0xFFFCEAE5),
        surfaceContainerHigh = Color(0xFFF7E4DF),
        surfaceContainerHighest = Color(0xFFF1DFDA),
        outline = Color(0xFF8A736D),
        outlineVariant = Color(0xFFDDC4BD),
    )

private val Dark =
    darkColorScheme(
        primary = Color(0xFFFFB4A3),
        onPrimary = Color(0xFF5F1507),
        primaryContainer = Color(0xFF832917),
        onPrimaryContainer = Color(0xFFFFDAD2),
        secondaryContainer = Color(0xFF5B3F38),
        onSecondaryContainer = Color(0xFFFFDAD2),
        background = Color(0xFF171210),
        onBackground = Color(0xFFF1DFDA),
        surface = Color(0xFF171210),
        onSurface = Color(0xFFF1DFDA),
        surfaceVariant = Color(0xFF53433F),
        onSurfaceVariant = Color(0xFFD8C2BC),
        surfaceContainerLow = Color(0xFF1F1917),
        surfaceContainer = Color(0xFF251E1B),
        surfaceContainerHigh = Color(0xFF302825),
        surfaceContainerHighest = Color(0xFF3B3330),
        outline = Color(0xFFA08C87),
        outlineVariant = Color(0xFF53433F),
    )

/** A little larger than usual throughout, for reading without glasses. */
private val Text =
    Typography(
        headlineLarge = TextStyle(fontSize = 34.sp, lineHeight = 40.sp, fontWeight = FontWeight.Bold),
        headlineSmall =
            TextStyle(fontSize = 25.sp, lineHeight = 31.sp, fontWeight = FontWeight.Bold),
        titleLarge =
            TextStyle(fontSize = 22.sp, lineHeight = 28.sp, fontWeight = FontWeight.SemiBold),
        titleMedium =
            TextStyle(fontSize = 18.sp, lineHeight = 24.sp, fontWeight = FontWeight.SemiBold),
        bodyLarge = TextStyle(fontSize = 18.sp, lineHeight = 26.sp),
        bodyMedium = TextStyle(fontSize = 16.sp, lineHeight = 22.sp),
        labelLarge =
            TextStyle(fontSize = 17.sp, lineHeight = 22.sp, fontWeight = FontWeight.SemiBold),
        labelMedium = TextStyle(fontSize = 14.sp, lineHeight = 18.sp, fontWeight = FontWeight.Medium),
    )

@Composable
fun SavedVideosTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = if (isSystemInDarkTheme()) Dark else Light,
        typography = Text,
        shapes = Shapes(medium = RoundedCornerShape(14.dp), large = RoundedCornerShape(20.dp)),
        content = content,
    )
}
