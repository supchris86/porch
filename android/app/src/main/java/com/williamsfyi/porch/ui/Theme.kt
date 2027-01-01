package com.williamsfyi.porch.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

/** Porch's colours: the warm orange of its banner, cardboard, and the status colours of a tracking app. */
object PorchColors {
    val orange = Color(0xFFE8743B)
    val orangeDark = Color(0xFFFFA56F)
    val cardboard = Color(0xFFE9A86A)
    val cardboardDark = Color(0xFF8A5A33)
    val ink = Color(0xFF3B2A20)
    val delivered = Color(0xFF3FB27F)
    val problem = Color(0xFFE05A4E)
    val transit = Color(0xFF4A8FE2)
    val today = Color(0xFFF29A2E)
    val waiting = Color(0xFF9AA0A6)
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun PorchTheme(dark: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    val scheme = if (dark) darkColorScheme(
        primary = PorchColors.orangeDark, onPrimary = Color(0xFF4A1B00), primaryContainer = Color(0xFF6B2E0C), onPrimaryContainer = Color(0xFFFFDBCB),
        secondaryContainer = Color(0xFF4A3426), onSecondaryContainer = Color(0xFFFFDCC6),
        background = Color(0xFF17120F), surface = Color(0xFF17120F), surfaceContainerLowest = Color(0xFF110D0A),
        surfaceContainerLow = Color(0xFF201A16), surfaceContainer = Color(0xFF251E1A), surfaceContainerHigh = Color(0xFF2F2722), surfaceContainerHighest = Color(0xFF3A312B),
    ) else lightColorScheme(
        primary = PorchColors.orange, onPrimary = Color.White, primaryContainer = Color(0xFFFFE3D3), onPrimaryContainer = Color(0xFF4A1B00),
        secondaryContainer = Color(0xFFFFEBDC), onSecondaryContainer = Color(0xFF3B2A20),
        background = Color(0xFFFFFBF7), surface = Color(0xFFFFFBF7), surfaceContainerLowest = Color.White,
        surfaceContainerLow = Color(0xFFFFF5EE), surfaceContainer = Color(0xFFFCEFE6), surfaceContainerHigh = Color(0xFFF7E9DF), surfaceContainerHighest = Color(0xFFF1E3D8),
        onSurfaceVariant = Color(0xFF6E6159), outlineVariant = Color(0xFFEADDD4),
    )
    MaterialExpressiveTheme(colorScheme = scheme, motionScheme = MotionScheme.expressive(), typography = PostTypography, content = content)
}
