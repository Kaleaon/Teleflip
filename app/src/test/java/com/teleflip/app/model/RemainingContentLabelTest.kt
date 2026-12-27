package com.teleflip.app.model

import com.teleflip.app.telegram.RemainingContentFlow
import org.drinkless.tdlib.TdApi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RemainingContentLabelTest {
    @Test
    fun pollOptionAndPriceLabels() {
        assertEquals("📊 [Poll option added: Maybe]", RemainingContentLabel.pollOptionLabel(added = true, "Maybe").resolveForTest())
        assertEquals("📊 [Poll option removed]", RemainingContentLabel.pollOptionLabel(added = false, "").resolveForTest())
        assertEquals("⭐ [Paid-message price: 1 Star]", RemainingContentLabel.paidMessagePriceLabel(1).resolveForTest())
        assertEquals("⭐ [Paid-message price changed]", RemainingContentLabel.paidMessagePriceLabel(0).resolveForTest())
        assertEquals(
            "⭐ [Paid direct messages: 5 Stars each]",
            RemainingContentLabel.directMessagePriceLabel(isEnabled = true, 5).resolveForTest(),
        )
        assertEquals(
            "⭐ [Paid direct messages turned off]",
            RemainingContentLabel.directMessagePriceLabel(isEnabled = false, 5).resolveForTest(),
        )
    }

    @Test
    fun refundLabels() {
        assertEquals(
            "⭐ [2 paid messages refunded: 10 Stars]",
            RemainingContentLabel.paidMessagesRefundedLabel(2, 10).resolveForTest(),
        )
        assertEquals("⭐ [Paid messages refunded]", RemainingContentLabel.paidMessagesRefundedLabel(0, 0).resolveForTest())
        assertEquals("🧾 [Payment refunded: USD 1.50]", RemainingContentLabel.paymentRefundedLabel("USD 1.50").resolveForTest())
        assertEquals("🧾 [Payment refunded]", RemainingContentLabel.paymentRefundedLabel("").resolveForTest())
    }

    @Test
    fun giftAndOfferLabels() {
        assertEquals(
            "🎁 [Gift • 🎂 • 50 Stars]\nHappy birthday",
            RemainingContentLabel.giftLabel("🎂", 50, "Happy birthday").resolveForTest(),
        )
        assertEquals("🎁 [Gift]", RemainingContentLabel.giftLabel("", 0, "").resolveForTest())
        assertEquals(
            "🎁 [Plush Pepe #42]",
            RemainingContentLabel.upgradedGiftLabel("Plush Pepe", 42, "").resolveForTest(),
        )
        assertEquals("🎁 [Upgraded gift]", RemainingContentLabel.upgradedGiftLabel("", 0, "").resolveForTest())
        assertEquals(
            "🎁 [Gift purchase offer: Plush Pepe]",
            RemainingContentLabel.giftOfferLabel("Plush Pepe", rejected = false, wasExpired = false).resolveForTest(),
        )
        assertEquals(
            "🎁 [Gift purchase offer expired]",
            RemainingContentLabel.giftOfferLabel("", rejected = true, wasExpired = true).resolveForTest(),
        )
    }

    @Test
    fun suggestedPostTonAndWidgetLabels() {
        assertEquals(
            "📝 [Suggested post declined]\nToo long",
            RemainingContentLabel.suggestedPostDeclinedLabel("Too long").resolveForTest(),
        )
        assertEquals("📝 [Suggested post declined]", RemainingContentLabel.suggestedPostDeclinedLabel("").resolveForTest())
        assertEquals("💎 [TON Connect request: Fragment]", RemainingContentLabel.tonConnectLabel("Fragment").resolveForTest())
        assertEquals("💎 [TON Connect request]", RemainingContentLabel.tonConnectLabel("").resolveForTest())
    }

    @Test
    fun flowLabelsPlainAndProtectedContentsAndPassesOthersThrough() {
        val flow = RemainingContentFlow()
        assertEquals("📄 [Rich message]", flow.text(TdApi.MessageRichMessage()).resolveForTest())
        assertEquals("💎 [TON wallet transfer]", flow.text(TdApi.MessageTonWalletTransfer()).resolveForTest())
        assertEquals(
            "🔒 [Protected-content disable requested]",
            flow.text(TdApi.MessageChatHasProtectedContentDisableRequested(false)).resolveForTest(),
        )
        assertEquals(
            "🔒 [Protected-content disable request expired]",
            flow.text(TdApi.MessageChatHasProtectedContentDisableRequested(true)).resolveForTest(),
        )
        assertNull(flow.text(TdApi.MessageText()).resolveForTest())
    }
}
