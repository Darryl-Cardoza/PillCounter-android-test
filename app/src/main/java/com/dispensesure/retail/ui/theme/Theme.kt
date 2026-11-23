package com.dispensesure.retail.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalConfiguration
import com.dispensesure.retail.core.utils.constants.Dimens
import com.dispensesure.retail.core.utils.constants.LocalDimens
import com.dispensesure.retail.core.utils.constants.phoneDimens
import com.dispensesure.retail.core.utils.constants.tabletDimens

// Light color scheme
private val LightColorScheme = lightColorScheme(
    primary = PrimaryColor,
    secondary = SecondaryColor,
)

// Dark color scheme
//Currently app is configured only for light theme
private val DarkColorScheme = darkColorScheme(
    primary = PrimaryColor,
    secondary = SecondaryColor,
)

@Composable
fun DispenseSureRetailTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    lightColors: ColorScheme = LightColorScheme,
    darkColors: ColorScheme = DarkColorScheme,
    lightExtendedColors: ExtendedColors,
    darkExtendedColors: ExtendedColors,
    content: @Composable () -> Unit
) {
    val colorScheme = if (darkTheme) darkColors else lightColors
    val extendedColors = if (darkTheme) darkExtendedColors else lightExtendedColors
    val dimens = if (LocalConfiguration.current.screenWidthDp >= 600) tabletDimens else phoneDimens
    val statusColors = if (darkTheme) {
        StatusColors(
            warning = StatusWarningDark,
            warningSubtle = StatusWarningSubtleDark,
            error = StatusErrorDark,
            errorSubtle = StatusErrorSubtleDark,
        )
    } else {
        StatusColors(
            warning = StatusWarningLight,
            warningSubtle = StatusWarningSubtleLight,
            error = StatusErrorLight,
            errorSubtle = StatusErrorSubtleLight,
        )
    }

    CompositionLocalProvider(
        LocalExtendedColors provides extendedColors,
        LocalStatusColors provides statusColors,
        LocalDimens provides dimens,
        LocalIsDarkTheme provides darkTheme,
    ) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = Typography,
            content = content
        )
    }
}

// The light/dark choice the theme actually applied, so screens never re-derive it.
val LocalIsDarkTheme = staticCompositionLocalOf { false }

object AppTheme {
    val extendedColors: ExtendedColors
        @Composable
        get() = LocalExtendedColors.current

    val isDarkTheme: Boolean
        @Composable
        get() = LocalIsDarkTheme.current

    val dimens: Dimens
        @Composable
        get() = LocalDimens.current
}
