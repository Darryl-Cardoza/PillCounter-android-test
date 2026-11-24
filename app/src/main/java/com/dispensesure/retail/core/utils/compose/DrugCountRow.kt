package com.dispensesure.retail.core.utils.compose

import androidx.annotation.DrawableRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.PriorityHigh
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.rememberAsyncImagePainter
import coil.request.ImageRequest
import com.dispensesure.retail.R
import com.dispensesure.retail.core.region.LocalRegion
import com.dispensesure.retail.core.region.Region
import com.dispensesure.retail.core.region.wording
import com.dispensesure.retail.core.utils.common.UserInterfaceUtils
import com.dispensesure.retail.core.utils.common.UserInterfaceUtils.responsiveDp
import com.dispensesure.retail.core.utils.common.UserInterfaceUtils.responsiveSp
import com.dispensesure.retail.core.utils.common.drugDisplayName
import com.dispensesure.retail.ui.theme.AppStatusColors
import com.dispensesure.retail.ui.theme.AppTheme
import java.io.File

data class DrugCountRowData(
    val barcodeImage: String?,
    val ndc: String?,
    val drugType: String?,
    val drugName: String,
    val date: String,
    val bucketId: String?,
    val targetCount: Int,
    val strength: String? = null,
    val dosageForm: String? = null,
    /** Absolute local path to the downloaded drug image (.webp). Shown first when available. */
    val drugImagePath: String? = null,
    val rxNo: String? = null,
    val refillNo: String? = null,
    // Status flags — null/false for non-dashboard call sites (they compile unchanged).
    val patientFamilyName: String? = null,
    val patientGivenName: String? = null,
    val isHighPriority: Boolean = false,
    val isHazardous: Boolean = false,
    val isControlled: Boolean = false,
    /** Trimmed, uppercased schedule code (e.g. "CII", "N") — non-null when isControlled. */
    val scheduleCode: String? = null,
)

private const val IdentifierLineSeparator = "  •  "

// Second line of a drug row: "Rx 7654321-2  •  340B  •  NDC 00628115".
// Rx, bucket, and drug code render when present. Schedule code moved to status pills.
// Missing parts are dropped with no dangling bullet.
internal fun DrugCountRowData.buildIdentifierLine(
    region: Region,
    rxLabel: (String) -> String,
    ndcLabel: (String) -> String,
): String {
    val rx = rxNo.trimmedOrNull()
    val ndcValue = ndc.trimmedOrNull()
    val rxPart = rx?.let { rxLabel(listOfNotNull(it, refillNo.trimmedOrNull()).joinToString("-")) }
    val bucket = bucketId.trimmedOrNull()?.takeIf { region.showsBucket }
    val ndcPart = ndcValue?.let { ndcLabel(it) }
    return listOfNotNull(rxPart, bucket, ndcPart).joinToString(IdentifierLineSeparator)
}

// Trimmed value, or null when missing or blank.
private fun String?.trimmedOrNull(): String? = this?.trim()?.takeIf { it.isNotEmpty() }

@Composable
fun DrugCountRowData.identifierLine(): String {
    val resources = LocalResources.current
    val loggedInRegion = LocalRegion.current
    return buildIdentifierLine(
        region = loggedInRegion,
        rxLabel = { resources.getString(R.string.rx_value, it) },
        ndcLabel = { resources.getString(loggedInRegion.wording(R.string.ndc_value), it) },
    )
}

/**
 * Picks a vector icon for a dosage form string (e.g. "CAPSULE, EXTENDED RELEASE").
 * Defaults to the capsule icon for unknown / missing forms.
 */
@DrawableRes
internal fun dosageFormIcon(dosageForm: String?): Int {
    val form = dosageForm?.uppercase().orEmpty()
    return when {
        "CAPSULE" in form -> R.drawable.pill_icon_48
        "TABLET" in form -> R.drawable.pill_tablet
        else -> R.drawable.pill_icon_48
    }
}

// A single status pill: rounded capsule with tinted icon, text, and border.
@Composable
internal fun StatusPill(
    text: String,
    icon: ImageVector,
    tint: Color,
    fill: Color,
) {
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(fill)
            .border(width = 1.dp, color = tint.copy(alpha = 0.4f), shape = RoundedCornerShape(50))
            .padding(horizontal = 7.dp, vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = tint,
            modifier = Modifier.size(responsiveDp(11.dp)),
        )
        Text(
            text = text,
            fontSize = responsiveSp(7.sp),
            fontWeight = FontWeight.SemiBold,
            color = tint,
            maxLines = 1,
        )
    }
}

// Icon-only pill for mobile — same capsule shape/colors as StatusPill, label omitted.
@Composable
internal fun StatusIconPill(
    icon: ImageVector,
    tint: Color,
    fill: Color,
) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(fill)
            .border(width = 1.dp, color = tint.copy(alpha = 0.4f), shape = RoundedCornerShape(50))
            .padding(4.dp),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = tint,
            modifier = Modifier.size(responsiveDp(11.dp)),
        )
    }
}

