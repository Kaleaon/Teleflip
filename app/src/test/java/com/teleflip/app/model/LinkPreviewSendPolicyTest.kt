package com.teleflip.app.model

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LinkPreviewSendPolicyTest {
    @Test
    fun schemeAndWwwLinksArePreviewable() {
        assertTrue(LinkPreviewSendPolicy.containsPreviewableLink("look https://example.com/story"))
        assertTrue(LinkPreviewSendPolicy.containsPreviewableLink("HTTP://EXAMPLE.COM/A"))
        assertTrue(LinkPreviewSendPolicy.containsPreviewableLink("try www.example.com/x?y=1"))
        assertTrue(LinkPreviewSendPolicy.containsPreviewableLink("https://t.me/linkpoint_releases"))
    }

    @Test
    fun plainTextAndBareDomainsAreNot() {
        assertFalse(LinkPreviewSendPolicy.containsPreviewableLink(""))
        assertFalse(LinkPreviewSendPolicy.containsPreviewableLink("no links here"))
        assertFalse(LinkPreviewSendPolicy.containsPreviewableLink("see example.com sometime"))
        assertFalse(LinkPreviewSendPolicy.containsPreviewableLink("the www. is missing a host"))
    }

    @Test
    fun offerOnlyForFreshDraftWithLink() {
        assertTrue(LinkPreviewSendPolicy.shouldOfferNoPreview("https://example.com", isEditing = false))
        assertFalse(LinkPreviewSendPolicy.shouldOfferNoPreview("https://example.com", isEditing = true))
        assertFalse(LinkPreviewSendPolicy.shouldOfferNoPreview("hello", isEditing = false))
    }
}
