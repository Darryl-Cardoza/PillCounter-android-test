package com.dispensesure.retail.feature.dashboard.presentation.compose

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import com.dispensesure.retail.R
import com.dispensesure.retail.core.region.LocalRegion
import com.dispensesure.retail.core.utils.common.UserInterfaceUtils.responsiveDp
import com.dispensesure.retail.core.utils.common.UserInterfaceUtils.responsiveSp
import com.dispensesure.retail.core.utils.common.drugDisplayName
import com.dispensesure.retail.core.utils.common.UserInterfaceUtils
import com.dispensesure.retail.core.utils.compose.DrugThumbnail
import com.dispensesure.retail.core.utils.compose.StatusIconRow
import com.dispensesure.retail.core.utils.compose.StatusPillRow
import com.dispensesure.retail.core.utils.compose.formatPatientName
import com.dispensesure.retail.core.utils.compose.identifierLine
import com.dispensesure.retail.core.utils.compose.sideBorder
import com.dispensesure.retail.feature.dashboard.domain.model.QueueItem
import com.dispensesure.retail.ui.theme.AppTheme
import com.dispensesure.retail.ui.theme.PlayfairDisplay

// Playfair's default line box is tall; 0.8x the font size keeps the one-line name compact.
private const val UpNextNameLineHeightRatio = 0.8f

// Big first card of a dashboard queue: the dispense that should be counted next.
// Layout: patient name (Playfair, patient-led) → drug name → Rx • drug code → pills + UP NEXT → date + count.
@Composable
internal fun DispenseUpNextCard(
    item: QueueItem.Dispense,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    isPhiEnabled: Boolean = false,
) {
    val region = LocalRegion.current
    val rowData = item.toDrugCountRowData(region, isPhiEnabled)
    val detailSize = responsiveSp(DashboardBaseSizes.UpNextDetailText)
    val isTablet = UserInterfaceUtils.isTablet()
    Card(
        modifier = modifier
            .fillMaxWidth()
            .sideBorder(
                color = MaterialTheme.colorScheme.primary,
                width = 2.dp,
                cornerRadius = DashboardBaseSizes.UpNextCardCornerRadius,
            )
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(DashboardBaseSizes.UpNextCardCornerRadius),
        colors = CardDefaults.cardColors(containerColor = AppTheme.extendedColors.secondaryBackground),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
    ) {
        Box(modifier = Modifier.padding(responsiveDp(DashboardBaseSizes.UpNextCardPadding))) {
            val thumbnailWidth = responsiveDp(DashboardBaseSizes.UpNextThumbnailWidth)
            // matchParentSize sizes the thumbnail after the text so it spans the full text height.
            DrugThumbnail(
                data = rowData,
                modifier = Modifier
                    .matchParentSize()
                    .wrapContentWidth(Alignment.Start)
                    .width(thumbnailWidth),
            )
            Column(
                modifier = Modifier.padding(start = thumbnailWidth + responsiveDp(DashboardBaseSizes.IconToTextGap)),
            ) {
                // Header row: status pills on the left, "UP NEXT" anchored to the right.
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (isTablet) {
                        StatusPillRow(
                            data = rowData,
                            modifier = Modifier.weight(1f),
                        )
                    } else {
                        StatusIconRow(
                            data = rowData,
                            modifier = Modifier.weight(1f),
                        )
                    }
                    Text(
                        text = stringResource(R.string.up_next),
                        fontSize = responsiveSp(DashboardBaseSizes.UpNextLabelText),
                        fontWeight = FontWeight.SemiBold,
                        color = AppTheme.extendedColors.textColor,
                        maxLines = 1,
                    )
                }

                Spacer(modifier = Modifier.height(responsiveDp(DashboardBaseSizes.UpNextTextLineGap)))

                // Patient name — headline in Playfair serif (new: patient-led)
                val patientName = formatPatientName(rowData, region)
                val nameSize = responsiveSp(DashboardBaseSizes.UpNextDrugNameText, boostOnPhone = false)
                if (patientName.isNotEmpty()) {
                    Text(
                        text = patientName,
                        fontFamily = PlayfairDisplay,
                        fontSize = nameSize,
                        lineHeight = nameSize * UpNextNameLineHeightRatio,
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(modifier = Modifier.height(responsiveDp(DashboardBaseSizes.UpNextTextLineGap)))
                }

                // Drug name — headline when no patient, detail line otherwise
                Text(
                    text = drugDisplayName(rowData.drugName),
                    fontFamily = if (patientName.isEmpty()) PlayfairDisplay else null,
                    fontSize = if (patientName.isEmpty()) nameSize else detailSize,
                    lineHeight = if (patientName.isEmpty()) nameSize * UpNextNameLineHeightRatio else detailSize,
                    fontWeight = if (patientName.isEmpty()) FontWeight.Normal else FontWeight.Medium,
                    color = AppTheme.extendedColors.textColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )

                // Rx • drug code — both when present
                val idLine = rowData.identifierLine()
                if (idLine.isNotEmpty()) {
                    Spacer(modifier = Modifier.height(responsiveDp(DashboardBaseSizes.UpNextTextLineGap)))
                    Text(
                        text = idLine,
                        fontSize = detailSize,
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                Spacer(modifier = Modifier.height(responsiveDp(DashboardBaseSizes.SectionGap)))
                Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
                    UpNextDate(date = rowData.date, fontSize = detailSize, modifier = Modifier.weight(1f))
                    UpNextCount(count = rowData.targetCount)
                }
            }
        }
    }
}

@Composable
private fun UpNextDate(date: String, fontSize: TextUnit, modifier: Modifier = Modifier) {
    Text(
        text = date,
        fontSize = fontSize,
        color = AppTheme.extendedColors.textColor,
        maxLines = 1,
        modifier = modifier,
    )
}

@Composable
private fun UpNextCount(count: Int) {
    Text(
        text = count.toString(),
        fontSize = responsiveSp(DashboardBaseSizes.UpNextCountText),
        fontWeight = FontWeight.Medium,
        color = MaterialTheme.colorScheme.secondary,
        maxLines = 1,
    )
}
