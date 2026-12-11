package com.teleflip.app.model

object RegistrationPolicy {
    const val MAX_NAME_LENGTH = 64

    sealed class ValidationResult {
        data class Valid(
            val firstName: String,
            val lastName: String,
        ) : ValidationResult()

        data class Invalid(
            val message: String,
            val isFirstNameError: Boolean,
        ) : ValidationResult()
    }

    fun validate(
        firstName: String,
        lastName: String,
    ): ValidationResult {
        val trimmedFirst = firstName.trim()
        val trimmedLast = lastName.trim()
        return when {
            trimmedFirst.isEmpty() ->
                ValidationResult.Invalid(
                    message = "Please enter your first name",
                    isFirstNameError = true,
                )
            trimmedFirst.length > MAX_NAME_LENGTH ->
                ValidationResult.Invalid(
                    message = "First name must be at most $MAX_NAME_LENGTH characters",
                    isFirstNameError = true,
                )
            trimmedLast.length > MAX_NAME_LENGTH ->
                ValidationResult.Invalid(
                    message = "Last name must be at most $MAX_NAME_LENGTH characters",
                    isFirstNameError = false,
                )
            else ->
                ValidationResult.Valid(
                    firstName = trimmedFirst,
                    lastName = trimmedLast,
                )
        }
    }

    fun formatTermsNotice(
        termsText: String,
        minUserAge: Int,
    ): String {
        val trimmedTerms = termsText.trim()
        if (trimmedTerms.isEmpty() && minUserAge <= 0) {
            return ""
        }
        return buildString {
            if (trimmedTerms.isNotEmpty()) {
                append(trimmedTerms)
            }
            if (minUserAge > 0) {
                if (isNotEmpty()) append("\n\n")
                append("Minimum age required: $minUserAge years.")
            }
            if (isNotEmpty()) append("\n\n")
            append("By selecting Register, you agree to Telegram's Terms of Service.")
        }
    }
}
