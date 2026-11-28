const chordNames = ["C", "C#", "D", "Eb", "E", "F", "F#", "G", "G#", "A", "Bb", "B"];
const chordRootPitches = { C: 0, D: 2, E: 4, F: 5, G: 7, A: 9, B: 11, H: 11 };
const chordRootPattern = /(^|[\[(/:.,…→–-])([A-H])([#b♯♭]?)(?=(?:maj|min|sus|add|dim|aug|omit|no|[mM°ºøØΔ∆0-9+#b♯♭])*($|[\[\]()/,:.…→–-]))/gu;

function cycleChordTranspose(value, step) {
	const next = value + step;
	return next > 6 ? -5 : next < -5 ? 6 : next;
}

function transposeChordSheet(sheet, semitones) {
	if (semitones === 0) return sheet;
	const lines = sheet.lines.slice();
	for (let start = 0; start < lines.length;) {
		if (lines[start].kind !== "chords") {
			start++;
			continue;
		}
		let end = start;
		while (lines[end]?.kind === "chords") end++;

		const rows = lines.slice(start, end).map(line => {
			const text = line.runs.map(run => run.text).join("");
			const tokens = Array.from(text.matchAll(/\S+/gu), match => {
				const edits = Array.from(match[0].matchAll(chordRootPattern), root => {
					const from = match.index + root.index + root[1].length;
					const accidental = root[3];
					const offset = !accidental ? 0 : accidental === "#" || accidental === "♯" ? 1 : -1;
					const pitch = chordRootPitches[root[2]] + offset + semitones;
					return { start: from, end: from + 1 + accidental.length, text: chordNames[(pitch + 12) % 12] };
				});
				return {
					start: match.index,
					end: match.index + match[0].length,
					length: match[0].length + edits.reduce((sum, edit) => sum + edit.text.length - (edit.end - edit.start), 0),
					edits
				};
			});
			return { line, text, tokens, end: -1 };
		});

		// Share additional columns across alternate chord rows and every lyric row below them.
		const columns = new Map();
		for (const row of rows) {
			for (const token of row.tokens) {
				if (!columns.has(token.start)) columns.set(token.start, []);
				columns.get(token.start).push({ row, token });
			}
		}
		const insertions = [];
		let added = 0;
		for (const [column, entries] of [...columns].sort(([a], [b]) => a - b)) {
			const extra = Math.max(0, ...entries.map(({ row }) => row.end + 1 - column - added));
			if (extra > 0) {
				insertions.push({ start: column, end: column, text: " ".repeat(extra) });
				added += extra;
			}
			for (const { row, token } of entries) {
				token.column = column + added;
				row.end = token.column + token.length;
			}
		}

		rows.forEach(({ line, text, tokens }, index) => {
			const edits = [];
			let originalEnd = 0;
			let transposedEnd = 0;
			for (const token of tokens) {
				const gap = token.column - transposedEnd;
				if (gap !== token.start - originalEnd) {
					edits.push({ start: originalEnd, end: token.start, text: " ".repeat(gap) });
				}
				edits.push(...token.edits);
				originalEnd = token.end;
				transposedEnd = token.column + token.length;
			}
			const last = tokens.at(-1);
			if (last) {
				const width = text.length + last.column - last.start;
				const trailingGap = Math.max(0, width - transposedEnd);
				if (trailingGap !== text.length - originalEnd) {
					edits.push({ start: originalEnd, end: text.length, text: " ".repeat(trailingGap) });
				}
			}
			lines[start + index] = { ...line, runs: editChordRuns(line.runs, edits) };
		});

		while (lines[end]?.kind === "lyrics") {
			const line = lines[end];
			const length = line.runs.reduce((sum, run) => sum + run.text.length, 0);
			lines[end++] = { ...line, runs: editChordRuns(line.runs, insertions.filter(edit => edit.start < length)) };
		}
		start = end;
	}
	return { ...sheet, lines };
}

function editChordRuns(runs, edits) {
	if (!edits.length) return runs;
	const result = [];
	let index = 0;
	let offset = 0;
	let position = 0;

	function advance(to, copy) {
		while (index < runs.length) {
			const run = runs[index];
			const end = offset + run.text.length;
			if (copy && position < Math.min(to, end)) {
				result.push({ ...run, text: run.text.slice(position - offset, to - offset) });
			}
			position = Math.min(to, end);
			if (to < end) return;
			index++;
			offset = end;
		}
	}

	for (const edit of edits) {
		advance(edit.start, true);
		if (edit.text) {
			result.push(edit.text.trim() ? { ...runs[index], text: edit.text } : { text: edit.text });
		}
		advance(edit.end, false);
	}
	advance(Infinity, true);
	return result;
}
