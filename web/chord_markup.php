<?php
function viewableChordMarkup(?string $markup): ?string {
	$sheet = $markup === null ? null : json_decode ( $markup );
	return ($sheet->enabled ?? null) !== false && validChordSheet ( $sheet ) ? $markup : null;
}

function validChordSheet($sheet): bool {
	if (! in_array ( $sheet->version ?? null, [1, 1.0], true )
			|| ! is_string ( $sheet->title ?? null ) || ! is_array ( $sheet->details ?? null ) || ! is_array ( $sheet->lines ?? null )) {
		return false;
	}
	foreach ( $sheet->details as $detail ) {
		if (! is_string ( $detail )) {
			return false;
		}
	}
	$hasChords = false;
	foreach ( $sheet->lines as $line ) {
		$kind = $line->kind ?? null;
		$aside = $line->aside ?? '';
		if (! in_array ( $kind, ['chords', 'lyrics', 'note', 'pitch'], true ) || ! is_array ( $line->runs ?? null ) || ! is_string ( $aside )) {
			return false;
		}
		$hasText = trim ( $aside ) !== '';
		foreach ( $line->runs as $run ) {
			if (! is_string ( $run->text ?? null )) {
				return false;
			}
			$hasText = $hasText || trim ( $run->text ) !== '';
		}
		$hasChords = $hasChords || ($kind === 'chords' && $hasText);
	}
	return $hasChords;
}

// Keep the version 1 fields that older apps use and move styled title comments to their own field.
function compactChordHeading(object $sheet): object {
	if (! property_exists ( $sheet, 'headingRuns' )) {
		return $sheet;
	}

	$title = $sheet->title;
	$comment = is_string ( $sheet->comment ?? null ) ? $sheet->comment : null;
	$runs = is_array ( $sheet->headingRuns ) ? ($sheet->headingRuns[0] ?? null) : null;
	if (is_array ( $runs )) {
		$fullTitle = '';
		$titleParts = '';
		$comments = [];
		foreach ($runs as $run) {
			if (! is_string ( $run->text ?? null )) {
				$fullTitle = null;
				break;
			}
			$fullTitle .= $run->text;
			if (($run->tone ?? null) === 'comment') {
				$comments[] = $run->text;
			} else {
				$titleParts .= $run->text;
			}
		}
		if ($fullTitle === $title && $comments !== []) {
			$plainTitle = trim ( preg_replace ( '/\s+/u', ' ', $titleParts ) );
			$titleComment = trim ( preg_replace ( '/\s+/u', ' ', implode ( ' ', $comments ) ) );
			if ($plainTitle !== '' && $titleComment !== '') {
				$title = $plainTitle;
				$comment ??= $titleComment;
			}
		}
	}

	$fields = (array) $sheet;
	unset ( $fields['headingRuns'], $fields['comment'] );
	$heading = ['version' => $sheet->version, 'title' => $title];
	if ($comment !== null) {
		$heading['comment'] = $comment;
	}
	return (object) ($heading + ['details' => $sheet->details] + $fields);
}

// Both queries supply songs in ID order. Ignore rows without chord markup.
function chordMarkupRevision(iterable $songs): string {
	$hash = hash_init ( 'sha256' );
	foreach ( $songs as $song ) {
		$markup = trim ( $song ['chordmarkup'] ?? '' );
		if ($markup !== '') {
			hash_update ( $hash, $song ['id'] . "\0" . $markup . "\0" );
		}
	}
	return hash_final ( $hash );
}