// Row of icon-only pills for mobile — same colors as StatusPillRow, text removed.
@Composable
internal fun StatusIconRow(
    data: DrugCountRowData,
    modifier: Modifier = Modifier,
) {
    val hasAny = data.isHighPriority || data.isHazardous || data.isControlled
    if (!hasAny) return
    val status = AppStatusColors.current
    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(3.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (data.isHighPriority) {
            StatusIconPill(
                icon = Icons.Outlined.PriorityHigh,
                tint = status.error,
                fill = status.errorSubtle,
            )
        }
        if (data.isHazardous) {
            StatusIconPill(
                icon = Icons.Outlined.WarningAmber,
                tint = status.warning,
                fill = status.warningSubtle,
            )
        }
        if (data.isControlled) {
            StatusIconPill(
                icon = Icons.Outlined.Shield,
                tint = MaterialTheme.colorScheme.secondary,
                fill = MaterialTheme.colorScheme.secondary.copy(alpha = 0.08f),
            )
        }
    }
}

// Pill row for a queue card — scrolls horizontally so it never wraps into the text block.
// maxWidth caps the row on the standard card so it cannot push the count off screen.
@Composable
internal fun StatusPillRow(
    data: DrugCountRowData,
    modifier: Modifier = Modifier,
    maxWidth: Dp = Dp.Unspecified,
) {
    val hasAny = data.isHighPriority || data.isHazardous || data.isControlled
    if (!hasAny) return
    val status = AppStatusColors.current
    Row(
        modifier = modifier
            .then(if (maxWidth != Dp.Unspecified) Modifier.widthIn(max = maxWidth) else Modifier)
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // High Priority → error (red)
        if (data.isHighPriority) {
            StatusPill(
                text = stringResource(R.string.kpi_high_priority),
                icon = Icons.Outlined.PriorityHigh,
                tint = status.error,
                fill = status.errorSubtle,
            )
        }
        // Hazardous → warning (amber)
        if (data.isHazardous) {
            StatusPill(
                text = stringResource(R.string.kpi_hazardous),
                icon = Icons.Outlined.WarningAmber,
                tint = status.warning,
                fill = status.warningSubtle,
            )
        }
        // Controlled/DEA → secondary (theme)
        if (data.isControlled) {
            val scheduleText = data.scheduleCode?.takeIf { it.isNotEmpty() } ?: stringResource(R.string.kpi_cont_drugs)
            StatusPill(
                text = scheduleText,
                icon = Icons.Outlined.Shield,
                tint = MaterialTheme.colorScheme.secondary,
                fill = MaterialTheme.colorScheme.secondary.copy(alpha = 0.08f),
            )
        }
    }
}

@Composable
fun DrugCountRow(
    data: DrugCountRowData,
    onClick: () -> Unit,
    multiSelectMode: Boolean = false,
    isSelected: Boolean = false,
    onSelectChange: () -> Unit = {}
) {
    val dimens = AppTheme.dimens
    val isActive = multiSelectMode && isSelected
    val selectionColor = MaterialTheme.colorScheme.secondary
    val isTablet = UserInterfaceUtils.isTablet()

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .cardSelectionShadow(isActive = isActive, selectionColor = selectionColor)
            .background(
                color = AppTheme.extendedColors.secondaryBackground,
                shape = RoundedCornerShape(dimens.extraSmall)
            )
            .clickable { if (multiSelectMode) onSelectChange() else onClick() }
            .padding(end = responsiveDp(8.dp))
    ) {
        Card(
            shape = RoundedCornerShape(dimens.extraSmall),
            colors = CardDefaults.cardColors(containerColor = Color.Transparent),
            elevation = CardDefaults.cardElevation(0.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 12.dp, horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                val lineHeightResponsiveSp = responsiveSp(8.sp)
                DrugThumbnail(
                    data = data,
                    modifier = Modifier
                        .width(if (isTablet) 85.dp else 70.dp)
                        .height(if (isTablet) 65.dp else 50.dp),
                )

                Spacer(modifier = Modifier.width(12.dp))

                // patient name (optional) | drug name | Rx • drug code | pills
                Column(modifier = Modifier.weight(1f)) {
                    val patientName = formatPatientName(data, LocalRegion.current)
                    if (patientName.isNotEmpty()) {
                        // On mobile: icons inline with the patient name; on tablet: separate pill row below.
                        if (isTablet) {
                            Text(
                                text = patientName,
                                fontSize = responsiveSp(8.sp),
                                lineHeight = lineHeightResponsiveSp,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.primary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        } else {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Text(
                                    text = patientName,
                                    fontSize = responsiveSp(8.sp),
                                    lineHeight = lineHeightResponsiveSp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.primary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f, fill = false)
                                )
                                StatusIconRow(data = data)
                            }
                        }
                    }
                    // On mobile with no patient name: icons inline with drug name.
                    if (patientName.isEmpty() && !isTablet) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Text(
                                text = drugDisplayName(data.drugName),
                                fontSize = responsiveSp(8.sp),
                                lineHeight = lineHeightResponsiveSp,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.primary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false)
                            )
                            StatusIconRow(data = data)
                        }
                    } else {
                        Text(
                            text = drugDisplayName(data.drugName),
                            fontSize = responsiveSp(if (patientName.isEmpty()) 8.sp else 7.5.sp),
                            lineHeight = lineHeightResponsiveSp,
                            fontWeight = if (patientName.isEmpty()) FontWeight.SemiBold else FontWeight.Normal,
                            color = if (patientName.isEmpty()) MaterialTheme.colorScheme.primary
                                   else AppTheme.extendedColors.textColor,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    val idLine = data.identifierLine()
                    if (idLine.isNotEmpty()) {
                        Text(
                            text = idLine,
                            fontSize = responsiveSp(7.5.sp),
                            lineHeight = lineHeightResponsiveSp,
                            fontWeight = FontWeight.Medium,
                            color = AppTheme.extendedColors.textColor,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    if (data.date.isNotEmpty()) {
                        Text(
                            text = data.date,
                            fontSize = responsiveSp(7.5.sp),
                            lineHeight = lineHeightResponsiveSp,
                            fontWeight = FontWeight.Medium,
                            color = AppTheme.extendedColors.textColor,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                }
                val pillMaxWidth = if (isTablet) 280.dp else 140.dp

                if (isTablet) {
                    StatusPillRow(
                        data = data,
                        maxWidth = pillMaxWidth
                    )
                }

                Spacer(modifier = Modifier.width(12.dp))
                // count
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = "${data.targetCount}",
                        fontSize = responsiveSp(12.sp),
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.secondary
                    )
                }
            }
        }
    }
}

