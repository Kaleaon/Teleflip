package com.teleflip.app.model

/**
 * Telegram's animated dice games (parity queue C8). Sending one is
 * `InputMessageDice(emoji)`; Telegram rolls the value server-side,
 * so the client only offers the known game emoji and labels the
 * result once it lands. Bot games are a separate surface and are
 * not covered here.
 */
object DiceGamePolicy {
    data class Game(
        val emoji: String,
        val name: String,
        val maxValue: Int,
    )

    /** The six dice emoji Telegram animates, in menu order. */
    val games: List<Game> =
        listOf(
            Game("🎲", "Dice", 6),
            Game("🎯", "Darts", 6),
            Game("🏀", "Basketball", 5),
            Game("⚽", "Football", 5),
            Game("🎳", "Bowling", 6),
            Game("🎰", "Slot machine", 64),
        )

    fun gameFor(emoji: String): Game? = games.firstOrNull { it.emoji == emoji.trim() }

    fun isSupported(emoji: String): Boolean = gameFor(emoji) != null

    /** Attach-menu row, e.g. "🎲 Dice (rolls 1–6)". */
    fun menuLabel(game: Game): String = "${game.emoji} ${game.name} (rolls 1–${game.maxValue})"

    /**
     * Message text for a landed roll, e.g. "🎲 Dice: rolled 4 of 6".
     * A value of 0 means the roll has not landed yet. Unknown emoji
     * fall back to the plain emoji + value so nothing is hidden.
     */
    fun resultLabel(
        emoji: String,
        value: Int,
    ): String {
        val shown = emoji.ifBlank { "🎲" }
        val game = gameFor(shown) ?: return if (value > 0) "$shown ($value)" else shown
        if (value <= 0) return "${game.emoji} ${game.name}: rolling…"
        val suffix =
            when {
                game.emoji == "🎰" && value == game.maxValue -> " — jackpot!"
                value == game.maxValue -> " — top roll!"
                else -> ""
            }
        return "${game.emoji} ${game.name}: rolled $value of ${game.maxValue}$suffix"
    }
}
