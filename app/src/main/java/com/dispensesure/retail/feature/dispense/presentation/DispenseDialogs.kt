package com.dispensesure.retail.feature.dispense.presentation

import android.util.Log
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import com.dispensesure.retail.R
import com.dispensesure.retail.core.models.BackCountDiscrepancy
import com.dispensesure.retail.core.models.DispenseShortFillReason
import com.dispensesure.retail.core.models.ReasonCaseSelection
import com.dispensesure.retail.core.models.labelRes
import com.dispensesure.retail.core.models.shortfallOptions
import com.dispensesure.retail.core.region.regionStringResource
import com.dispensesure.retail.core.scanning.logic.TrayColor
import com.dispensesure.retail.core.scanning.presentation.compose.AddNoteDialog
import com.dispensesure.retail.core.tourguide.FtueController
import com.dispensesure.retail.core.tourguide.TourDialogHost
import com.dispensesure.retail.core.tourguide.tourTarget
import com.dispensesure.retail.core.utils.common.UserInterfaceUtils.CommonDialog
import com.dispensesure.retail.core.utils.common.UserInterfaceUtils.CommonSingleSelectDialog
import com.dispensesure.retail.feature.dispense.domain.model.DispenseCountAction
import com.dispensesure.retail.feature.dispense.domain.model.DispenseCountUiState
import com.dispensesure.retail.feature.dispense.domain.model.DispenseFlowAction
import com.dispensesure.retail.feature.dispense.domain.model.DispenseFlowUiState
import com.dispensesure.retail.feature.dispense.presentation.compose.ReasonCaseDialog
import com.dispensesure.retail.feature.dispense.presentation.compose.ReasonCaseDialogContent
import com.dispensesure.retail.feature.dispense.presentation.compose.TargetPillsCountDialog
import com.dispensesure.retail.feature.expiry.presentation.compose.ExpiryWarningDialog

/** The count view model's dialogs. [onTargetCountCancelled] leaves the count after the target dialog's Cancel. */
@Composable
fun DispenseCountDialogs(
    countState: DispenseCountUiState,
    onCountAction: (DispenseCountAction) -> Unit,
    onTargetCountCancelled: () -> Unit,
) {
    if (countState.showTargetCountDialog) {
        TargetPillsCountDialog(
            onDismiss = {
                onCountAction(DispenseCountAction.TargetCountDismissed)
                onTargetCountCancelled()
            },
            onOkay = { count ->
                onCountAction(DispenseCountAction.TargetCountEntered(count))
            }
        )
    }

    if (countState.showNotesDialog) {
        AddNoteDialog(
            onDismiss = { onCountAction(DispenseCountAction.NoteDismissed) },
            onSkip = { onCountAction(DispenseCountAction.NoteSkipped) },
            onSave = { note -> onCountAction(DispenseCountAction.NoteSaved(note)) },
        )
    }

    // Hidden while the evidence photo is taken; the selection stays for the save.
    countState.reasonSelection?.takeIf { !countState.isCapturingEvidence }?.let { selection ->
        val isSurplus = countState.reasonDiscrepancy is BackCountDiscrepancy.Surplus
        ReasonCaseDialog(
            title = stringResource(if (isSurplus) R.string.reason_title_surplus else R.string.reason_title_shortfall),
            message = stringResource(R.string.reason_select_format, selection.gap),
            selection = selection,
            onToggle = { code -> onCountAction(DispenseCountAction.ReasonToggled(code)) },
            onQuantity = { code, quantity -> onCountAction(DispenseCountAction.ReasonQuantityChanged(code, quantity)) },
            onCancel = { onCountAction(DispenseCountAction.ReasonDialogCancelled) },
            onConfirm = { onCountAction(DispenseCountAction.ReasonDialogConfirmed) },
        )
    }

    // Tour: a real popup with a demo gap of 3, drawn in the tour's own window; Next closes it.
    if (countState.showTourReasonDialog && FtueController.state.isActive) {
        var demoSelection by remember { mutableStateOf(ReasonCaseSelection(shortfallOptions(), 3)) }
        TourDialogHost(state = FtueController.state, onNext = { onCountAction(DispenseCountAction.TourReasonNext) }) {
            ReasonCaseDialogContent(
                title = stringResource(R.string.reason_title_shortfall),
                message = stringResource(R.string.reason_select_format, demoSelection.gap),
                selection = demoSelection,
                onToggle = { code -> demoSelection = demoSelection.toggle(code) },
                onQuantity = { code, quantity -> demoSelection = demoSelection.setQuantity(code, quantity) },
                onCancel = {},
                onConfirm = {},
                buttonsModifier = Modifier.tourTarget(FtueController.state, "reason_dialog_actions"),
            )
        }
    }

    if (countState.showShortFillDialog) {
        CommonSingleSelectDialog(
            title = stringResource(R.string.short_fill_title),
            options = DispenseShortFillReason.entries.map { reason -> stringResource(reason.labelRes()) },
            onCancel = { onCountAction(DispenseCountAction.ShortFillDismissed) },
            onOk = { index ->
                onCountAction(DispenseCountAction.ShortFillConfirmed(DispenseShortFillReason.entries[index]))
            },
        )
    }

    countState.expiryWarning?.let { warning ->
        ExpiryWarningDialog(
            warning = warning,
            onReject = { onCountAction(DispenseCountAction.ExpiryRejected) },
            onProceed = { onCountAction(DispenseCountAction.ExpiryProceeded) },
        )
    }

    if (countState.showAddBottleDialog) {
        CommonDialog(
            message = stringResource(R.string.add_new_bottle_confirm_message),
            title = stringResource(R.string.new_bottle_detected),
            confirmText = stringResource(R.string.ok),
            cancelText = stringResource(R.string.cancel),
            onConfirm = { onCountAction(DispenseCountAction.AddBottleConfirmed) },
            onCancel = { onCountAction(DispenseCountAction.AddBottleDismissed) },
        )
    }

    if (countState.showReplaceBottleDialog) {
        CommonDialog(
            message = stringResource(R.string.replace_bottle_confirm_message),
            title = stringResource(R.string.replace_bottle_detected),
            confirmText = stringResource(R.string.ok),
            cancelText = stringResource(R.string.cancel),
            onConfirm = { onCountAction(DispenseCountAction.ReplaceBottleConfirmed) },
            onCancel = { onCountAction(DispenseCountAction.ReplaceBottleDismissed) },
        )
    }

    if (countState.showSkipStepDialog) {
        CommonDialog(
            message = stringResource(R.string.skip_step_message),
            title = stringResource(R.string.skip_step_title),
            confirmText = stringResource(R.string.skip),
            cancelText = "",
            onConfirm = { onCountAction(DispenseCountAction.SkipBackCountTapped) },
            onCancel = {},
            isSingleButton = true
        )
    }
}

