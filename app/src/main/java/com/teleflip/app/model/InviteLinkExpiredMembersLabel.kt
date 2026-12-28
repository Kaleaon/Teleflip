package com.teleflip.app.model

import com.teleflip.app.R
import org.drinkless.tdlib.TdApi

object InviteLinkExpiredMembersLabel {
    fun countOf(link: TdApi.ChatInviteLink?): Int =
        if (PrimaryInviteLinkLabel.present(link) && (link?.expiredMemberCount ?: 0) > 0) {
            link?.expiredMemberCount ?: 0
        } else {
            0
        }

    fun metaSuffix(inviteLinkExpiredMemberCount: Int): UiText? = label(inviteLinkExpiredMemberCount)?.let { UiText.resource(R.string.label_meta_suffix, it) }

    fun contentDescription(inviteLinkExpiredMemberCount: Int): UiText? = label(inviteLinkExpiredMemberCount)

    private fun label(count: Int): UiText? = if (count <= 0) null else UiText.plural(R.plurals.label_expired_invite_members, count, count)
}
