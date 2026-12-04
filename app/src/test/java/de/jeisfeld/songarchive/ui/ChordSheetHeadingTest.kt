package de.jeisfeld.songarchive.ui

import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import org.junit.Assert.assertEquals
import org.junit.Test

class ChordSheetHeadingTest {
    @Test
    fun creditsAndReferencesStaySeparateFromCapoAndMeter() {
        val details = chordSheetHeadingDetails(listOf("2/20", "(Ada Example)", "(¾)Capo 3").map { AnnotatedString(it) })

        assertEquals(listOf("2/20", "(Ada Example)"), details.credits.map { it.text })
        assertEquals(listOf("(¾)Capo 3"), details.capo)
    }

    @Test
    fun preservesAnnotationsAfterAnUnspacedOrTuningPrefixedCapo() {
        val comment = buildAnnotatedString {
            withStyle(SpanStyle(fontWeight = FontWeight.Normal)) { append("[Translation]") }
        }
        val details = chordSheetHeadingDetails(listOf(AnnotatedString("Capo0 ") + comment, AnnotatedString("Drop-D, Capo 2")))

        assertEquals(listOf(comment), details.credits)
        assertEquals(listOf("Capo0", "Drop-D, Capo 2"), details.capo)
    }

    @Test
    fun capoOverrideKeepsTuningMeterAndOtherHeadingDetails() {
        val details = chordSheetHeadingDetails(listOf("Drop-D, Capo 2", "(¾)Capo 4", "Ada Example").map(::AnnotatedString))
        val updated = details.withDisplayedCapo(0, "Capo 0")

        assertEquals(2, details.defaultCapo)
        assertEquals(listOf("Drop-D, Capo 0", "(¾)Capo 4"), updated.capo)
        assertEquals(details.credits, updated.credits)
        assertEquals(details, details.withDisplayedCapo(null, "Capo 2"))
    }

    @Test
    fun unmarkedSheetCanDisplayAndChangeCapoZero() {
        val details = chordSheetHeadingDetails(emptyList())

        assertEquals(0, details.defaultCapo)
        assertEquals(listOf("Capo 0"), details.withDisplayedCapo(null, "Capo 0").capo)
        assertEquals(listOf("Capo 20"), details.withDisplayedCapo(20, "Capo 20").capo)
    }

    @Test
    fun capoOffsetUsesExplicitZeroOrFallsBackToTheSheet() {
        val details = chordSheetHeadingDetails(listOf(AnnotatedString("Capo 2")))

        assertEquals(2, details.capoOffset(null))
        assertEquals(0, details.capoOffset(0))
        assertEquals(3, details.capoOffset(3))
        assertEquals(20, details.capoOffset(20))
        assertEquals(0, chordSheetHeadingDetails(emptyList()).capoOffset(null))
    }

    @Test
    fun hidingCapoPreservesTuningMeterAndCredits() {
        val details = chordSheetHeadingDetails(listOf("Drop-D, Capo 2", "(¾)Capo 4", "Ada Example").map(::AnnotatedString))
        val hidden = details.withoutCapo()

        assertEquals(listOf("Ada Example", "Drop-D", "(¾)"), hidden.credits.map { it.text })
        assertEquals(emptyList<String>(), hidden.capo)
    }
}