/**
 * ── Tray color classification popup ─────────────────────────────────────
 * Shown when a tray color is detected during a hazardous transaction and has
 * not been previously classified as hazardous or non-hazardous.
 */
@Composable
fun TrayClassificationDialog(
    pendingColor: TrayColor,
    isHazardousTxn: Boolean,
    onCountAction: (DispenseCountAction) -> Unit,
) {
    LaunchedEffect(pendingColor) {
        Log.i(HAZARDOUS_TAG, "Tray classification popup shown | color=${pendingColor.label} | isHazardousTxn=$isHazardousTxn")
    }
    CommonDialog(
        title = stringResource(R.string.tray_classification_title),
        message = regionStringResource(R.string.tray_classification_message, pendingColor.label),
        confirmText = stringResource(R.string.yes),
        cancelText = stringResource(R.string.no),
        onConfirm = {
            Log.i(HAZARDOUS_TAG, "Tray classification: user confirmed ${pendingColor.label} as HAZARDOUS → saving")
            onCountAction(DispenseCountAction.TrayClassified(pendingColor, isHazardous = true))
        },
        onCancel = {
            Log.i(HAZARDOUS_TAG, "Tray classification: user rejected ${pendingColor.label} as hazardous → saving false")
            onCountAction(DispenseCountAction.TrayClassified(pendingColor, isHazardous = false))
        },
    )
}

/** The flow view model's dialogs: the on-hold block, the container expiry warning and the substitute confirmation. */
@Composable
fun DispenseFlowDialogs(
    flowState: DispenseFlowUiState,
    onFlowAction: (DispenseFlowAction) -> Unit,
) {
    // RX transaction is ON_HOLD: block the user with an informational dialog.
    if (flowState.showOnHoldDialog) {
        CommonDialog(
            title = stringResource(R.string.rx_on_hold_title),
            message = stringResource(R.string.rx_on_hold_message),
            confirmText = stringResource(R.string.ok),
            cancelText = "",
            onConfirm = { onFlowAction(DispenseFlowAction.OnHoldDismissed) },
            onCancel = {},
            isSingleButton = true,
        )
    }

    flowState.expiryWarning?.let { warning ->
        ExpiryWarningDialog(
            warning = warning,
            onReject = { onFlowAction(DispenseFlowAction.ExpiryRejected) },
            onProceed = { onFlowAction(DispenseFlowAction.ExpiryProceeded) },
        )
    }

    // Substitute drug confirmation: surfaces when the scanned NDC is reported
    // by the server as a generic equivalent of the HL7-expected NDC.
    if (flowState.showNdcEquivalenceDialog) {
        CommonDialog(
            title = stringResource(R.string.scan_container_qr_code),
            message = stringResource(R.string.scanned_item_is_a_generic_equivalent_to_the_specific_drug),
            confirmText = stringResource(R.string.substitute),
            cancelText = stringResource(R.string.cancel),
            onConfirm = { onFlowAction(DispenseFlowAction.SubstituteConfirmed) },
            onCancel = { onFlowAction(DispenseFlowAction.SubstituteDismissed) },
        )
    }
}

/** Reset confirmation for the count. */
@Composable
fun ResetCountDialog(onConfirm: () -> Unit, onCancel: () -> Unit) {
    CommonDialog(
        title = stringResource(R.string.reset_count_title),
        message = stringResource(R.string.reset_count_message),
        confirmText = stringResource(R.string.reset),
        cancelText = stringResource(R.string.cancel),
        onCancel = onCancel,
        onConfirm = onConfirm,
    )
}
