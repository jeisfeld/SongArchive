package de.jeisfeld.songarchive.ui

import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withStyle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

class ChordTransposeTest {
    @Test
    fun canonicalNotesTransposeRootsAndBassWhileKeepingChordQualities() {
        val sheet = sheet(line("chords", "Bb Fmaj7/E [Gb] E♭m7/B♭ G6/9 (Original: Am-F-C-G)"))

        assertEquals(
            "B  F#maj7/F [G]  Em7/B   G#6/9 (Original: A#m-F#-C#-G#)",
            sheet.transpose(1).lines.single().text.text
        )
        assertSame(sheet, sheet.transpose(0))
        assertEquals("Bb", sheet(line("chords", "B")).transpose(-1).lines.single().text.text)
    }

    @Test
    fun choosesOneSpellingAcrossTheSheetAndUsesSharpsForATie() {
        val sharpMajority = sheet(line("chords", "C D F")).transpose(1)
        assertEquals("C# D# F#", sharpMajority.lines.single().text.text)

        val flatMajority = sheet(line("chords", "A C"), line("lyrics", "la"), line("chords", "D")).transpose(1)
        assertEquals(listOf("Bb Db", "la", "Eb"), flatMajority.lines.map { it.text.text })

        val tie = sheet(line("chords", "Fmaj7b5/D"), line("note", "Bb Bb")).transpose(1)
        assertEquals("F#maj7b5/D#", tie.lines.first().text.text)
        assertEquals("Bb Bb", tie.lines.last().text.text)
    }

    @Test
    fun markedCommentsKeepTheirTextAndDoNotVoteOnAccidentalSpelling() {
        val chords = buildAnnotatedString {
            append("A ")
            pushStringAnnotation(chordLineCommentTag, "")
            append("[F F F F]")
            pop()
            append(" C")
        }
        val transposed = sheet(line("chords", "").copy(text = chords), line("chords", "D")).transpose(1)
        val result = transposed.lines

        assertEquals("Bb [F F F F] Db", result.first().text.text)
        assertEquals("Eb", result.last().text.text)
        val comment = result.first().text.getStringAnnotations(chordLineCommentTag, 0, result.first().text.length).single()
        assertEquals("[F F F F]", result.first().text.text.substring(comment.start, comment.end))
        assertEquals(listOf("Bb  Db", "Eb"), transposed.forFocusMode().lines.map { it.text.text })
    }

    @Test
    fun focusModeRemovesRowsWithOnlyHiddenContentAndKeepsIntentionalBlankRows() {
        val commentOnly = line("note", "").copy(text = buildAnnotatedString {
            append("  ")
            pushStringAnnotation(chordLineCommentTag, "")
            append("Comment-only row")
            pop()
        })
        val blank = line("lyrics", "  ")
        val chords = line("chords", "Am").copy(aside = "Repeat")
        val asideOnly = blank.copy(aside = "Sing softly")
        val commentAndAside = commentOnly.copy(aside = "Then repeat")
        val original = sheet(chords, commentOnly, asideOnly, commentAndAside, blank)

        assertEquals(listOf(chords.copy(aside = ""), blank), original.forFocusMode().lines)
        assertEquals(listOf(chords, commentOnly, asideOnly, commentAndAside, blank), original.lines)
        assertEquals(emptyList<ChordSheetLine>(), sheet(asideOnly, commentAndAside).forFocusMode().lines)
    }

    @Test
    fun growingChordsShareExtraColumnsWithAlternateChordsAndEveryFollowingLyric() {
        val underlined = buildAnnotatedString {
            append("la la ")
            withStyle(SpanStyle(textDecoration = TextDecoration.Underline)) { append("la") }
        }
        val note = line("note", "Fmaj7/E")
        val pitch = line("pitch", "F C")
        val chords = line("chords", "F  G C").copy(aside = "F", asideTone = "pitch")
        val result = sheet(
            chords, line("chords", "A  B D"), line("lyrics", "").copy(text = underlined),
            line("lyrics", "do do do"), note, pitch
        ).transpose(1).lines

        assertEquals(listOf("F# G# C#", "A# C  D#", "la la  la", "do do  do", "Fmaj7/E", "F C"),
            result.map { it.text.text })
        val underline = result[2].text.spanStyles.single()
        assertEquals(7, underline.start)
        assertEquals(9, underline.end)
        assertEquals(TextDecoration.Underline, underline.item.textDecoration)
        assertEquals("F", result.first().aside)
        assertSame(note, result[4])
        assertSame(pitch, result[5])
    }

    @Test
    fun instrumentalChordsTransposeWithoutShiftingOtherRows() {
        val instrumental = line("chords", "F/C G").copy(alignLyrics = false)
        val vocalChords = line("chords", "Fm G")
        val lyrics = line("lyrics", "sisters")
        val result = sheet(instrumental, lyrics, vocalChords, instrumental, lyrics).transpose(1).lines

        assertEquals(
            listOf("F#/C# G#", "sisters", "F#m G#", "F#/C# G#", "sis-ters"),
            result.map { it.text.text }
        )
    }

    @Test
    fun insertsOneHyphenBeforeAnyExtraSpacesInsideALyricWord() {
        val result = sheet(
            line("chords", "Fm G"),
            line("lyrics", "sisters"),
            line("lyrics", "sis ters"),
            line("lyrics", "sis-ters"),
            line("lyrics", "si\u0301sters"),
            line("chords", "F/C G"),
            line("lyrics", " sisters")
        ).transpose(1).lines

        assertEquals(
            listOf("F#m G#", "sis-ters", "sis  ters", "sis -ters", "si\u0301-sters", "F#/C# G#", " sis- ters"),
            result.map { it.text.text }
        )
    }

    @Test
    fun transposeControlsWrapInBothDirections() {
        assertEquals(-5, cycleChordTranspose(6, 1))
        assertEquals(6, cycleChordTranspose(-5, -1))
        assertEquals(0, cycleChordTranspose(1, -1))
    }

    @Test
    fun fifthStepsVisitAllKeysAndWrapWithoutLosingTheInterval() {
        assertEquals(5, cycleChordTranspose(0, -7))
        assertEquals(-3, cycleChordTranspose(4, -7))
        assertEquals(1, cycleChordTranspose(6, 7))
        val offsets = generateSequence(0) { cycleChordTranspose(it, 7) }.take(13).toList()
        assertEquals(((-5)..6).toSet(), offsets.take(12).toSet())
        assertEquals(0, offsets.last())
        for (offset in offsets) {
            assertEquals(offset, cycleChordTranspose(cycleChordTranspose(offset, 7), -7))
        }

        val song = sheet(line("chords", "Cmaj7/E"), line("lyrics", "Sing here"))
        val transposed = song.transpose(cycleChordTranspose(0, 7))
        assertEquals(listOf("Gmaj7/B", "Sing here"), transposed.lines.map { it.text.text })
    }

    private fun line(kind: String, text: String) = ChordSheetLine(kind, AnnotatedString(text), "", "", null)

    private fun sheet(vararg lines: ChordSheetLine) = ChordSheet(
        AnnotatedString("Rehearsal"), ChordSheetHeadingDetails(emptyList(), emptyList()), lines.toList()
    )
}
