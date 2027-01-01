package com.teleflip.app.ui

import androidx.appcompat.app.AppCompatActivity
import com.teleflip.app.R
import com.teleflip.app.model.UiText
import com.teleflip.app.telegram.StorySummary

/**
 * Adds a Story Actions menu entry when a story carries outbound links or
 * geographic locations, keeping [StoriesDialogs] within Detekt class size and
 * function-count thresholds.
 */
internal fun addStoryInteractiveOption(
    options: MutableList<MenuOption>,
    activity: AppCompatActivity,
    detail: StorySummary.StoryDetail,
    host: StoriesHost,
) {
    val totalCount = detail.links.size + detail.locations.size
    if (totalCount == 0) return
    val title = storyInteractiveActionTitle(detail.links.size, detail.locations.size)
    options.add(
        MenuOption(options.size + 1, title) {
            showStoryInteractivePicker(activity, detail, host)
        },
    )
}

private fun storyInteractiveActionTitle(
    linkCount: Int,
    locationCount: Int,
): UiText =
    when {
        linkCount > 0 && locationCount > 0 ->
            UiText.resource(R.string.menu_stories_dialogs_links_and_locations, linkCount + locationCount)
        linkCount == 1 ->
            UiText.resource(R.string.menu_stories_dialogs_open_link)
        linkCount > 1 ->
            UiText.resource(R.string.menu_stories_dialogs_open_links, linkCount)
        locationCount == 1 ->
            UiText.resource(R.string.menu_stories_dialogs_open_location)
        else ->
            UiText.resource(R.string.menu_stories_dialogs_open_locations, locationCount)
    }

private fun showStoryInteractivePicker(
    activity: AppCompatActivity,
    detail: StorySummary.StoryDetail,
    host: StoriesHost,
) {
    val options = mutableListOf<MenuOption>()
    val openLinkSubtitle = activity.getString(R.string.menu_stories_dialogs_open_link_subtitle)
    val openMapsSubtitle = activity.getString(R.string.menu_stories_dialogs_open_in_maps_subtitle)
    detail.links.forEach { link ->
        val subtitle = if (link.label != link.url) link.url else openLinkSubtitle
        options.add(
            MenuOption(
                id = options.size + 1,
                title = UiText.resource(R.string.menu_stories_dialogs_link_item, link.label),
                subtitle = subtitle,
            ) {
                confirmOpenStoryLink(activity, link.url, host)
            },
        )
    }
    detail.locations.forEach { location ->
        options.add(
            MenuOption(
                id = options.size + 1,
                title = UiText.resource(R.string.menu_stories_dialogs_location_item, location.label),
                subtitle = location.address ?: openMapsSubtitle,
            ) {
                host.openLocation(location.latitude, location.longitude)
            },
        )
    }
    val pickerTitle =
        when {
            detail.links.isNotEmpty() && detail.locations.isNotEmpty() -> "🔗 Links & locations"
            detail.links.isNotEmpty() -> "🔗 Story links"
            else -> "📍 Story locations"
        }
    OptionsMenuDialog(activity, pickerTitle, options).show()
}

private fun confirmOpenStoryLink(
    activity: AppCompatActivity,
    url: String,
    host: StoriesHost,
) {
    OptionsMenuDialog(
        activity,
        "Open link?\n$url",
        listOf(
            MenuOption(1, UiText.resource(R.string.menu_telegram_feature_menus_cancel)) {},
            MenuOption(2, UiText.resource(R.string.menu_telegram_feature_menus_confirm)) {
                host.openUrl(url)
            },
        ),
    ).show()
}
