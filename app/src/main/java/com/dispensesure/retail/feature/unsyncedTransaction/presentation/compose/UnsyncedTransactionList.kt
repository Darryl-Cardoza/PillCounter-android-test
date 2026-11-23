package com.dispensesure.retail.feature.unsyncedTransaction.presentation.compose

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.Button
import androidx.compose.material.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dispensesure.retail.R
import com.dispensesure.retail.core.region.LocalRegion
import com.dispensesure.retail.core.scanning.domain.model.DispenseBottleJson
import com.dispensesure.retail.core.utils.common.UserInterfaceUtils.toFormattedDate
import com.dispensesure.retail.core.utils.compose.DrugCountRow
import com.dispensesure.retail.core.utils.compose.DrugCountRowData
import com.dispensesure.retail.feature.unsyncedTransaction.domain.model.CountItem
import com.dispensesure.retail.feature.history.domain.model.BatchSummary
import com.dispensesure.retail.feature.history.presentation.compose.BatchHistoryRow
import com.dispensesure.retail.ui.theme.AppTheme

private const val LOAD_MORE_THRESHOLD = 3

@Composable
fun UnsyncedTransactionList(
    dispenseList: List<CountItem>,
    batchList: List<BatchSummary>,
    dispenseTotal: Int = dispenseList.size,
    batchTotal: Int = batchList.size,
    onLoadMoreDispenses: () -> Unit = {},
    onLoadMoreBatches: () -> Unit = {},
    onButtonClick: () -> Unit = {}
) {
    val dimens = AppTheme.dimens
    val isEmpty = dispenseList.isEmpty() && batchList.isEmpty()
    val listState = rememberLazyListState()

    // Near the end of a section, ask for its next page. The ViewModel ignores it if nothing more exists.
    LaunchedEffect(listState, dispenseList.size, batchList.size) {
        snapshotFlow { listState.layoutInfo.visibleItemsInfo.lastOrNull()?.key as? String }
            .collect { key ->
                when {
                    key == null -> Unit
                    key.startsWith("dispense_") &&
                        dispenseList.indexOfFirst { "dispense_${it.id}" == key } >= dispenseList.size - LOAD_MORE_THRESHOLD ->
                        onLoadMoreDispenses()
                    key.startsWith("batch_") &&
                        batchList.indexOfFirst { "batch_${it.batchId}" == key } >= batchList.size - LOAD_MORE_THRESHOLD ->
                        onLoadMoreBatches()
                }
            }
    }

    if (isEmpty) {
        Box(
            modifier = Modifier.fillMaxSize(),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = stringResource(R.string.no_unsynced_transactions),
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
                color = AppTheme.extendedColors.textColor
            )
        }
    } else {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(start = dimens.small, end = dimens.small, bottom = dimens.extraSmall)
        ) {
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .weight(1f)
                    .padding(start = 10.dp, end = 10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(bottom = 16.dp)
            ) {
                if (dispenseList.isNotEmpty()) {
                    item {
                        SectionHeader(
                            text = stringResource(R.string.dispense),
                            count = maxOf(dispenseTotal, dispenseList.size)
                        )
                    }
                    items(dispenseList, key = { "dispense_${it.id}" }) { item ->
                        DrugCountRow(
                            data = DrugCountRowData(
                                barcodeImage = DispenseBottleJson.decode(item.bottlesJson).firstOrNull()?.barcodeImagePath,
                                ndc = item.ndc,
                                drugType = item.drugType,
                                drugName = item.name,
                                date = item.date,
                                bucketId = item.bucketId,
                                targetCount = item.target,
                                strength = item.strength,
                                dosageForm = item.dosageForm,
                                drugImagePath = item.drugImagePath,
                                rxNo = item.rxNo,
                                refillNo = item.refillNo
                            ),
                            onClick = {}
                        )
                    }
                }

                if (batchList.isNotEmpty()) {
                    item {
                        SectionHeader(
                            text = stringResource(R.string.stock),
                            count = maxOf(batchTotal, batchList.size),
                            topPadding = if (dispenseList.isNotEmpty()) 8.dp else 0.dp
                        )
                    }
                    items(batchList, key = { "batch_${it.batchId}" }) { batch ->
                        BatchHistoryRow(
                            title = batch.batchId.toString(),
                            dateTime = batch.updatedAt.toFormattedDate(LocalRegion.current),
                            bucketId = batch.bucketId,
                            count = batch.uniqueNdcCount.toString(),
                            isPrescription = batch.requestIdFromPMS != null,
                            onBatchClick = {}
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            Box(
                modifier = Modifier.fillMaxWidth(),
                contentAlignment = Alignment.Center
            ) {
                Button(
                    onClick = onButtonClick,
                    shape = RoundedCornerShape(dimens.buttonCornerRadius),
                    colors = ButtonDefaults.buttonColors(
                        backgroundColor = MaterialTheme.colorScheme.primary,
                        contentColor = AppTheme.extendedColors.textColor
                    ),
                    modifier = Modifier
                        .height(dimens.buttonHeight)
                        .padding(horizontal = 16.dp)
                ) {
                    Text(
                        text = stringResource(R.string.sync_all),
                        fontSize = 14.sp,
                        color = Color.White
                    )
                }
            }

            Spacer(modifier = Modifier.height(12.dp))
        }
    }
}

@Composable
private fun SectionHeader(
    text: String,
    count: Int,
    topPadding: Dp = 0.dp
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.padding(top = topPadding, bottom = 4.dp, start = 10.dp)
    ) {
        Text(
            text = text,
            fontSize = 14.sp,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.secondary
        )
        Spacer(modifier = Modifier.size(6.dp))
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(22.dp)
                .background(color = MaterialTheme.colorScheme.secondary, shape = CircleShape)
        ) {
            Text(
                text = count.toString(),
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
                color = Color.White,
                lineHeight = 10.sp
            )
        }
    }
}
