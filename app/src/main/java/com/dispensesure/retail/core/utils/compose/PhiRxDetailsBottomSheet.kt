package com.dispensesure.retail.core.utils.compose

import android.content.res.Configuration
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dispensesure.retail.R
import com.dispensesure.retail.core.region.LocalRegion
import com.dispensesure.retail.core.region.Region
import com.dispensesure.retail.core.region.regionStringResource
import androidx.compose.ui.res.stringResource
import com.dispensesure.retail.core.utils.common.UserInterfaceUtils.ActionButtonPrimary
import com.dispensesure.retail.core.utils.common.UserInterfaceUtils.HollowButton
import com.dispensesure.retail.ui.theme.AppTheme
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** yyyyMMdd → dd-MM-yyyy (CA) or MM/dd/yyyy (US). */
private fun formatDobValue(raw: String?, isCanada: Boolean): String {
    if (raw == null) return "-"
    if (raw.length != 8) return raw
    val y = raw.substring(0, 4)
    val m = raw.substring(4, 6)
    val d = raw.substring(6, 8)
    return if (isCanada) "$d-$m-$y" else "$m/$d/$y"
}

/** Epoch millis → human date per region: MM/dd/yyyy (US) or yyyy-MM-dd (CA). */
private fun formatEpochDate(millis: Long, isCanada: Boolean): String {
    if (millis <= 0L) return "-"
    val pattern = if (isCanada) "yyyy-MM-dd" else "MM/dd/yyyy"
    return SimpleDateFormat(pattern, Locale.US).format(Date(millis))
}

/**
 * Maps standard HL7 frequency codes to a string resource ID.
 * Returns null for unknown codes so the caller can fall back to the raw code.
 */
private fun frequencyCodeResId(code: String?): Int? {
    if (code.isNullOrBlank()) return null
    return when (code.uppercase().trim()) {
        "QD", "QAD", "DAILY", "1X/DAY", "ONCE DAILY"  -> R.string.phi_freq_once_daily
        "BID", "Q12H", "2X/DAY", "TWICE DAILY"         -> R.string.phi_freq_twice_daily
        "TID", "Q8H", "3X/DAY", "THREE TIMES DAILY"    -> R.string.phi_freq_three_times_daily
        "QID", "4X/DAY", "FOUR TIMES DAILY"             -> R.string.phi_freq_four_times_daily
        "Q6H"                                           -> R.string.phi_freq_every_6_hours
        "Q4H", "6X/DAY"                                -> R.string.phi_freq_every_4_hours
        "QHS", "QN", "NIGHTLY"                         -> R.string.phi_freq_at_bedtime
        "Q48H", "QOD", "EOD", "EVERY OTHER DAY"        -> R.string.phi_freq_every_other_day
        "QW", "WEEKLY", "1X/WEEK"                      -> R.string.phi_freq_once_weekly
        "BIW", "2X/WEEK"                               -> R.string.phi_freq_twice_weekly
        "TIW", "3X/WEEK"                               -> R.string.phi_freq_three_times_weekly
        "QM", "MONTHLY", "1X/MONTH"                    -> R.string.phi_freq_once_monthly
        "PRN", "AS NEEDED"                             -> R.string.phi_freq_as_needed
        "STAT", "NOW"                                  -> R.string.phi_freq_immediately
        else -> null
    }
}

private fun formatName(fName: String?, lName: String?): String {
    val f = fName?.trim().orEmpty()
    val l = lName?.trim().orEmpty()
    return when {
        l.isNotEmpty() && f.isNotEmpty() -> "$l, $f"
        l.isNotEmpty() -> l
        f.isNotEmpty() -> f
        else -> "-"
    }
}

private fun orDash(value: String?): String = if (value.isNullOrBlank()) "-" else value.trim()

/**
 * Inline (NOT overlay) version of the PHI Rx details panel — renders directly as a
 * sibling composable inside a Row/Box in landscape so the camera stays visible alongside
 * it. The caller controls the size via [modifier]. Equivalent to [VerifyRxDetailsInlinePanel]
 * but with the full PHI layout.
 */
