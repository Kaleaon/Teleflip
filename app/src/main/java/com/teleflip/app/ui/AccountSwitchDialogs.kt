package com.teleflip.app.ui

import androidx.appcompat.app.AppCompatActivity
import com.teleflip.app.model.AccountListLabels
import com.teleflip.app.model.AccountSlotPolicy
import com.teleflip.app.storage.AccountSlots
import com.teleflip.app.telegram.TelegramManager

/**
 * Settings account list (parity B12 slice 2): up to three accounts,
 * one TDLib client at a time. Rows are D-pad + number-key selectable
 * through [OptionsMenuDialog] like every other Settings list — the
 * active slot is checked, an occupied slot switches to it, and a
 * free slot starts the login flow on that slot. The switch itself
 * (set active slot, clear the old account's in-memory state, close
 * and restart TDLib on the new slot's database) lives in
 * [TelegramManager.switchAccountSlot]; [onSwitched] lets the host
 * leave Settings for the login/connecting screen, because the auth
 * collector deliberately does not navigate away from Settings.
 */
class AccountSwitchDialogs(
    private val activity: AppCompatActivity,
    private val telegramManager: TelegramManager,
    private val notify: (String, Boolean) -> Unit,
    private val onSwitched: () -> Unit,
) {
    fun showAccountsDialog() {
        val active = AccountSlots.activeSlot(activity)
        val occupied = AccountSlots.occupiedSlots(activity)
        val menuOptions =
            (AccountSlotPolicy.PRIMARY_SLOT..AccountSlotPolicy.MAX_ACCOUNTS).map { slot ->
                MenuOption(
                    slot,
                    AccountListLabels.rowLabel(
                        slot = slot,
                        activeSlot = active,
                        occupied = occupied,
                        savedLabel = AccountSlots.label(activity, slot),
                    ),
                ) {
                    telegramManager.switchAccountSlot(slot) { ok, msg ->
                        notify(msg, !ok)
                        if (ok) onSwitched()
                    }
                }
            }
        OptionsMenuDialog(activity, "👥 Accounts", menuOptions).show()
    }
}
