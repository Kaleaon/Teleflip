package com.teleflip.app.model

import android.content.Context
import android.content.res.Resources
import androidx.annotation.PluralsRes
import androidx.annotation.StringRes

/**
 * Pure-Kotlin representation of user-visible text that can be backed by Android
 * string resources, plural resources, dynamic text, or composite sequences.
 *
 * Keeps `model/` helpers testable with plain JUnit (no Robolectric) while resolving
 * through standard Android `Resources` at UI boundaries.
 */
sealed class UiText {
    data class Dynamic(
        val value: String,
    ) : UiText()

    data class StringResource(
        @StringRes val resId: Int,
        val args: List<Any> = emptyList(),
    ) : UiText()

    data class PluralResource(
        @PluralsRes val resId: Int,
        val quantity: Int,
        val args: List<Any> = emptyList(),
    ) : UiText()

    data class Joined(
        val parts: List<UiText>,
        val separator: UiText = Dynamic(""),
    ) : UiText()

    data class StripPrefix(
        val inner: UiText,
        val prefix: String,
    ) : UiText()

    fun resolve(context: Context): String = resolve(context.resources)

    fun resolve(resources: Resources): String =
        when (this) {
            is Dynamic -> value
            is StringResource -> {
                if (args.isEmpty()) {
                    resources.getString(resId)
                } else {
                    val resolved = Array<Any>(args.size) { index -> resolveArg(args[index], resources) }
                    resources.getString(resId, *resolved)
                }
            }
            is PluralResource -> {
                if (args.isEmpty()) {
                    resources.getQuantityString(resId, quantity)
                } else {
                    val resolved = Array<Any>(args.size) { index -> resolveArg(args[index], resources) }
                    resources.getQuantityString(resId, quantity, *resolved)
                }
            }
            is Joined -> {
                val sep = separator.resolve(resources)
                parts.joinToString(sep) { it.resolve(resources) }
            }
            is StripPrefix -> inner.resolve(resources).removePrefix(prefix)
        }

    companion object {
        fun of(value: String): UiText = Dynamic(value)

        fun resource(
            @StringRes resId: Int,
            vararg args: Any,
        ): UiText = StringResource(resId, args.toList())

        fun plural(
            @PluralsRes resId: Int,
            quantity: Int,
            vararg args: Any,
        ): UiText = PluralResource(resId, quantity, args.toList())

        fun joined(
            parts: List<UiText>,
            separator: UiText = Dynamic(""),
        ): UiText = Joined(parts, separator)

        fun stripPrefix(
            inner: UiText,
            prefix: String,
        ): UiText = StripPrefix(inner, prefix)

        private fun resolveArg(
            arg: Any,
            resources: Resources,
        ): Any = if (arg is UiText) arg.resolve(resources) else arg
    }
}
