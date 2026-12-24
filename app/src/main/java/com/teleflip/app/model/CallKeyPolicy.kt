package com.teleflip.app.model

/**
 * Tap-versus-hold classification for the hardware Call key
 * (Joe, Dec 24 2026): a tap toggles voice input, holding the key
 * starts an actual Telegram voice call. Before this the key acted
 * on the first DOWN, so a tap in a direct chat started a call and
 * there was no way to ask for voice input from the key at all.
 *
 * A press is a hold once it has been down for [HOLD_THRESHOLD_MS].
 * The hold fires as soon as a repeat DOWN crosses the threshold;
 * on phones that send no repeats for this key it fires on release
 * instead, so the gesture works either way. A hold that already
 * fired must never fire again on release, and a release with no
 * recorded press (the press began before this screen owned the
 * key) is not a tap.
 */
object CallKeyPolicy {
    /** How long the Call key must stay down to count as a hold. */
    const val HOLD_THRESHOLD_MS: Long = 500L

    enum class Press {
        /** Short press, released before the hold threshold. */
        TAP,

        /** Press held at or past the hold threshold. */
        HOLD,

        /** Nothing to do: already fired, or no press was recorded. */
        NONE,
    }

    /**
     * Classify a repeat DOWN during a press that began at
     * [downAtMs]: [Press.HOLD] once the threshold is crossed and
     * the hold has not fired yet, otherwise [Press.NONE] (the
     * repeat is swallowed either way).
     */
    fun onRepeat(
        downAtMs: Long,
        nowMs: Long,
        holdFired: Boolean,
    ): Press {
        if (downAtMs <= 0L || holdFired) return Press.NONE
        return if (nowMs - downAtMs >= HOLD_THRESHOLD_MS) Press.HOLD else Press.NONE
    }

    /**
     * Classify the release of a press that began at [downAtMs]:
     * [Press.HOLD] when it crossed the threshold without a repeat
     * firing it first, [Press.TAP] when it stayed short, and
     * [Press.NONE] when the hold already fired or no press was
     * recorded. A clock reading before the press (clock moved
     * back mid-press) reads as a short press, never a hold.
     */
    fun onRelease(
        downAtMs: Long,
        nowMs: Long,
        holdFired: Boolean,
    ): Press {
        if (downAtMs <= 0L || holdFired) return Press.NONE
        return if (nowMs - downAtMs >= HOLD_THRESHOLD_MS) Press.HOLD else Press.TAP
    }
}
