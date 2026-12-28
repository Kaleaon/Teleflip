package com.teleflip.app.model

import com.teleflip.app.R

object BusinessGreetingLabel {
    fun stateOf(
        hasBusinessGreetingMessage: Boolean,
        inactivityDays: Int,
        recipientsCode: Int = 0,
        namedChats: Int = 0,
    ): Int =
        if (!hasBusinessGreetingMessage) {
            0
        } else {
            1 + (inactivityDays.coerceIn(0, 36_500) * 33 + recipientsCode.coerceIn(0, 32)) * 1001 + namedChats.coerceIn(0, 1000)
        }

    fun inactivityDaysOf(businessGreetingState: Int): Int = if (businessGreetingState <= 0) 0 else (businessGreetingState - 1) / 1001 / 33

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

    fun recipientsCodeOfState(businessGreetingState: Int): Int = if (businessGreetingState <= 0) 0 else (businessGreetingState - 1) / 1001 % 33

    fun namedChatsContentDescription(namedChats: Int): UiText? {
        if (namedChats <= 0) return null
        val count = if (namedChats >= 1000) "1000+" else namedChats.toString()
        return UiText.plural(R.plurals.label_business_greeting_named_chats, namedChats, count)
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
        val resId = if (mask and 16 != 0) R.string.label_business_greeting_except else R.string.label_business_greeting_for
        return UiText.resource(resId, who)
    }

    fun metaSuffix(hasBusinessGreetingMessage: Boolean): UiText? =
        if (hasBusinessGreetingMessage) {
            UiText.resource(R.string.label_business_greeting_meta)
        } else {
            null
        }

    fun contentDescription(hasBusinessGreetingMessage: Boolean): UiText? =
        if (hasBusinessGreetingMessage) {
            UiText.resource(R.string.label_business_greeting_cd)
        } else {
            null
        }

    fun inactivityMetaSuffix(inactivityDays: Int): UiText? =
        if (inactivityDays > 0) {
            UiText.resource(
                R.string.label_business_greeting_inactivity_meta,
                inactivityDays,
            )
        } else {
            null
        }

    fun inactivityContentDescription(inactivityDays: Int): UiText? =
        if (inactivityDays > 0) {
            UiText.plural(R.plurals.label_business_greeting_inactivity_cd, inactivityDays, inactivityDays)
        } else {
            null
        }
}
