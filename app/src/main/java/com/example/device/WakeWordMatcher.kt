package com.example.device

data class WakeWordMatch(
    val matched: Boolean,
    val command: String? = null
)

object WakeWordMatcher {
    const val DEFAULT_WAKE_PHRASE = "Hey RJ"

    private val punctuationRegex = Regex("[^\\p{L}\\p{N}\\s]+")
    private val whitespaceRegex = Regex("\\s+")

    // Common SpeechRecognizer phonetic spellings for "RJ" across Hindi, Hinglish, and English
    private val rjAliases = listOf(
        "rj",
        "r j",
        "ar jay",
        "arjay",
        "ar je",
        "arje",
        "are j",
        "आरजे",
        "आर जे",
        "आर्जे"
    )

    private val heyPrefixes = listOf(
        "hey",
        "hi",
        "hello",
        "ok",
        "okay",
        "suno",
        "are",
        "arre",
        "हे",
        "हाय",
        "हेलो",
        "सुनो",
        "अरे",
        "ओके"
    )

    fun normalize(raw: String): String {
        val cleaned = raw
            .lowercase()
            .replace(punctuationRegex, " ")
            .replace(whitespaceRegex, " ")
            .trim()
        return cleaned
    }

    fun match(
        transcript: String,
        wakePhrase: String,
        flexibleMatch: Boolean = true
    ): WakeWordMatch {
        val normText = normalize(transcript)
        if (normText.isEmpty()) return WakeWordMatch(false)

        val normWake = normalize(wakePhrase.ifBlank { DEFAULT_WAKE_PHRASE })
        if (normWake.isEmpty()) return WakeWordMatch(false)

        // 1. Direct normalized phrase match (exact or prefix with trailing command)
        val exactMatch = findPhraseAndCommand(normText, normWake)
        if (exactMatch != null) {
            return WakeWordMatch(matched = true, command = exactMatch)
        }

        if (!flexibleMatch) {
            return WakeWordMatch(false)
        }

        // 2. If the user's phrase targets RJ, accept common Hindi/Hinglish phonetic forms
        val targetsRj = normWake == "rj" ||
            normWake == "r j" ||
            normWake.contains(" rj") ||
            normWake.endsWith("rj") ||
            normWake.contains("आरजे") ||
            normWake.contains("आर जे") ||
            normWake.contains("ar jay") ||
            normWake.contains("arjay")

        if (targetsRj) {
            val wakeNeedsPrefix = normWake != "rj" && normWake != "r j" && normWake != "आरजे" && normWake != "आर जे"
            if (wakeNeedsPrefix) {
                for (prefix in heyPrefixes) {
                    for (alias in rjAliases) {
                        val candidate = "$prefix $alias"
                        val extracted = findPhraseAndCommand(normText, candidate)
                        if (extracted != null) {
                            return WakeWordMatch(matched = true, command = extracted)
                        }
                    }
                }
            } else {
                for (alias in rjAliases) {
                    val extracted = findPhraseAndCommand(normText, alias)
                    if (extracted != null) {
                        return WakeWordMatch(matched = true, command = extracted)
                    }
                }
            }
        }

        // 3. Token-level fuzzy match for custom phrases (single-char typo tolerance for words >= 4 chars)
        val wakeTokens = normWake.split(" ").filter { it.isNotBlank() }
        val textTokens = normText.split(" ").filter { it.isNotBlank() }
        if (wakeTokens.isNotEmpty() && textTokens.size >= wakeTokens.size) {
            for (start in 0..(textTokens.size - wakeTokens.size)) {
                var allClose = true
                for (i in wakeTokens.indices) {
                    val w = wakeTokens[i]
                    val t = textTokens[start + i]
                    val maxDist = if (w.length >= 5) 2 else if (w.length >= 3) 1 else 0
                    if (w != t && (maxDist == 0 || levenshtein(w, t) > maxDist)) {
                        allClose = false
                        break
                    }
                }
                if (allClose) {
                    val trailing = textTokens.drop(start + wakeTokens.size).joinToString(" ").trim()
                    return WakeWordMatch(matched = true, command = trailing.ifBlank { null })
                }
            }
        }

        return WakeWordMatch(false)
    }

    private fun findPhraseAndCommand(normText: String, normPhrase: String): String? {
        if (normText == normPhrase) return null
        val index = normText.indexOf(normPhrase)
        if (index < 0) return null

        val beforeOk = index == 0 || normText[index - 1] == ' '
        val endIndex = index + normPhrase.length
        val afterOk = endIndex == normText.length || normText[endIndex] == ' '
        if (!beforeOk || !afterOk) return null

        val after = normText.substring(endIndex).trim()
        return after.ifBlank { null }
    }

    private fun levenshtein(a: String, b: String): Int {
        if (a == b) return 0
        if (a.isEmpty()) return b.length
        if (b.isEmpty()) return a.length
        val prev = IntArray(b.length + 1) { it }
        val curr = IntArray(b.length + 1)
        for (i in 1..a.length) {
            curr[0] = i
            for (j in 1..b.length) {
                val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                curr[j] = minOf(
                    curr[j - 1] + 1,
                    prev[j] + 1,
                    prev[j - 1] + cost
                )
            }
            for (j in prev.indices) prev[j] = curr[j]
        }
        return prev[b.length]
    }
}
