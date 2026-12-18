package com.teleflip.app.ui

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper

/**
 * Implemented by Activities that host [BaseDialog] modals and coordinate
 * softkey bar hiding, focus capture/restoration, and accessibility focus
 * announcements through a [DialogFocusFlow].
 */
interface DialogHost {
    val dialogFocusFlow: DialogFocusFlow
}

fun Context.findDialogHost(): DialogHost? =
    when (this) {
        is DialogHost -> this
        is ContextWrapper -> baseContext?.findDialogHost()
        else -> null
    }

fun Context.findActivity(): Activity? =
    when (this) {
        is Activity -> this
        is ContextWrapper -> baseContext?.findActivity()
        else -> null
    }
