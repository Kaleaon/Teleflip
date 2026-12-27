package com.teleflip.app.model

import com.teleflip.app.R

object PendingJoinRequestsLabel {
    fun metaSuffix(count: Int): UiText? = if (count <= 0) null else UiText.plural(R.plurals.label_pending_join_requests_meta, count, count)

    fun contentDescription(count: Int): UiText? = if (count <= 0) null else UiText.plural(R.plurals.label_pending_join_requests_cd, count, count)
}