@Composable
fun PhiRxDetailsInlinePanel(
    drugName: String,
    quantity: String,
    bucket: String,
    ndcNumber: String,
    rxNumber: String,
    strength: String = "",
    drugImage: String = "",
    sigDirections: String? = null,
    sigFrequencyCode: String? = null,
    sigRefillsRemaining: Int? = null,
    txnCreatedAt: Long = 0L,
    patientFName: String? = null,
    patientLName: String? = null,
    patientDob: String? = null,
    patientPhone: String? = null,
    prescriberFName: String? = null,
    prescriberLName: String? = null,
    prescriberDea: String? = null,
    facilityName: String? = null,
    onCancel: () -> Unit,
    onProceed: () -> Unit,
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 20.dp,
) {
    val isTablet = LocalConfiguration.current.smallestScreenWidthDp >= 600
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(cornerRadius))
            .background(AppTheme.extendedColors.secondaryBackground)
    ) {
        PhiSheetBody(
            data = PhiSheetData(
                drugName = drugName, quantity = quantity, bucket = bucket,
                ndcNumber = ndcNumber, rxNumber = rxNumber, strength = strength,
                drugImage = drugImage, sigDirections = sigDirections,
                sigFrequencyCode = sigFrequencyCode, sigRefillsRemaining = sigRefillsRemaining,
                txnCreatedAt = txnCreatedAt, patientFName = patientFName,
                patientLName = patientLName, patientDob = patientDob,
                patientPhone = patientPhone, prescriberFName = prescriberFName,
                prescriberLName = prescriberLName, prescriberDea = prescriberDea,
                facilityName = facilityName,
            ),
            isLandscape = true,
            isTablet = isTablet,
            onCancel = onCancel,
            onProceed = onProceed,
        )
    }
}

/**
 * Orientation-aware PHI Rx details sheet — shown instead of [VerifyRxDetailsSheet]
 * when `isPhiEnabled = true` on the dispense flow. Matches the Figma iPad design:
 * drug name, Rx/NDC row, tiles, SIG box, two-column patient/prescriber section, buttons.
 *
 * Portrait only — for landscape use [PhiRxDetailsInlinePanel] rendered directly in the
 * calling BoxScope so the camera stays visible alongside it.
 */
@Composable
fun PhiRxDetailsSheet(
    drugName: String,
    quantity: String,
    bucket: String,
    ndcNumber: String,
    rxNumber: String,
    strength: String = "",
    drugImage: String = "",
    sigDirections: String? = null,
    sigFrequencyCode: String? = null,
    sigRefillsRemaining: Int? = null,
    txnCreatedAt: Long = 0L,
    patientFName: String? = null,
    patientLName: String? = null,
    patientDob: String? = null,
    patientPhone: String? = null,
    prescriberFName: String? = null,
    prescriberLName: String? = null,
    prescriberDea: String? = null,
    facilityName: String? = null,
    onCancel: () -> Unit,
    onProceed: () -> Unit,
    dismissible: Boolean = false,
) {
    val isTablet = LocalConfiguration.current.smallestScreenWidthDp >= 600
    val data = PhiSheetData(
        drugName = drugName, quantity = quantity, bucket = bucket,
        ndcNumber = ndcNumber, rxNumber = rxNumber, strength = strength,
        drugImage = drugImage, sigDirections = sigDirections,
        sigFrequencyCode = sigFrequencyCode, sigRefillsRemaining = sigRefillsRemaining,
        txnCreatedAt = txnCreatedAt, patientFName = patientFName,
        patientLName = patientLName, patientDob = patientDob,
        patientPhone = patientPhone, prescriberFName = prescriberFName,
        prescriberLName = prescriberLName, prescriberDea = prescriberDea,
        facilityName = facilityName,
    )
    if (isTablet) {
        PhiTabletBottomSheet(data, onCancel, onProceed, dismissible)
    } else {
        PhiPhoneBottomSheet(data, onCancel, onProceed, dismissible)
    }
}

