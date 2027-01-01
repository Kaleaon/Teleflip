// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.ui

import androidx.appcompat.app.AppCompatActivity
import com.teleflip.app.R
import com.teleflip.app.model.UiText

/**
 * Keypad-friendly Night Mode settings dialog and 24-hour schedule pickers.
 *
 * Lives in its own file so [SettingsRenderFlow] stays within Detekt's
 * LargeClass and TooManyFunctions thresholds.
 */
internal fun showNightModeSettingsDialog(
    activity: AppCompatActivity,
    onApplied: () -> Unit,
    onCancel: () -> Unit,
): OptionsMenuDialog {
    val activeMode = NightModePolicy.byId(ThemeApplier.currentNightModeId(activity))
    val startHour = ThemeApplier.currentNightStartHour(activity)
    val endHour = ThemeApplier.currentNightEndHour(activity)
    val startLabel = NightModePolicy.formatHour(startHour)
    val endLabel = NightModePolicy.formatHour(endHour)

    val activeSummary =
        if (activeMode == NightModePolicy.AUTO) {
            activity.getString(R.string.ui_night_mode_scheduled_summary, startLabel, endLabel)
        } else {
            activeMode.displayName
        }

    val options =
        buildNightModeOptions(
            activity = activity,
            activeMode = activeMode,
            startHour = startHour,
            endHour = endHour,
            onApplied = onApplied,
            onCancel = onCancel,
        )

    val dialog =
        OptionsMenuDialog(
            context = activity,
            title = activity.getString(R.string.ui_night_mode_dialog_title),
            options = options,
            onCancel = onCancel,
        ).apply {
            subtitleBanner = activity.getString(R.string.ui_night_mode_active_banner, activeSummary)
            secondaryHint = activity.getString(R.string.ui_night_mode_dialog_hint)
            initialFocusIndex = NightModePolicy.MODES.indexOf(activeMode).coerceAtLeast(0)
        }
    dialog.show()
    return dialog
}

private fun buildNightModeOptions(
    activity: AppCompatActivity,
    activeMode: NightModePolicy.Mode,
    startHour: Int,
    endHour: Int,
    onApplied: () -> Unit,
    onCancel: () -> Unit,
): List<MenuOption> {
    val startLabel = NightModePolicy.formatHour(startHour)
    val endLabel = NightModePolicy.formatHour(endHour)

    fun modeOption(
        id: Int,
        mode: NightModePolicy.Mode,
    ): MenuOption {
        val prefix = if (activeMode == mode) "✓ " else ""
        val title =
            if (mode == NightModePolicy.AUTO) {
                UiText.resource(R.string.menu_night_mode_scheduled_option, prefix, startLabel, endLabel)
            } else {
                UiText.resource(R.string.menu_settings_render_flow_option_4, prefix, mode.displayName)
            }
        return MenuOption(id = id, title = title) {
            ThemeApplier.storeNightMode(activity, mode.id)
            onApplied()
        }
    }

    return listOf(
        modeOption(1, NightModePolicy.OFF),
        modeOption(2, NightModePolicy.ON),
        modeOption(3, NightModePolicy.SYSTEM),
        modeOption(4, NightModePolicy.AUTO),
        MenuOption(
            id = 5,
            title = UiText.resource(R.string.menu_night_mode_start_hour_option, startLabel),
            trailingLabel = "›",
        ) {
            showNightHourPickerDialog(
                activity = activity,
                isStartHour = true,
                startHour = startHour,
                endHour = endHour,
                onApplied = onApplied,
                onCancel = { showNightModeSettingsDialog(activity, onApplied, onCancel) },
            )
        },
        MenuOption(
            id = 6,
            title = UiText.resource(R.string.menu_night_mode_end_hour_option, endLabel),
            trailingLabel = "›",
        ) {
            showNightHourPickerDialog(
                activity = activity,
                isStartHour = false,
                startHour = startHour,
                endHour = endHour,
                onApplied = onApplied,
                onCancel = { showNightModeSettingsDialog(activity, onApplied, onCancel) },
            )
        },
    )
}

internal fun showNightHourPickerDialog(
    activity: AppCompatActivity,
    isStartHour: Boolean,
    startHour: Int,
    endHour: Int,
    onApplied: () -> Unit,
    onCancel: () -> Unit,
): OptionsMenuDialog {
    val currentHour = if (isStartHour) startHour else endHour
    val titleRes = if (isStartHour) R.string.ui_night_mode_start_hour_title else R.string.ui_night_mode_end_hour_title
    val options =
        (0..23).map { hour ->
            val check = if (hour == currentHour) "✓ " else ""
            val label = NightModePolicy.formatHour(hour)
            MenuOption(
                id = hour + 1,
                title = UiText.resource(R.string.menu_settings_render_flow_option_4, check, label),
            ) {
                val updatedStart = if (isStartHour) hour else startHour
                val updatedEnd = if (isStartHour) endHour else hour
                ThemeApplier.storeNightSchedule(activity, updatedStart, updatedEnd)
                ThemeApplier.storeNightMode(activity, NightModePolicy.AUTO.id)
                onApplied()
            }
        }
    val dialog =
        OptionsMenuDialog(
            context = activity,
            title = activity.getString(titleRes),
            options = options,
            onCancel = onCancel,
        ).apply {
            secondaryHint = activity.getString(R.string.ui_night_mode_hour_picker_hint)
            initialFocusIndex = currentHour
        }
    dialog.show()
    return dialog
}
