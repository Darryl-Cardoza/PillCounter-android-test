package com.dispensesure.retail.ui.theme

import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

data class ExtendedColors(
    val primaryBackground: Color,
    val secondaryBackground: Color,
    val textColor: Color,
    val inputBackground: Color,
    val statusChipBackgroundOnPrimary: Color,
    val statusChipBackgroundOnSecondary: Color,
)

val LocalExtendedColors = staticCompositionLocalOf {
    ExtendedColors(
        primaryBackground = PrimaryBackground,
        secondaryBackground = SecondaryBackground,
        textColor = TextColor,
        inputBackground = inputBackground,
        statusChipBackgroundOnPrimary = statusChipBackgroundOnPrimary,
        statusChipBackgroundOnSecondary = statusChipBackgroundOnSecondary
    )
}

// Fixed status colors — not server-driven. Access via AppStatusColors in composables.
data class StatusColors(
    val warning: Color,
    val warningSubtle: Color,
    val error: Color,
    val errorSubtle: Color,
)

val LocalStatusColors = staticCompositionLocalOf {
    StatusColors(
        warning = StatusWarningLight,
        warningSubtle = StatusWarningSubtleLight,
        error = StatusErrorLight,
        errorSubtle = StatusErrorSubtleLight,
    )
}

object AppStatusColors {
    val current: StatusColors
        @Composable get() = LocalStatusColors.current
}
