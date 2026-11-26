package com.dispensesure.retail.feature.history.presentation


import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.displayCutoutPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.navigation.NavController
import com.dispensesure.retail.R
import com.dispensesure.retail.core.region.LocalRegion
import com.dispensesure.retail.core.scanning.domain.model.DispenseBottleJson
import com.dispensesure.retail.core.utils.common.FullScreenImageDialog
import com.dispensesure.retail.core.utils.common.UserInterfaceUtils.CommonDialog
import com.dispensesure.retail.core.utils.common.UserInterfaceUtils.toDateString
import com.dispensesure.retail.core.utils.common.UserInterfaceUtils.toTimeString
import com.dispensesure.retail.core.utils.common.drugDisplayName
import com.dispensesure.retail.core.utils.compose.HeadlineBar
import com.dispensesure.retail.feature.history.presentation.compose.DrugInfoSection
import com.dispensesure.retail.feature.history.presentation.viewmodel.HistoryDetailsViewModel
import com.dispensesure.retail.ui.theme.AppTheme


@Composable
fun HistoryDetailScreen(
    navController: NavController,
    viewModel: HistoryDetailsViewModel = hiltViewModel()
) {
    val uiState by viewModel.uiState.collectAsState()
    var showDeleteConfirmDialog by remember { mutableStateOf(false) }
    var previewImagePath by remember { mutableStateOf<String?>(null) }
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(AppTheme.extendedColors.secondaryBackground)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .systemBarsPadding()
                .displayCutoutPadding(),
        ) {
            if (previewImagePath == null) {
            HeadlineBar(
                navController = navController,
                title = uiState.txnInfo?.let { txn -> drugDisplayName(txn.drugName) }.orEmpty(),
                searchQuery = "",
                showSearch = false,
                isMultiSelectMode = false,
                isAllSelected = false,
                hasSelection = false,
                showDelete = true,
                onSearchClick = {},
                onSearchChange = {},
                onDeleteClick = { showDeleteConfirmDialog = true },
                onCancelClick = {},
                onConfirmDelete = {},
                onSelectAll = {},
                showSearchIcon = false,
                showPdfIcon = false,
            )
            } // if previewImagePath == null
            val bottleList = DispenseBottleJson.decode(uiState.txnInfo?.bottlesJson)
            DrugInfoSection(
                ndc = uiState.txnInfo?.ndc ?: "",
                drugName = uiState.txnInfo?.let { txn -> drugDisplayName(txn.drugName) }.orEmpty(),
                // Lot/expiry are no longer stored on dispense transactions (moved to the
                // normalized stock tables); dispense never populated them, so these stay blank.
                expiry = "",
                lotNo = "",
                serialNo = "",
                date = uiState.txnInfo?.createdAt?.toDateString(LocalRegion.current.numericDatePattern) ?: "",
                time = uiState.txnInfo?.createdAt?.toTimeString() ?: "",
                note = uiState.txnInfo?.note ?: "",
                barcodeImage = bottleList.firstOrNull()?.barcodeImagePath,
                targetCount = uiState.txnInfo?.targetCount,
                shortFillReason = uiState.txnInfo?.shortFillReason,
                reasonCasesJson = uiState.txnInfo?.reasonCasesJson,
                dispensedCount = uiState.txnInfo?.dispensedCount,
                transactionDetails = uiState.txnInfo?.counts ?: emptyList(),
                drugType = uiState.txnInfo?.drugType,
                isSubstitute = uiState.txnInfo?.isSubstitute ?: false,
                requestedDrugName = uiState.txnInfo?.let { txn -> drugDisplayName(txn.requestedDrugName) }
                    .orEmpty(),
                requestedNdc = uiState.txnInfo?.requestedNdc ?: "",
                bottleList = bottleList,
                onImagePreview = { previewImagePath = it }
            )

            if (showDeleteConfirmDialog) {
                CommonDialog(
                    message = stringResource(R.string.delete_item_text),
                    title = stringResource(R.string.confirm_delete_title),
                    confirmText = stringResource(R.string.delete),
                    cancelText = stringResource(R.string.cancel),
                    onConfirm = {
                        viewModel.deleteTransaction()
                        showDeleteConfirmDialog = false
                        navController.popBackStack()
                    },
                    onCancel = { showDeleteConfirmDialog = false }
                )
            }
        }

        previewImagePath?.let { imagePath ->
            FullScreenImageDialog(
                imagePath = imagePath,
                onDismiss = { previewImagePath = null }
            )
        }

    }
}


