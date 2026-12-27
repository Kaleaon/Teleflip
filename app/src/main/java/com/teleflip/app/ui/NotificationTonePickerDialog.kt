package com.teleflip.app.ui

import android.content.Context
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.teleflip.app.R
import com.teleflip.app.notifications.NotificationToneCatalog
import com.teleflip.app.notifications.NotificationToneOption
import com.teleflip.app.notifications.NotificationTonePreviewPlayer
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class NotificationTonePickerDialog(
    context: Context,
    private val title: String = "🔔 Ringtone",
    private val currentSoundUri: String? = null,
    private val isCurrentlySilent: Boolean = false,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val mainDispatcher: CoroutineDispatcher = Dispatchers.Main,
    private val previewPlayer: NotificationTonePreviewPlayer = NotificationTonePreviewPlayer(context),
    private val onToneSelected: (NotificationToneOption) -> Unit,
    private val onCancel: (() -> Unit)? = null,
) : BaseDialog(context) {
    private val dialogJob = SupervisorJob()
    private val dialogScope = CoroutineScope(dialogJob + mainDispatcher)
    private var loadJob: Job? = null

    private var tones: List<NotificationToneOption> = NotificationToneCatalog.baseOptions()
    private var focusedIndex: Int = initialFocusIndex(tones)
    private var recyclerView: RecyclerView? = null
    private var previewStrip: View? = null
    private var previewStatusView: TextView? = null
    private var isClosed: Boolean = false

    private fun initialFocusIndex(options: List<NotificationToneOption>): Int {
        val idx =
            when {
                isCurrentlySilent -> options.indexOfFirst { it.isSilent }
                !currentSoundUri.isNullOrBlank() -> options.indexOfFirst { it.uri == currentSoundUri }
                else -> options.indexOfFirst { !it.isSilent && it.uri == null }
            }
        return if (idx >= 0) idx else 0
    }

    override fun onStart() {
        super.onStart()
        window?.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.dialog_notification_tone_picker)

        findViewById<TextView>(R.id.tv_tone_picker_title)?.text = title
        previewStrip = findViewById(R.id.layout_tone_preview_strip)
        previewStatusView = findViewById(R.id.tv_tone_preview_status)

        val rv = findViewById<RecyclerView>(R.id.rv_notification_tones)
        recyclerView = rv
        rv?.layoutManager = LinearLayoutManager(context)
        rv?.adapter = ToneAdapter()

        setupSoftkeys(
            left = "Select",
            center = "Preview",
            right = "Back",
            onLeft = { confirmFocusedTone() },
            onCenter = { previewFocusedTone() },
            onRight = { cancelPicker() },
        )

        loadDeviceTonesAsync()
    }

    private fun loadDeviceTonesAsync() {
        loadJob?.cancel()
        loadJob =
            dialogScope.launch {
                val loaded = NotificationToneCatalog.loadNotificationTones(context, ioDispatcher)
                if (isClosed) return@launch
                tones = loaded.ifEmpty { NotificationToneCatalog.baseOptions() }
                val targetIdx = initialFocusIndex(tones)
                focusedIndex = targetIdx
                recyclerView?.adapter?.notifyDataSetChanged()
                recyclerView?.post { focusToneAt(targetIdx) }
            }
    }

    private fun focusToneAt(position: Int) {
        val rv = recyclerView ?: return
        if (position !in tones.indices) return
        rv.scrollToPosition(position)
        rv.findViewHolderForAdapterPosition(position)?.itemView?.requestFocus()
    }

    private fun currentFocusedOption(): NotificationToneOption? {
        val rv = recyclerView
        val focused = currentFocus ?: window?.decorView?.findFocus()
        val pos = focused?.let { rv?.findContainingViewHolder(it)?.bindingAdapterPosition }
        val resolvedIdx = if (pos != null && pos in tones.indices) pos else focusedIndex
        return tones.getOrNull(resolvedIdx)
    }

    private fun previewFocusedTone() {
        val option = currentFocusedOption() ?: return
        stopPreview()
        if (option.isSilent) {
            previewStrip?.visibility = View.VISIBLE
            previewStatusView?.setText(R.string.ui_notificationtonepickerdialog_silent_preview)
            return
        }
        val started = previewPlayer.playPreview(option)
        previewStrip?.visibility = View.VISIBLE
        previewStatusView?.text =
            if (started) {
                context.getString(R.string.ui_notificationtonepickerdialog_playing_preview, option.title)
            } else {
                context.getString(R.string.ui_notificationtonepickerdialog_preview_unavailable, option.title)
            }
    }

    private fun confirmFocusedTone() {
        val option = currentFocusedOption() ?: return
        selectOption(option)
    }

    private fun selectOption(option: NotificationToneOption) {
        stopPreview()
        dismiss()
        onToneSelected(option)
    }

    private fun cancelPicker() {
        stopPreview()
        onCancel?.invoke()
        dismiss()
    }

    private fun stopPreview() {
        previewPlayer.stop()
        previewStrip?.visibility = View.GONE
    }

    override fun handleBackPress() {
        cancelPicker()
    }

    override fun onStop() {
        isClosed = true
        loadJob?.cancel()
        stopPreview()
        dialogJob.cancel()
        super.onStop()
    }

    override fun dismiss() {
        isClosed = true
        loadJob?.cancel()
        stopPreview()
        super.dismiss()
    }

    private inner class ToneAdapter : RecyclerView.Adapter<ToneViewHolder>() {
        override fun onCreateViewHolder(
            parent: ViewGroup,
            viewType: Int,
        ): ToneViewHolder {
            val view =
                LayoutInflater.from(parent.context)
                    .inflate(R.layout.item_notification_tone, parent, false)
            return ToneViewHolder(view)
        }

        override fun onBindViewHolder(
            holder: ToneViewHolder,
            position: Int,
        ) {
            val option = tones[position]
            val isSelected =
                when {
                    option.isSilent -> isCurrentlySilent
                    option.uri == null -> !isCurrentlySilent && currentSoundUri.isNullOrBlank()
                    else -> !isCurrentlySilent && option.uri == currentSoundUri
                }
            holder.tvName.text = option.title
            holder.tvSelected.visibility = if (isSelected) View.VISIBLE else View.GONE
            holder.itemView.setOnFocusChangeListener { _, hasFocus ->
                if (hasFocus) {
                    val adapterPos = holder.bindingAdapterPosition
                    if (adapterPos != RecyclerView.NO_POSITION && adapterPos != focusedIndex) {
                        focusedIndex = adapterPos
                        stopPreview()
                    }
                }
            }
            holder.itemView.setOnClickListener {
                selectOption(option)
            }
        }

        override fun getItemCount(): Int = tones.size
    }

    private class ToneViewHolder(view: View) : RecyclerView.ViewHolder(view) {
        val tvName: TextView = view.findViewById(R.id.tv_tone_name)
        val tvSelected: TextView = view.findViewById(R.id.tv_tone_selected)
    }
}
