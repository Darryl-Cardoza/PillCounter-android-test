package com.dispensesure.retail.core.utils.compose

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.dispensesure.retail.core.utils.common.UserInterfaceUtils
import com.dispensesure.retail.ui.theme.AppStatusColors
import com.dispensesure.retail.ui.theme.AppTheme

/**
 * Generic warning popup: icon, title, message, optional [content] card, and one or two buttons.
 * Only the buttons close it. With no confirm, the dismiss button is the filled one.
 */
@Composable
fun WarningDialog(
    title: String,
    message: String,
    dismissLabel: String,
    onDismiss: () -> Unit,
    confirmLabel: String? = null,
    onConfirm: (() -> Unit)? = null,
    content: (@Composable () -> Unit)? = null,
) {
    Dialog(
        onDismissRequest = {},
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            dismissOnBackPress = false,
            dismissOnClickOutside = false,
        ),
    ) {
        val dimens = AppTheme.dimens
        // A phone held upright needs most of its narrow width; everything else uses 60%.
        val widthFraction = if (isPhonePortrait()) 0.9f else 0.6f
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = AppTheme.extendedColors.primaryBackground,
            modifier = Modifier.fillMaxWidth(widthFraction).widthIn(max = dimens.warningDialogMaxWidth),
        ) {
            Column(
                modifier = Modifier.padding(
                    horizontal = dimens.warningDialogHorizontalPadding,
                    vertical = dimens.warningDialogVerticalPadding,
                ),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                // Text and card scroll on short screens; the buttons stay pinned below.
                Column(
                    modifier = Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    WarningIcon()
                    Spacer(Modifier.height(dimens.warningGap))
                    WarningText(title, message)
                    if (content != null) {
                        Spacer(Modifier.height(dimens.warningGap))
                        content()
                    }
                }
                Spacer(Modifier.height(dimens.warningGap))
                WarningButtons(dismissLabel, onDismiss, confirmLabel, onConfirm)
            }
        }
    }
}

/** Phone held upright: buttons and card parts stack instead of sitting side by side. */
@Composable
fun isPhonePortrait(): Boolean = !UserInterfaceUtils.isTablet() && !UserInterfaceUtils.isLandscape()

@Composable
private fun WarningIcon() {
    val status = AppStatusColors.current
    val circle = AppTheme.dimens.warningIconSize
    Box(
        modifier = Modifier.size(circle).background(status.errorSubtle, CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        Icon(Icons.Outlined.WarningAmber, contentDescription = null, tint = status.error, modifier = Modifier.size(circle / 2))
    }
}

@Composable
private fun WarningText(title: String, message: String) {
    val textColor = AppTheme.extendedColors.textColor
    Text(
        text = title.uppercase(),
        style = MaterialTheme.typography.titleMedium,
        fontWeight = FontWeight.Bold,
        color = textColor,
        textAlign = TextAlign.Center,
    )
    Spacer(Modifier.height(8.dp))
    Text(
        text = message,
        style = MaterialTheme.typography.bodyMedium,
        color = textColor,
        textAlign = TextAlign.Center,
    )
}

@Composable
private fun WarningButtons(
    dismissLabel: String,
    onDismiss: () -> Unit,
    confirmLabel: String?,
    onConfirm: (() -> Unit)?,
) {
    val confirm: (@Composable (Modifier) -> Unit)? =
        if (confirmLabel != null && onConfirm != null) { m -> FilledWarningButton(confirmLabel, onConfirm, m) } else null
    val dismiss: @Composable (Modifier) -> Unit = { m ->
        if (confirm == null) FilledWarningButton(dismissLabel, onDismiss, m) else OutlinedWarningButton(dismissLabel, onDismiss, m)
    }
    if (isPhonePortrait()) {
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            confirm?.invoke(Modifier.fillMaxWidth())
            dismiss(Modifier.fillMaxWidth())
        }
    } else {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            dismiss(Modifier.weight(1f))
            confirm?.invoke(Modifier.weight(1f))
        }
    }
}

@Composable
private fun FilledWarningButton(label: String, onClick: () -> Unit, modifier: Modifier) {
    Button(
        onClick = onClick,
        modifier = modifier.height(AppTheme.dimens.buttonHeight),
        shape = RoundedCornerShape(AppTheme.dimens.buttonCornerRadius),
        colors = ButtonDefaults.buttonColors(
            containerColor = MaterialTheme.colorScheme.primary,
            contentColor = AppTheme.extendedColors.statusChipBackgroundOnPrimary,
        ),
    ) { ButtonLabel(label) }
}

@Composable
private fun OutlinedWarningButton(label: String, onClick: () -> Unit, modifier: Modifier) {
    val primary = MaterialTheme.colorScheme.primary
    OutlinedButton(
        onClick = onClick,
        modifier = modifier.height(AppTheme.dimens.buttonHeight),
        shape = RoundedCornerShape(AppTheme.dimens.buttonCornerRadius),
        border = BorderStroke(1.dp, primary),
        colors = ButtonDefaults.outlinedButtonColors(contentColor = primary),
    ) { ButtonLabel(label) }
}

@Composable
private fun ButtonLabel(label: String) {
    Text(text = label.uppercase(), fontWeight = FontWeight.SemiBold, maxLines = 1)
}
