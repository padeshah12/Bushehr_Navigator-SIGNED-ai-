package ir.bushehrnavigator.data

import org.junit.Assert.assertEquals
import org.junit.Test

class PersianSearchNormalizationTest {
    @Test
    fun normalizesArabicYehAndKafToPersianForms() {
        assertEquals("کیان", OfflinePlaceIndex.normalizeForSearch("كِيان"))
    }

    @Test
    fun removesDiacriticsAndTatweel() {
        assertEquals("بوشهر", OfflinePlaceIndex.normalizeForSearch("بُـوشَهْر"))
    }

    @Test
    fun normalizesWhitespaceAndZeroWidthJoiner() {
        assertEquals("خیابان ولی عصر", OfflinePlaceIndex.normalizeForSearch("خیابان\u200cولی   عصر"))
    }

    @Test
    fun lowercasesEnglishAndKeepsNumbers() {
        assertEquals("borazjan 12", OfflinePlaceIndex.normalizeForSearch("BORAZJAN 12"))
    }
}
