package ru.echo.radio

import org.junit.Assert.assertEquals
import org.junit.Test

class SpeechTextTest {
    @Test fun capitalizesRussianSentencesAndPreservesNames() {
        assertEquals("Проверка связи. Говорит ЭХО! Всё хорошо? Да",
            SpeechText.capitalizeSentences("  проверка связи. говорит ЭХО! всё хорошо? да  "))
    }
    @Test fun handlesQuotesDigitsAndYo() {
        assertEquals("«Ёлка на связи»", SpeechText.capitalizeSentences("«ёлка на связи»"))
        assertEquals("100.000 Проверка", SpeechText.capitalizeSentences("100.000 проверка"))
        assertEquals("Частота 100.000 мегагерц", SpeechText.capitalizeSentences("частота 100.000 мегагерц"))
    }
    @Test fun handlesEmptyOrAlreadyFormattedText() {
        assertEquals("", SpeechText.capitalizeSentences("  "))
        assertEquals("ЭХО на связи", SpeechText.capitalizeSentences("ЭХО на связи"))
    }
}
