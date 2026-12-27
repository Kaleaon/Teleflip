package com.teleflip.app.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Typeface
import android.os.Bundle
import android.util.TypedValue
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.teleflip.app.R
import com.teleflip.app.model.ChatMetadataPolicy
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.ProfileDetailSection

/**
 * Full-screen D-pad-scrollable dialog grouping secondary chat metadata into
 * plain-language sections (`Safety & Status`, `Capabilities`, `Business & Bot`,
 * and `Privacy`) with a Copy softkey.
 */
class ChatDetailsDialog(
    context: Context,
    private val chat: ChatModel,
    private val onCopied: (() -> Unit)? = null,
) : BaseDialog(context) {
    private var formattedDetails: String = ""

    override fun onStart() {
        super.onStart()
        window?.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.dialog_chat_details)

        findViewById<TextView>(R.id.tv_chat_details_title).setText(R.string.layout_dialog_chat_details_title)
        findViewById<TextView>(R.id.tv_chat_details_subtitle).text =
            chat.title.trim().ifEmpty { context.getString(R.string.ui_chatdetailsdialog_default_subtitle) }

        val sections = ChatMetadataPolicy.groupedDetails(chat)
        formattedDetails = ChatMetadataPolicy.formatDetailsForCopy(chat)

        val sectionsContainer = findViewById<LinearLayout>(R.id.layout_chat_details_sections)
        val emptyView = findViewById<TextView>(R.id.tv_chat_details_empty)
        if (sections.isEmpty()) {
            sectionsContainer.visibility = View.GONE
            emptyView.visibility = View.VISIBLE
        } else {
            sectionsContainer.visibility = View.VISIBLE
            emptyView.visibility = View.GONE
            populateSections(sectionsContainer, sections)
        }

        val scrollView = findViewById<ScrollView>(R.id.scroll_chat_details_body)
        registerDpadScroll(scrollView, requestInitialFocus = true)

        setupSoftkeys(
            left = if (formattedDetails.isNotEmpty()) "Copy" else "",
            center = "Done",
            right = "Back",
            onLeft = { copyDetails() },
            onCenter = { dismiss() },
            onRight = { dismiss() },
        )
    }

    private fun populateSections(
        container: LinearLayout,
        sections: List<ProfileDetailSection>,
    ) {
        container.removeAllViews()
        val accentColor = resolveThemeColor(R.attr.tfAccent)
        val primaryColor = resolveThemeColor(R.attr.tfTextPrimary)
        val density = context.resources.displayMetrics.density
        val sectionGapPx = (10 * density).toInt()
        val itemGapPx = (4 * density).toInt()

        sections.forEachIndexed { index, section ->
            val header =
                SectionHeaderView(context).apply {
                    text = section.title
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                    setTypeface(typeface, Typeface.BOLD)
                    setTextColor(accentColor)
                    layoutParams =
                        LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.WRAP_CONTENT,
                        ).apply {
                            topMargin = if (index == 0) 0 else sectionGapPx
                            bottomMargin = itemGapPx
                        }
                }
            container.addView(header)

            val body =
                TextView(context).apply {
                    text = section.items.joinToString(separator = "\n") { "• $it" }
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
                    setTextColor(primaryColor)
                    setLineSpacing(2f * density, 1f)
                    layoutParams =
                        LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.WRAP_CONTENT,
                        )
                }
            container.addView(body)
        }
    }

    private fun copyDetails() {
        if (formattedDetails.isEmpty()) return
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        clipboard?.setPrimaryClip(ClipData.newPlainText("Chat Details", formattedDetails))
        onCopied?.invoke()
    }

    private fun resolveThemeColor(attrRes: Int): Int {
        val typedValue = TypedValue()
        return if (context.theme.resolveAttribute(attrRes, typedValue, true)) {
            typedValue.data
        } else {
            0xFFFFFFFF.toInt()
        }
    }
}
