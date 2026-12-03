package de.jeisfeld.songarchive.ui

import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.buildAnnotatedString

private val chordNames = listOf("C", "C#", "D", "Eb", "E", "F", "F#", "G", "G#", "A", "Bb", "B")
private val sharpSpellings = mapOf("Eb" to "D#", "Bb" to "A#")
private val flatSpellings = mapOf("C#" to "Db", "F#" to "Gb", "G#" to "Ab")
private val chordRootPitches = mapOf('C' to 0, 'D' to 2, 'E' to 4, 'F' to 5, 'G' to 7, 'A' to 9, 'B' to 11, 'H' to 11)
private val chordRootPattern = Regex(
    """(^|[\[(/:.,…→–-])([A-H])([#b♯♭]?)(?=(?:maj|min|sus|add|dim|aug|omit|no|[mM°ºøØΔ∆0-9+#b♯♭])*(?:$|[\[\]()/,:.…→–-]))"""
)
private val chordTokens = Regex("""[^\s\p{Z}\x00]+""")
private val chordRowTokens = Regex("""\x00+|[^\s\p{Z}\x00]+""")
private const val commentColumn = '\u0000'
private val lyricWordEnd = Regex("""[\p{L}\p{M}]\z""")
private val lyricWordStart = Regex("""^\p{L}""")

private fun AnnotatedString.chordTextForMatching(): String {
    val comments = getStringAnnotations(chordLineCommentTag, 0, length)
    if (comments.isEmpty()) return text
    // Reserve the comment's columns without interpreting its text as chords.
    val characters = text.toCharArray()
    for (comment in comments) characters.fill(commentColumn, comment.start, comment.end)
    return characters.concatToString()
}

internal fun cycleChordTranspose(value: Int, step: Int): Int =
    (value + step + 5).mod(12) - 5

internal fun ChordSheet.transpose(semitones: Int): ChordSheet {
    if (semitones == 0) return this
    val accidentalBalance = lines.asSequence().filter { it.kind == "chords" }
        .flatMap { chordTokens.findAll(it.text.chordTextForMatching()) }
        .flatMap { chordRootPattern.findAll(it.value) }
        .fold(0) { balance, root ->
            when (root.transposedChordName(semitones)) {
                in flatSpellings -> balance + 1
                in sharpSpellings -> balance - 1
                else -> balance
            }
        }
    val spellings = if (accidentalBalance >= 0) sharpSpellings else flatSpellings
    val transposedLines = lines.toMutableList()
    var start = 0
    while (start < lines.size) {
        if (lines[start].kind != "chords") {
            start++
            continue
        }
        var end = start
        while (lines.getOrNull(end)?.kind == "chords") end++
        val chordRows = lines.subList(start, end).map { line ->
            var previousEnd = -1
            chordRowTokens.findAll(line.text.chordTextForMatching()).map { match ->
                val edits = chordRootPattern.findAll(match.value).map { root ->
                    val from = match.range.first + root.range.first + root.groupValues[1].length
                    val name = root.transposedChordName(semitones)
                    ChordTextEdit(from, from + 1 + root.groupValues[3].length, spellings[name] ?: name)
                }.toList()
                val token = ChordToken(
                    match.range.first, match.range.last + 1,
                    minGap = if (match.range.first == previousEnd) 0 else 1,
                    edits = edits
                )
                previousEnd = token.end
                token
            }.toList()
        }
        val lyricInsertions = alignChordColumns(chordRows.filterIndexed { index, _ ->
            lines[start + index].alignLyrics
        })
        chordRows.forEachIndexed { index, tokens ->
            val line = lines[start + index]
            if (!line.alignLyrics) alignChordColumns(listOf(tokens))
            transposedLines[start + index] = line.copy(text = line.text.applyEdits(chordRowEdits(tokens, line.text.length)))
        }
        while (lines.getOrNull(end)?.kind == "lyrics") {
            val line = lines[end]
            val text = line.text.chordTextForMatching()
            val edits = lyricInsertions.filter { it.start < text.length && text[it.start] != commentColumn }
                .map { edit ->
                    if (lyricWordEnd.containsMatchIn(text.substring(0, edit.start)) &&
                        lyricWordStart.containsMatchIn(text.substring(edit.start))
                    ) {
                        edit.copy(text = "-" + edit.text.drop(1))
                    } else {
                        edit
                    }
                }
            transposedLines[end] = line.copy(text = line.text.applyEdits(edits))
            end++
        }
        start = end
    }
    return copy(lines = transposedLines)
}

private fun MatchResult.transposedChordName(semitones: Int): String {
    val offset = when (groupValues[3]) {
        "#", "♯" -> 1
        "b", "♭" -> -1
        else -> 0
    }
    val pitch = chordRootPitches.getValue(groupValues[2].single()) + offset + semitones
    return chordNames[Math.floorMod(pitch, 12)]
}

private data class ChordTextEdit(val start: Int, val end: Int, val text: String)

private class ChordToken(val start: Int, val end: Int, val minGap: Int, val edits: List<ChordTextEdit>) {
    val length = end - start + edits.sumOf { it.text.length - (it.end - it.start) }
    var column = start
}

private fun alignChordColumns(rows: List<List<ChordToken>>): List<ChordTextEdit> {
    val columns = sortedMapOf<Int, MutableList<Pair<Int, ChordToken>>>()
    rows.forEachIndexed { index, tokens ->
        for (token in tokens) columns.getOrPut(token.start) { mutableListOf() }.add(index to token)
    }
    val previousEnds = IntArray(rows.size) { -1 }
    val insertions = mutableListOf<ChordTextEdit>()
    var added = 0
    // Extra columns are shared by alternate chord rows and the corresponding lyric lines.
    for ((column, entries) in columns) {
        val extra = entries.maxOf { (row, token) -> previousEnds[row] + token.minGap - column - added }.coerceAtLeast(0)
        if (extra > 0) {
            insertions.add(ChordTextEdit(column, column, " ".repeat(extra)))
            added += extra
        }
        for ((row, token) in entries) {
            token.column = column + added
            previousEnds[row] = token.column + token.length
        }
    }
    return insertions
}

private fun chordRowEdits(tokens: List<ChordToken>, textLength: Int): List<ChordTextEdit> = buildList {
    var originalEnd = 0
    var transposedEnd = 0
    for (token in tokens) {
        val gap = token.column - transposedEnd
        if (gap != token.start - originalEnd) {
            add(ChordTextEdit(originalEnd, token.start, " ".repeat(gap)))
        }
        addAll(token.edits)
        originalEnd = token.end
        transposedEnd = token.column + token.length
    }
    val last = tokens.lastOrNull()
    if (last != null) {
        val width = textLength + last.column - last.start
        val trailingGap = (width - transposedEnd).coerceAtLeast(0)
        if (trailingGap != textLength - originalEnd) {
            add(ChordTextEdit(originalEnd, textLength, " ".repeat(trailingGap)))
        }
    }
}

private fun AnnotatedString.applyEdits(edits: List<ChordTextEdit>): AnnotatedString {
    if (edits.isEmpty()) return this
    val original = this
    return buildAnnotatedString {
        var position = 0
        for (edit in edits) {
            append(original, position, edit.start)
            val start = length
            append(edit.text)
            if (edit.text.isNotBlank()) {
                original.spanStyles.filter { edit.start in it.start until it.end }.forEach {
                    addStyle(it.item, start, length)
                }
            }
            position = edit.end
        }
        append(original, position, original.length)
    }
}
