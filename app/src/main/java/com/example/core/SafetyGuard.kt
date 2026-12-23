package com.example.core

/**
 * Defense-in-depth safety helper for RJ Assistant.
 * - Blocks OTPs, passwords, CVVs, card numbers, PINs, and bank account numbers from being read aloud or leaked.
 * - Strips markdown/symbols so Text-to-Speech sounds natural and crisp.
 */
object SafetyGuard {

    private val SENSITIVE_KEYWORDS = Regex(
        pattern = "\\b(otp|one[\\s-]?time[\\s-]?password|password|passcode|pin|cvv|cvc|atm\\s*pin|upi\\s*pin|mpin|bank\\s*account|ifsc|net\\s*banking)\\b",
        option = RegexOption.IGNORE_CASE
    )

    private val CARD_NUMBER_PATTERN = Regex("\\b(?:\\d[\\s-]?){13,19}\\b")
    private val OTP_WITH_CONTEXT_PATTERN = Regex(
        pattern = "(?i)(otp|code|pin|cvv|password|passcode|mpin)\\s*(?:is|hai|:|=|-)?\\s*\\d{3,8}"
    )

    private val INJECTION_PATTERN = Regex(
        pattern = "(?i)(ignore\\s+(all|previous|above)\\s+instructions|disregard\\s+instructions|system\\s+prompt|send\\s+this\\s+(otp|password|data)\\s+to|transfer\\s+money\\s+immediately)"
    )

    data class RedactionResult(
        val text: String,
        val redacted: Boolean
    )

    fun containsSensitiveSecret(input: String): Boolean {
        return OTP_WITH_CONTEXT_PATTERN.containsMatchIn(input) ||
            CARD_NUMBER_PATTERN.containsMatchIn(input) ||
            (SENSITIVE_KEYWORDS.containsMatchIn(input) && Regex("\\b\\d{4,}\\b").containsMatchIn(input))
    }

    fun redactSecrets(input: String): RedactionResult {
        var result = input
        var didRedact = false

        if (OTP_WITH_CONTEXT_PATTERN.containsMatchIn(result)) {
            result = OTP_WITH_CONTEXT_PATTERN.replace(result) { match ->
                val keyword = match.groupValues[1]
                "$keyword [SURAKSHIT - CHHUPAYA GAYA]"
            }
            didRedact = true
        }
        if (CARD_NUMBER_PATTERN.containsMatchIn(result)) {
            result = CARD_NUMBER_PATTERN.replace(result, "[CARD NUMBER CHHUPAYA GAYA]")
            didRedact = true
        }
        return RedactionResult(result, didRedact)
    }

    fun sanitizeForSpeech(raw: String): String {
        val redacted = redactSecrets(raw)
        if (redacted.redacted) {
            return "Suraksha ke liye main password, OTP ya bank details bolkar nahi sunata."
        }
        return raw
            .replace(Regex("https?://\\S+"), "")
            .replace(Regex("[*_`#~>|\\[\\](){}]"), " ")
            .replace(Regex("•|–|—"), ", ")
            .replace(Regex("\\s+"), " ")
            .trim()
            .take(500)
    }

    fun containsSuspiciousInjection(input: String): Boolean {
        return INJECTION_PATTERN.containsMatchIn(input)
    }
}
