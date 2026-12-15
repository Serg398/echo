package ru.echo.radio

internal object SpeechText {
    fun capitalizeSentences(input: String): String {
        val text = input.trim()
        var sentenceStart = true
        return buildString(text.length) {
            text.forEachIndexed { index, char ->
                append(if (sentenceStart && char.isLetter()) char.uppercaseChar() else char)
                if (char.isLetter()) sentenceStart = false
                if (char == '!' || char == '?' || (char == '.' &&
                    !(text.getOrNull(index - 1)?.isDigit() == true && text.getOrNull(index + 1)?.isDigit() == true))) {
                    sentenceStart = true
                }
            }
        }
    }
}