// Region-aware name formatter: "Family, Given" for US, "Given Family" for CA.
// Returns empty string when both parts are absent — caller collapses the line.
internal fun formatPatientName(data: DrugCountRowData, region: Region): String {
    val family = data.patientFamilyName?.trim()?.takeIf { it.isNotEmpty() }
    val given = data.patientGivenName?.trim()?.takeIf { it.isNotEmpty() }
    return when {
        family == null && given == null -> ""
        family != null && given != null -> if (region == Region.CA) "$given $family" else "$family, $given"
        family != null -> family
        else -> given!!
    }
}

// Drug picture tile shared by DrugCountRow and the dashboard "UP NEXT" card.
// The caller sets the size; backgroundColor fills the tile behind the picture.
@Composable
fun DrugThumbnail(
    data: DrugCountRowData,
    modifier: Modifier = Modifier,
    backgroundColor: Color = AppTheme.extendedColors.primaryBackground,
) {
    // Left tile priority:
    // 1. Drug image (API webp downloaded locally) — highest priority
    // 2. Dosage-form icon + strength badge
    // 3. Captured barcode image
    // 4. Generic prescription icon
    val hasDrugImage = !data.drugImagePath.isNullOrBlank() &&
            File(data.drugImagePath).let { it.exists() && it.length() > 0 }
    val hasFormInfo = !data.dosageForm.isNullOrBlank() || !data.strength.isNullOrBlank()
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(8.dp))
            .background(backgroundColor),
        contentAlignment = Alignment.Center
    ) {
        val hasImage = !data.barcodeImage.isNullOrEmpty()
        when {
            hasDrugImage -> {
                Image(
                    painter = rememberAsyncImagePainter(
                        ImageRequest.Builder(LocalContext.current)
                            .data(File(data.drugImagePath))
                            .size(240, 222)
                            .placeholder(R.drawable.prescription_icon)
                            .error(R.drawable.prescription_icon)
                            .build()
                    ),
                    contentDescription = drugDisplayName(data.drugName),
                    contentScale = ContentScale.FillBounds,
                    modifier = Modifier
                        .fillMaxSize()
                        .clip(RoundedCornerShape(8.dp))
                )
            }

            hasFormInfo -> {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 4.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Icon(
                        painter = painterResource(dosageFormIcon(data.dosageForm)),
                        contentDescription = data.dosageForm,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(responsiveDp(20.dp))
                    )
                    if (!data.strength.isNullOrBlank()) {
                        Spacer(modifier = Modifier.height(1.dp))
                        Text(
                            text = data.strength,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.primary,
                            textAlign = TextAlign.Center,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            hasImage -> {
                Image(
                    painter = rememberAsyncImagePainter(
                        ImageRequest.Builder(LocalContext.current)
                            .data(File(data.barcodeImage ?: ""))
                            .size(240, 192) // 3x the largest (80dp-wide tablet) tile; Coil downsamples on decode
                            .placeholder(R.drawable.prescription_icon)
                            .error(R.drawable.prescription_icon)
                            .build()
                    ),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .fillMaxSize()
                        .clip(RoundedCornerShape(8.dp))
                )
            }

            else -> {
                Icon(
                    painter = painterResource(R.drawable.prescription_icon),
                    contentDescription = null,
                    tint = AppTheme.extendedColors.textColor.copy(alpha = 0.8f),
                    modifier = Modifier.size(36.dp)
                )
            }
        }
    }
}
