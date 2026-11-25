package com.dispensesure.retail.feature.expiry.presentation.compose

import android.content.res.Configuration
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.dispensesure.retail.R
import com.dispensesure.retail.core.region.LocalRegion
import com.dispensesure.retail.core.region.wording
import com.dispensesure.retail.core.utils.compose.WarningDialog
import com.dispensesure.retail.core.utils.compose.isPhonePortrait
import com.dispensesure.retail.feature.expiry.domain.ExpiryCard
import com.dispensesure.retail.feature.expiry.domain.ExpiryFlow
import com.dispensesure.retail.feature.expiry.domain.ExpiryReason
import com.dispensesure.retail.feature.expiry.domain.ExpiryWarning
import com.dispensesure.retail.ui.theme.AppStatusColors
import com.dispensesure.retail.ui.theme.AppTheme
import com.dispensesure.retail.ui.theme.DispenseSureRetailTheme
import com.dispensesure.retail.ui.theme.LocalExtendedColors
import java.time.LocalDate
import java.time.format.DateTimeFormatter

/** The expiry popup: copy from [dialogCopy] on the shared [WarningDialog] shell, plus the bottle card. */
@Composable
fun ExpiryWarningDialog(warning: ExpiryWarning, onReject: () -> Unit, onProceed: () -> Unit) {
    val copy = warning.dialogCopy()
    WarningDialog(
        title = stringResource(copy.title),
        message = stringResource(copy.body),
        dismissLabel = stringResource(copy.dismissLabel),
        onDismiss = onReject,
        confirmLabel = copy.proceedLabel?.let { stringResource(it) },
        onConfirm = onProceed.takeIf { copy.proceedLabel != null },
    ) {
        ExpiryCardContent(warning, copy.chip)
    }
}

@Composable
private fun ExpiryCardContent(warning: ExpiryWarning, chip: ExpiryChip?) {
    val stacked = isPhonePortrait()
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(AppTheme.extendedColors.secondaryBackground, RoundedCornerShape(10.dp))
            .padding(AppTheme.dimens.warningGap),
    ) {
        DrugRow(warning.card, chip, stacked)
        HorizontalDivider(Modifier.padding(vertical = 12.dp))
        DatesRow(warning, stacked)
    }
}

@Composable
private fun DrugRow(card: ExpiryCard, chip: ExpiryChip?, stacked: Boolean) {
    if (stacked) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            DrugIdentity(card)
            chip?.let { ChipBadge(it) }
        }
    } else {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) { DrugIdentity(card) }
            chip?.let {
                Spacer(Modifier.width(10.dp))
                ChipBadge(it)
            }
        }
    }
}

@Composable
private fun DrugIdentity(card: ExpiryCard) {
    val codeLine = expiryCodeLine(
        card = card,
        codeLabel = stringResource(LocalRegion.current.wording(R.string.ndc)).uppercase(),
        lotLabel = stringResource(R.string.expiry_warning_lot),
        rxLabel = stringResource(R.string.expiry_warning_rx),
    )
    Column {
        card.drugName?.takeIf { it.isNotBlank() }?.let {
            Text(it, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.primary)
        }
        if (codeLine.isNotEmpty()) {
            Text(codeLine, style = MaterialTheme.typography.bodySmall, color = AppTheme.extendedColors.textColor)
        }
    }
}

@Composable
private fun ChipBadge(chip: ExpiryChip) {
    val error = AppStatusColors.current.error
    val text = when (chip) {
        is ExpiryChip.DaysEarly -> stringResource(R.string.expiry_warning_days_early, chip.days)
        is ExpiryChip.DaysRemaining -> stringResource(R.string.expiry_warning_days_remaining, chip.days)
    }
    Row(
        modifier = Modifier
            .border(BorderStroke(1.dp, error.copy(alpha = 0.5f)), CircleShape)
            .padding(horizontal = 10.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(6.dp).background(error, CircleShape))
        Spacer(Modifier.width(6.dp))
        Text(text, style = MaterialTheme.typography.labelMedium, color = error, maxLines = 1)
    }
}

// Rx range (only when it caused the warning) and bottle expiry; side by side unless phone portrait.
@Composable
private fun DatesRow(warning: ExpiryWarning, stacked: Boolean) {
    val pattern = LocalRegion.current.numericDatePattern
    val formatter = remember(pattern) { DateTimeFormatter.ofPattern(pattern) }
    val start = warning.dosageStart
    val end = warning.dosageEnd
    val range: (@Composable () -> Unit)? = if (start != null && end != null) {
        { DateField(stringResource(R.string.expiry_warning_prescribed_range), "${formatter.format(start)} → ${formatter.format(end)}", AppTheme.extendedColors.textColor, Alignment.Start) }
    } else null
    val expiryLabel = stringResource(R.string.expiry_warning_bottle_expiry)
    val expiryValue = formatter.format(warning.bottleExpiry)
    val error = AppStatusColors.current.error
    if (stacked || range == null) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            range?.invoke()
            DateField(expiryLabel, expiryValue, error, Alignment.Start)
        }
    } else {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            range()
            DateField(expiryLabel, expiryValue, error, Alignment.End)
        }
    }
}

@Composable
private fun DateField(label: String, value: String, valueColor: Color, alignment: Alignment.Horizontal) {
    Column(horizontalAlignment = alignment) {
        Text(label, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.SemiBold, color = AppTheme.extendedColors.textColor)
        Text(value, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = valueColor)
    }
}

// ───────────────────────────── Previews ─────────────────────────────

private val previewWarning = ExpiryWarning(
    reason = ExpiryReason.BeforeDosageEnd(7),
    isBlocking = false,
    flow = ExpiryFlow.DISPENSE,
    bottleExpiry = LocalDate.of(2026, 2, 14),
    dosageStart = LocalDate.of(2026, 2, 1),
    dosageEnd = LocalDate.of(2026, 2, 21),
    card = ExpiryCard("Levothyroxine Disulphide 50mg", "02244827", "4829K", "1235547666756rx"),
)

// The default extended colours are the dark set; light previews swap in the white surface token.
@Composable
private fun ExpiryPreview(dark: Boolean = false, warning: ExpiryWarning = previewWarning) {
    val darkColors = LocalExtendedColors.current
    val lightColors = darkColors.copy(primaryBackground = darkColors.inputBackground, secondaryBackground = darkColors.inputBackground)
    DispenseSureRetailTheme(darkTheme = dark, lightExtendedColors = lightColors, darkExtendedColors = darkColors) {
        Box(Modifier.fillMaxSize()) { ExpiryWarningDialog(warning, onReject = {}, onProceed = {}) }
    }
}

@Preview(name = "Tablet", device = "spec:width=1280dp,height=800dp,dpi=240")
@Composable
private fun ExpiryWarningTabletPreview() = ExpiryPreview()

@Preview(name = "Phone portrait", device = "spec:width=411dp,height=891dp")
@Composable
private fun ExpiryWarningPhonePortraitPreview() = ExpiryPreview()

@Preview(name = "Phone landscape", device = "spec:width=891dp,height=411dp")
@Composable
private fun ExpiryWarningPhoneLandscapePreview() = ExpiryPreview()

@Preview(name = "Dark, blocking", device = "spec:width=1280dp,height=800dp,dpi=240", uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun ExpiryWarningDarkBlockingPreview() =
    ExpiryPreview(dark = true, warning = previewWarning.copy(reason = ExpiryReason.Expired, isBlocking = true, dosageStart = null, dosageEnd = null))
