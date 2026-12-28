package com.teleflip.app.model

import com.teleflip.app.R

object BusinessAwayMessageLabel {
    fun stateOf(
        hasAwayMessage: Boolean,
        offlineOnly: Boolean,
        scheduleCode: Int = 0,
        recipientsCode: Int = 0,
        namedChats: Int = 0,
        customWindowDays: Int = 0,
    ): Int {
        if (!hasAwayMessage) return 0
        val base =
            when {
                scheduleCode !in 1..3 -> if (offlineOnly) 2 else 1
                else -> scheduleCode + 2 + if (offlineOnly) 3 else 0
            }
        val window = if (scheduleCode == 3) customWindowDays.coerceIn(0, 1000) else 0
        val core = (base - 1) + 8 * recipientsCode.coerceIn(0, 32) + 264 * window
        return 1 + namedChats.coerceIn(0, 1000) + 1001 * core
    }

    fun scheduleCodeOf(businessAwayState: Int): Int {
        if (businessAwayState <= 0) return 0
        val base = ((businessAwayState - 1) / 1001) % 8 + 1
        return if (base in 3..8) (base - 3) % 3 + 1 else 0
    }

    fun recipientsCodeOf(
        selectExistingChats: Boolean,
        selectNewChats: Boolean,
        selectContacts: Boolean,
        selectNonContacts: Boolean,
        excludeSelected: Boolean,
    ): Int =
        1 + (if (selectExistingChats) 1 else 0) + (if (selectNewChats) 2 else 0) +
            (if (selectContacts) 4 else 0) + (if (selectNonContacts) 8 else 0) +
            (if (excludeSelected) 16 else 0)

    fun recipientsCodeOfState(businessAwayState: Int): Int = if (businessAwayState <= 0) 0 else (((businessAwayState - 1) / 1001) % 264 / 8).coerceIn(0, 32)

    fun customWindowContentDescription(customWindowDays: Int): UiText? {
        if (customWindowDays <= 0) return null
        val count = if (customWindowDays >= 1000) "1000+" else customWindowDays.toString()
        return UiText.plural(R.plurals.label_business_away_custom_window, customWindowDays, count)
    }

    fun namedChatsContentDescription(namedChats: Int): UiText? {
        if (namedChats <= 0) return null
        val count = if (namedChats >= 1000) "1000+" else namedChats.toString()
        return UiText.plural(R.plurals.label_business_away_named_chats, namedChats, count)
    }

    fun recipientsContentDescription(recipientsCode: Int): UiText? {
        if (recipientsCode !in 1..32) return null
        val mask = recipientsCode - 1
        val groups =
            listOfNotNull(
                if (mask and 1 != 0) UiText.resource(R.string.label_business_existing_chats) else null,
                if (mask and 2 != 0) UiText.resource(R.string.label_business_new_chats) else null,
                if (mask and 4 != 0) UiText.resource(R.string.label_business_contacts) else null,
                if (mask and 8 != 0) UiText.resource(R.string.label_business_non_contacts) else null,
            )
        val who =
            if (groups.isEmpty()) {
                UiText.resource(R.string.label_business_selected_chats)
            } else {
                UiText.joined(groups, UiText.resource(R.string.label_list_separator))
            }
        val resId = if (mask and 16 != 0) R.string.label_business_away_except else R.string.label_business_away_for
        return UiText.resource(resId, who)
    }

    fun contentDescription(hasBusinessAwayMessage: Boolean): UiText? = if (hasBusinessAwayMessage) UiText.resource(R.string.label_business_away_cd) else null

    fun offlineOnlyMetaSuffix(businessAwayOfflineOnly: Boolean): UiText? =
        if (businessAwayOfflineOnly) {
            UiText.resource(R.string.label_business_away_offline_only)
        } else {
            null
        }

    fun scheduleContentDescription(scheduleCode: Int): UiText? =
        when (scheduleCode) {
            1 -> UiText.resource(R.string.label_business_away_always_on)
            2 -> UiText.resource(R.string.label_business_away_outside_hours)
            3 -> UiText.resource(R.string.label_business_away_custom_schedule)
            else -> null
        }
}
