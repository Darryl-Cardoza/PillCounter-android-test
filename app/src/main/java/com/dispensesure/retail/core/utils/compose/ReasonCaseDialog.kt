package com.dispensesure.retail.core.utils.compose

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.DialogProperties
import com.dispensesure.retail.R
import com.dispensesure.retail.core.models.ReasonCaseSelection
import com.dispensesure.retail.core.utils.common.UserInterfaceUtils.ActionButtonPrimary
import com.dispensesure.retail.core.utils.common.UserInterfaceUtils.HollowButton
import com.dispensesure.retail.ui.theme.AppTheme

/**
 * Back-count reason popup: a checkbox per reason, a `- n +` stepper on ticked rows, and OK only
 * once the quantities add up to the gap. Not dismissible by tapping outside.
 * With no gap it is open: any ticked reason, or the All OK row, lets OK through.
 */
@Composable
fun ReasonCaseDialog(
    title: String,
    message: String,
    selection: ReasonCaseSelection,
    onToggle: (String) -> Unit,
    onQuantity: (String, Int) -> Unit,
    onCancel: () -> Unit,
    onConfirm: () -> Unit,
    onAllOk: () -> Unit = {},
) {
    AlertDialog(
        onDismissRequest = onCancel,
        properties = DialogProperties(dismissOnClickOutside = false),
        modifier = Modifier.widthIn(max = 400.dp),
        shape = RoundedCornerShape(12.dp),
        containerColor = AppTheme.extendedColors.primaryBackground,
        text = { ReasonCaseBody(title, message, selection, onToggle, onQuantity, onAllOk, Modifier.fillMaxWidth()) },
        confirmButton = { ReasonCaseButtons(selection.canProceed, onCancel, onConfirm) },
    )
}

/** [ReasonCaseDialog]'s card, hosted directly in the tour's dialog window. */
@Composable
fun ReasonCaseDialogContent(
    title: String,
    message: String,
    selection: ReasonCaseSelection,
    onToggle: (String) -> Unit,
    onQuantity: (String, Int) -> Unit,
    onCancel: () -> Unit,
    onConfirm: () -> Unit,
    modifier: Modifier = Modifier,
    buttonsModifier: Modifier = Modifier,
    onAllOk: () -> Unit = {},
) {
    Surface(
        modifier = modifier.widthIn(max = 400.dp),
        shape = RoundedCornerShape(12.dp),
        color = AppTheme.extendedColors.primaryBackground,
        tonalElevation = 6.dp,
    ) {
        Column(modifier = Modifier.padding(24.dp)) {
            ReasonCaseBody(title, message, selection, onToggle, onQuantity, onAllOk, Modifier.fillMaxWidth())
            Spacer(modifier = Modifier.height(24.dp))
            ReasonCaseButtons(selection.canProceed, onCancel, onConfirm, buttonsModifier)
        }
    }
}

@Composable
private fun ReasonCaseBody(
    title: String,
    message: String,
    selection: ReasonCaseSelection,
    onToggle: (String) -> Unit,
    onQuantity: (String, Int) -> Unit,
    onAllOk: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val textColor = AppTheme.extendedColors.textColor
    Column(modifier = modifier.verticalScroll(rememberScrollState())) {
        Text(text = title, fontSize = 18.sp, fontWeight = FontWeight.Bold, color = textColor)
        Spacer(modifier = Modifier.height(8.dp))
        Text(text = message, fontSize = 14.sp, color = textColor)
        Spacer(modifier = Modifier.height(8.dp))
        selection.options.forEach { option ->
            val isTicked = selection.isSelected(option.code)
            Column(modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth().clickable { onToggle(option.code) },
                ) {
                    Checkbox(
                        checked = isTicked,
                        onCheckedChange = { onToggle(option.code) },
                        colors = CheckboxDefaults.colors(checkedColor = MaterialTheme.colorScheme.primary),
                    )
                    Text(
                        text = stringResource(option.labelRes),
                        fontSize = 16.sp,
                        color = textColor,
                        modifier = Modifier.weight(1f),
                    )
                    if (isTicked) {
                        QuantityStepper(
                            quantity = selection.quantity(option.code),
                            max = selection.maxQuantity(option.code),
                            onChange = { onQuantity(option.code, it) },
                        )
                    }
                }
                if (option.requiresEvidence) {
                    Text(
                        text = stringResource(R.string.reason_photo_required),
                        fontSize = 12.sp,
                        color = textColor.copy(alpha = 0.6f),
                        modifier = Modifier.padding(start = 48.dp),
                    )
                }
            }
        }
        if (selection.hasAllOk) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp).clickable { onAllOk() },
            ) {
                Checkbox(
                    checked = selection.allOkSelected,
                    onCheckedChange = { onAllOk() },
                    colors = CheckboxDefaults.colors(checkedColor = MaterialTheme.colorScheme.primary),
                )
                Text(text = stringResource(R.string.reason_all_ok), fontSize = 16.sp, color = textColor)
            }
        }
        if (selection.entries.isNotEmpty() && selection.gap != null) {
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = stringResource(R.string.reason_total_format, selection.total, selection.gap),
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                color = textColor,
            )
        }
    }
}

@Composable
private fun QuantityStepper(quantity: Int, max: Int, onChange: (Int) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        val lessDescription = stringResource(R.string.reason_quantity_decrease)
        val moreDescription = stringResource(R.string.reason_quantity_increase)
        TextButton(
            onClick = { onChange(quantity - 1) },
            enabled = quantity > 1,
            modifier = Modifier.semantics { contentDescription = lessDescription },
        ) { Text("−", fontSize = 20.sp) }
        Text(
            text = quantity.toString(),
            fontSize = 16.sp,
            fontWeight = FontWeight.Bold,
            color = AppTheme.extendedColors.textColor,
        )
        TextButton(
            onClick = { onChange(quantity + 1) },
            enabled = quantity < max,
            modifier = Modifier.semantics { contentDescription = moreDescription },
        ) { Text("+", fontSize = 20.sp) }
    }
}

@Composable
private fun ReasonCaseButtons(
    canProceed: Boolean,
    onCancel: () -> Unit,
    onConfirm: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val dimens = AppTheme.dimens
    Row(horizontalArrangement = Arrangement.Center, modifier = modifier.fillMaxWidth()) {
        HollowButton(
            text = stringResource(R.string.cancel).uppercase(),
            onClick = onCancel,
            color = MaterialTheme.colorScheme.primary,
            fixedWidth = false,
            modifier = Modifier.width(dimens.dialogButtonWidth),
        )
        Spacer(modifier = Modifier.width(16.dp))
        ActionButtonPrimary(
            text = stringResource(R.string.ok).uppercase(),
            onClick = onConfirm,
            enabled = canProceed,
            fixedWidth = false,
            modifier = Modifier.width(dimens.dialogButtonWidth),
        )
    }
}
