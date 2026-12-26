// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import com.teleflip.app.R
import com.teleflip.app.model.ChatFolderInvitePolicy
import org.drinkless.tdlib.TdApi

internal fun copyFolderInviteLinkToClipboard(
    context: Context,
    inviteLink: String,
) {
    val clipboard = context.getSystemService(ClipboardManager::class.java)
    clipboard?.setPrimaryClip(ClipData.newPlainText("Folder Invite Link", inviteLink))
    StatusMessageDispatcher.showStatus(context, "Copied invite link", isError = false)
}

internal fun buildRevokeFolderInviteLinkSpec(linkName: String): DeletionPromptSpec {
    val cleanLabel = linkName.trim().ifBlank { "this invite link" }
    return DeletionPromptSpec(
        title = "Revoke Invite Link?",
        message = "Revoke \"$cleanLabel\"? Anyone with this link will no longer be able to add this folder.",
        confirmLabel = "Revoke Link",
        cancelLabel = "Cancel",
        scopes =
            listOf(
                DeletionScopeOption(
                    label = "Revoke invite link",
                    description = "Deactivates \"$cleanLabel\" immediately. Existing folder members are unaffected.",
                    revoke = true,
                ),
            ),
        defaultScopeIndex = 0,
    )
}

internal fun buildShareLinkCard(
    context: Context,
    link: TdApi.ChatFolderInviteLink,
    onCopy: () -> Unit,
    onEdit: () -> Unit,
    onRevoke: () -> Unit,
): LinearLayout {
    val density = context.resources.displayMetrics.density
    val pad = (8 * density).toInt()
    val cardBackground =
        GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = 8 * density
            setColor(resolveShareColor(context, R.attr.tfSurface))
            setStroke((1 * density).toInt().coerceAtLeast(1), resolveShareColor(context, R.attr.tfSoftkeyDivider))
        }
    val card =
        LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = cardBackground
            setPadding(pad, pad, pad, pad)
            layoutParams =
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                ).apply { bottomMargin = (8 * density).toInt() }
        }

    val linkLabel = link.name?.trim().orEmpty().ifBlank { "Invite Link" }
    val titleView =
        TextView(context).apply {
            text = linkLabel
            textSize = 14f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(resolveShareColor(context, R.attr.tfTextPrimary))
        }
    card.addView(titleView)

    val subtitleView =
        TextView(context).apply {
            text = ChatFolderInvitePolicy.formatLinkSummary(link.inviteLink.orEmpty(), link.chatIds?.size ?: 0)
            textSize = 12f
            setTextColor(resolveShareColor(context, R.attr.tfTextSecondary))
            layoutParams =
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                ).apply {
                    topMargin = (2 * density).toInt()
                    bottomMargin = (6 * density).toInt()
                }
        }
    card.addView(subtitleView)

    val actionsRow =
        LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams =
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                )
        }
    actionsRow.addView(buildShareCardButton(context, "Copy", isDestructive = false, desc = "Copy $linkLabel", onClick = onCopy))
    actionsRow.addView(buildShareCardButton(context, "Edit", isDestructive = false, desc = "Edit $linkLabel", onClick = onEdit))
    actionsRow.addView(
        buildShareCardButton(context, "Revoke", isDestructive = true, desc = "Revoke $linkLabel", marginEndDp = 0, onClick = onRevoke),
    )
    card.addView(actionsRow)
    return card
}

private fun buildShareCardButton(
    context: Context,
    label: String,
    isDestructive: Boolean,
    desc: String,
    marginEndDp: Int = 4,
    onClick: () -> Unit,
): Button {
    val colorAttr = if (isDestructive) R.attr.tfTextError else R.attr.tfTextPrimary
    return Button(context).apply {
        text = label
        textSize = 12f
        setTextColor(resolveShareColor(context, colorAttr))
        setBackgroundResource(R.drawable.bg_item_selector)
        isFocusable = true
        isFocusableInTouchMode = true
        contentDescription = desc
        layoutParams = ScalableControls.weightedRowLayoutParams(context, weight = 1f, marginEndDp = marginEndDp)
        ScalableControls.configureScalableButton(
            button = this,
            minHeightDp = ScalableControls.COMPACT_34_MIN_HEIGHT_DP,
        )
        setOnClickListener { onClick() }
    }
}

private fun resolveShareColor(
    context: Context,
    attrRes: Int,
): Int {
    val typedValue = TypedValue()
    context.theme.resolveAttribute(attrRes, typedValue, true)
    return typedValue.data
}