private data class PhiSheetData(
    val drugName: String,
    val quantity: String,
    val bucket: String,
    val ndcNumber: String,
    val rxNumber: String,
    val strength: String,
    val drugImage: String,
    val sigDirections: String?,
    val sigFrequencyCode: String?,
    val sigRefillsRemaining: Int?,
    val txnCreatedAt: Long,
    val patientFName: String?,
    val patientLName: String?,
    val patientDob: String?,
    val patientPhone: String?,
    val prescriberFName: String?,
    val prescriberLName: String?,
    val prescriberDea: String?,
    val facilityName: String?,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PhiPhoneBottomSheet(
    data: PhiSheetData,
    onCancel: () -> Unit,
    onProceed: () -> Unit,
    dismissible: Boolean,
) {
    val sheetState = rememberModalBottomSheetState(
        skipPartiallyExpanded = true,
        confirmValueChange = { if (dismissible) true else it != SheetValue.Hidden }
    )
    ModalBottomSheet(
        onDismissRequest = { if (dismissible) onCancel() },
        sheetState = sheetState,
        containerColor = AppTheme.extendedColors.secondaryBackground,
        dragHandle = null,
        shape = RoundedCornerShape(20.dp),
        contentWindowInsets = { WindowInsets(0, 0, 0, 0) },
    ) {
        HideSystemBarsInCurrentWindow()
        PhiSheetBody(data = data, isLandscape = false, onCancel = onCancel, onProceed = onProceed)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PhiTabletBottomSheet(
    data: PhiSheetData,
    onCancel: () -> Unit,
    onProceed: () -> Unit,
    dismissible: Boolean,
) {
    val sheetState = rememberModalBottomSheetState(
        skipPartiallyExpanded = true,
        confirmValueChange = { if (dismissible) true else it != SheetValue.Hidden }
    )
    ModalBottomSheet(
        onDismissRequest = { if (dismissible) onCancel() },
        sheetState = sheetState,
        containerColor = AppTheme.extendedColors.secondaryBackground,
        dragHandle = null,
        shape = RoundedCornerShape(24.dp),
        contentWindowInsets = { WindowInsets(0, 0, 0, 0) },
        sheetMaxWidth = Dp.Unspecified,
    ) {
        HideSystemBarsInCurrentWindow()
        PhiSheetBody(data = data, isLandscape = false, isTablet = true, onCancel = onCancel, onProceed = onProceed)
    }
}

@Composable
private fun PhiSheetBody(
    data: PhiSheetData,
    isLandscape: Boolean,
    isTablet: Boolean = false,
    onCancel: () -> Unit,
    onProceed: () -> Unit,
) {
    val hPad = if (isTablet) 24.dp else if (isLandscape) 18.dp else 16.dp
    val vPad = if (isTablet) 24.dp else if (isLandscape) 16.dp else 20.dp

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = hPad, vertical = vPad)
            .verticalScroll(rememberScrollState()),
    ) {
        // Drug name
        Text(
            text = data.drugName.ifBlank { "-" },
            color = MaterialTheme.colorScheme.secondary,
            fontSize = if (isTablet) 20.sp else 17.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )

        Spacer(Modifier.height(8.dp))

        // Rx number | NDC/DIN
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(24.dp),
        ) {
            PhiInfoItem(label = stringResource(R.string.phi_label_rx_number), value = orDash(data.rxNumber), modifier = Modifier.weight(1f))
            PhiInfoItem(
                label = regionStringResource(R.string.ndc_number),
                value = orDash(data.ndcNumber),
                modifier = Modifier.weight(1f),
            )
        }

        Spacer(Modifier.height(16.dp))

        // Tiles row — reuses internal function from VerifyRxDetailsBottomSheet
        DetailTilesRow(
            quantity = data.quantity,
            drugImage = data.drugImage,
            strength = data.strength,
            bucket = data.bucket,
            compact = true,
            spacing = if (isTablet) 10.dp else 8.dp,
        )

        Spacer(Modifier.height(14.dp))

        // SIG box — always shown so the user can see frequency/refills/date even when no sig text
        SigBox(
            sigDirections = data.sigDirections,
            frequencyCode = data.sigFrequencyCode,
            refillsRemaining = data.sigRefillsRemaining,
            txnCreatedAt = data.txnCreatedAt,
        )
        Spacer(Modifier.height(14.dp))

        // Patient | Prescriber divider
        HorizontalDivider(
            thickness = 1.dp,
            color = AppTheme.extendedColors.textColor.copy(alpha = 0.3f),
        )
        Spacer(Modifier.height(12.dp))

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(IntrinsicSize.Min),
        ) {
            PatientColumn(data = data, modifier = Modifier.weight(1f))

            VerticalDivider(
                modifier = Modifier
                    .fillMaxHeight()
                    .padding(horizontal = 8.dp),
                thickness = 1.dp,
                color = AppTheme.extendedColors.textColor.copy(alpha = 0.3f),
            )

            PrescriberColumn(data = data, modifier = Modifier.weight(1f))
        }

        Spacer(Modifier.height(20.dp))

        // Buttons
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally),
        ) {
            val btnMod = if (isTablet) Modifier.weight(1f) else Modifier.width(130.dp)
            Box(modifier = btnMod) {
                HollowButton(
                    text = stringResource(R.string.cancel),
                    onClick = onCancel,
                    color = MaterialTheme.colorScheme.primary,
                    fixedWidth = false,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            Box(modifier = btnMod) {
                ActionButtonPrimary(
                    text = stringResource(R.string.proceed),
                    onClick = onProceed,
                    color = MaterialTheme.colorScheme.primary,
                    fixedWidth = false,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

@Composable
private fun SigBox(
    sigDirections: String?,
    frequencyCode: String?,
    refillsRemaining: Int?,
    txnCreatedAt: Long,
) {
    val isCanada = LocalRegion.current == Region.CA
    val sigBg = MaterialTheme.colorScheme.primary.copy(alpha = 0.08f)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(sigBg)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(
            text = stringResource(R.string.phi_label_sig_directions),
            color = AppTheme.extendedColors.textColor,
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = 0.5.sp,
        )
        if (!sigDirections.isNullOrBlank()) {
            Text(
                text = sigDirections,
                color = AppTheme.extendedColors.textColor,
                fontSize = 13.sp,
                lineHeight = 18.sp,
            )
        }
        // Metadata row: frequency · refills · date received — always rendered
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            val freqResId = frequencyCodeResId(frequencyCode)
            val freqDisplay = if (freqResId != null) stringResource(freqResId) else (frequencyCode ?: "-")
            PhiInfoItem(
                label = stringResource(R.string.phi_label_frequency),
                value = freqDisplay,
                modifier = Modifier.weight(1f),
            )
            PhiInfoItem(
                label = stringResource(R.string.phi_label_refills),
                value = refillsRemaining?.toString() ?: "-",
                modifier = Modifier.weight(1f),
            )
            PhiInfoItem(
                label = stringResource(R.string.phi_label_date_received),
                value = formatEpochDate(txnCreatedAt, isCanada),
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun PatientColumn(data: PhiSheetData, modifier: Modifier = Modifier) {
    val isCanada = LocalRegion.current == Region.CA
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        PhiSectionHeader(label = stringResource(R.string.phi_label_patient))
        PhiInfoItem(label = stringResource(R.string.phi_label_name), value = formatName(data.patientFName, data.patientLName))
        PhiInfoItem(label = stringResource(R.string.phi_label_dob), value = formatDobValue(data.patientDob, isCanada))
        PhiInfoItem(label = stringResource(R.string.phone_number), value = orDash(data.patientPhone))
    }
}

@Composable
private fun PrescriberColumn(data: PhiSheetData, modifier: Modifier = Modifier) {
    val isCanada = LocalRegion.current == Region.CA
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        PhiSectionHeader(label = stringResource(R.string.phi_label_prescriber))
        PhiInfoItem(label = stringResource(R.string.phi_label_name), value = formatName(data.prescriberFName, data.prescriberLName))
        if (!isCanada) {
            PhiInfoItem(label = stringResource(R.string.phi_label_dea_number), value = orDash(data.prescriberDea))
        }
        PhiInfoItem(label = stringResource(R.string.phi_label_clinic), value = orDash(data.facilityName))
    }
}

@Composable
private fun PhiSectionHeader(label: String) {
    Text(
        text = label,
        color = AppTheme.extendedColors.textColor,
        fontSize = 11.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = 0.5.sp,
    )
}

@Composable
private fun PhiInfoItem(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(1.dp)) {
        Text(
            text = label,
            color = AppTheme.extendedColors.textColor,
            fontSize = 11.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = value,
            color = AppTheme.extendedColors.textColor.copy(alpha = 0.9f),
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
