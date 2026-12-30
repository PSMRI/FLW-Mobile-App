package org.piramalswasthya.sakhi.ui.home_activity.all_household

import android.app.DatePickerDialog
import android.content.Context
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import org.piramalswasthya.sakhi.R
import org.piramalswasthya.sakhi.model.HouseholdMembers
import java.util.Calendar

/** FLW-1250: tells the ASHA why a member cannot be added to the household. */
fun showAddMemberBlockedDialog(
    context: Context,
    block: HouseholdMembers.AddMemberBlock,
    onDismiss: () -> Unit = {}
) {
    MaterialAlertDialogBuilder(context)
        .setTitle(R.string.cannot_add_member)
        .setMessage(
            when (block) {
                HouseholdMembers.AddMemberBlock.HOUSEHOLD_FULL -> R.string.hh_full_add_member_msg
                HouseholdMembers.AddMemberBlock.MIGRANT_OUT -> R.string.hh_migrant_out_add_member_msg
            }
        )
        .setPositiveButton(R.string.ok) { d, _ -> d.dismiss() }
        .setOnDismissListener { onDismiss() }
        .show()
}

/**
 * FLW-1250: "Date of moving out" picker shown when a household is switched to Migrant Out.
 * Defaults to today; cannot be in the future or before the household was registered.
 */
fun showMovingOutDateDialog(
    context: Context,
    registrationDate: Long?,
    onSubmit: (Long) -> Unit
) {
    val now = Calendar.getInstance()
    val dialog = DatePickerDialog(
        context,
        null,
        now.get(Calendar.YEAR),
        now.get(Calendar.MONTH),
        now.get(Calendar.DAY_OF_MONTH)
    )
    dialog.setTitle(R.string.date_of_moving_out)
    dialog.datePicker.maxDate = now.timeInMillis
    registrationDate?.takeIf { it in 1..now.timeInMillis }?.let { dialog.datePicker.minDate = it }
    dialog.setButton(DatePickerDialog.BUTTON_NEGATIVE, context.getString(R.string.cancel)) { d, _ ->
        d.dismiss()
    }
    dialog.setButton(DatePickerDialog.BUTTON_POSITIVE, context.getString(R.string.btn_submit)) { _, _ ->
        val picker = dialog.datePicker
        val picked = Calendar.getInstance().apply {
            set(picker.year, picker.month, picker.dayOfMonth, 0, 0, 0)
            set(Calendar.MILLISECOND, 0)
        }
        onSubmit(picked.timeInMillis)
    }
    dialog.show()
}
