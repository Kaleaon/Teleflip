package com.teleflip.app.telegram

import org.drinkless.tdlib.TdApi
import java.util.Locale

/**
 * Pure extractor for interactive links and locations carried by a [TdApi.Story]
 * (link/location/venue stickers and caption URL entities). Kept in a sibling
 * file to keep [StoriesFlow] within Detekt complexity and function-count limits.
 */
object StoryInteractiveExtractor {
    fun extractLinks(story: TdApi.Story): List<StorySummary.StoryLink> {
        val seen = LinkedHashSet<String>()
        val result = mutableListOf<StorySummary.StoryLink>()
        extractAreaLinks(story.areas).forEach { link ->
            if (seen.add(link.url)) {
                result.add(link)
            }
        }
        extractCaptionLinks(story.caption).forEach { link ->
            if (seen.add(link.url)) {
                result.add(link)
            }
        }
        return result
    }

    fun extractLocations(story: TdApi.Story): List<StorySummary.StoryLocation> {
        val seen = LinkedHashSet<Triple<Double, Double, String>>()
        val result = mutableListOf<StorySummary.StoryLocation>()
        story.areas.orEmpty().filterNotNull().forEach { area ->
            val location = toStoryLocation(area.type)
            if (location != null && seen.add(Triple(location.latitude, location.longitude, location.label))) {
                result.add(location)
            }
        }
        return result
    }

    private fun extractAreaLinks(areas: Array<TdApi.StoryArea>?): List<StorySummary.StoryLink> =
        areas.orEmpty().filterNotNull().mapNotNull { area ->
            val linkArea = area.type as? TdApi.StoryAreaTypeLink
            val url = linkArea?.url?.trim().orEmpty()
            url.takeIf { it.isNotEmpty() }?.let { StorySummary.StoryLink(url = it, label = it) }
        }

    private fun extractCaptionLinks(caption: TdApi.FormattedText?): List<StorySummary.StoryLink> {
        val text = caption?.text ?: return emptyList()
        return caption.entities.orEmpty().filterNotNull().mapNotNull { entity ->
            toCaptionLink(text, entity)
        }
    }

    private fun toCaptionLink(
        text: String,
        entity: TdApi.TextEntity,
    ): StorySummary.StoryLink? {
        val start = entity.offset.toLong()
        val end = start + entity.length
        if (start < 0 || entity.length <= 0 || end > text.length) return null
        val sliced = text.substring(entity.offset, end.toInt()).trim()
        return when (val type = entity.type) {
            is TdApi.TextEntityTypeUrl ->
                sliced.takeIf { it.isNotEmpty() }?.let { StorySummary.StoryLink(url = it, label = it) }
            is TdApi.TextEntityTypeTextUrl -> {
                val url = type.url?.trim().orEmpty()
                url.takeIf { it.isNotEmpty() }?.let {
                    StorySummary.StoryLink(url = it, label = sliced.ifEmpty { it })
                }
            }
            else -> null
        }
    }

    private fun toStoryLocation(type: TdApi.StoryAreaType?): StorySummary.StoryLocation? =
        when (type) {
            is TdApi.StoryAreaTypeLocation -> {
                type.location?.let { loc ->
                    val label = formatLocationAddress(type.address).ifEmpty { formatCoordinates(loc.latitude, loc.longitude) }
                    StorySummary.StoryLocation(
                        latitude = loc.latitude,
                        longitude = loc.longitude,
                        label = label,
                    )
                }
            }
            is TdApi.StoryAreaTypeVenue -> {
                val venue = type.venue
                venue?.location?.let { loc ->
                    val title = venue.title?.trim().orEmpty()
                    val addr = venue.address?.trim().orEmpty()
                    val label = title.ifEmpty { addr.ifEmpty { formatCoordinates(loc.latitude, loc.longitude) } }
                    val subtitle = addr.takeIf { it.isNotEmpty() && title.isNotEmpty() && it != title }
                    StorySummary.StoryLocation(
                        latitude = loc.latitude,
                        longitude = loc.longitude,
                        label = label,
                        address = subtitle,
                    )
                }
            }
            else -> null
        }

    private fun formatLocationAddress(address: TdApi.LocationAddress?): String =
        if (address == null) {
            ""
        } else {
            listOfNotNull(address.street, address.city, address.state, address.countryCode)
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .joinToString(", ")
        }

    private fun formatCoordinates(
        latitude: Double,
        longitude: Double,
    ): String = String.format(Locale.US, "%.5f, %.5f", latitude, longitude)
}
