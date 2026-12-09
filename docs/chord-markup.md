# Chord sheets from Word

SongArchive stores versioned JSON in the existing `songs.chordmarkup` column.
The regular chord button on the public and admin pages and in the Android app
opens valid chord text by default. It uses the existing chord image when the
text is missing, invalid, or disabled. A locally attached image takes priority
on Android. The app detects chord text changes even when the image ZIP is current.

## Heading format

New imports use the existing version 1 format, with the heading stored as
`title`, an optional `comment` string, and `details`:

```json
{
  "version": 1,
  "title": "Morning River",
  "comment": "[A quiet song]",
  "details": ["Ada Example", "Capo 2"],
  "lines": [{"kind": "chords", "runs": [{"text": "Am"}]}]
}
```

The comment appears after the title in gray. Notes within credits or other
details stay in their detail strings. Older Android apps read the title,
details, and chord rows and omit the separate title comment.

To add a comment within a row, set its run's tone to `comment`. The comment
uses the same gray and standard font as the heading comment. Its text is
unaffected by transposition.
The Word importer uses the `Texterklrung` character style for these runs.

```json
{"kind": "chords", "runs": [{"text": "Am  "}, {"text": "(repeat softly)", "tone": "comment"}]}
```

## Generate an import

From the repository root, use Python 3 with `Chants.docx` and `chants.zip`:

```sh
python3 tools/import_chants.py Chants.docx --images chants.zip --image-only > chords.json
python3 tools/import_chants.py Chants.docx --images chants.zip --image-only --format sql > chords.sql
```

The first command exports JSON keyed by song ID for review. The second generates
a MySQL or MariaDB transaction that updates `chordmarkup` on matching song rows.
Apply it to the configured database after reviewing the ID mapping. For example,
with a client configured to connect to the database:

```sh
mysql song_database < chords.sql
```

The archive is used to check image coverage. With `--image-only`, the export
contains songs that have both an image and a Word section. Images with no Word
section are reported on stderr and stay on the image view. Add `--strict-images`
to fail the export if every image must have a Word section. The private ZIP
contains 18 matching sheets and an image-only score for `X004` (La ténèbre).
Omit `--image-only` to include numbered sheets without an image,
including the document's `X` songs. The website serves `X` chord text through the
authenticated admin and VIP views. Omit
`--images` as well to export directly from Word alone.

## Disable chord text for a song

Set `"enabled": false` at the top level of the song's `chordmarkup` JSON to
switch to the image. To restore the text, remove `enabled` or set it to `true`.
For example, run the first statement to disable text for `0478`, or the second
statement to restore it.

```sql
UPDATE songs SET chordmarkup = JSON_SET(chordmarkup, '$.enabled', JSON_EXTRACT('{"enabled":false}', '$.enabled'))
WHERE id = '0478' AND JSON_VALID(chordmarkup);

UPDATE songs SET chordmarkup = JSON_REMOVE(chordmarkup, '$.enabled')
WHERE id = '0478' AND JSON_VALID(chordmarkup);
```

Generated SQL imports preserve an existing `"enabled": false`. On the website,
refresh the song results after editing the flag. Android picks it up on the
next archive sync. Songs with disabled text need an image for the chord button
to be available.

## Update the source

The importer uses paragraph styles for song headings, chord rows, lyrics,
additional text and pitch hints. Leading and interior spaces in the chord and
lyric rows define their alignment. Android bundles Noto Sans Mono for these
rows to preserve the columns when a device uses a custom font. It measures
the chord, lyric, and annotation columns at the rendered font size. A tab
opens the annotation column for pitch hints or repeats. Titles and their
tab-separated details carry credits, references,
and capo information. The viewer places the title on the left, centers credits
in the space between the title and capo, and aligns the capo with the right
edge. It scales the headline separately so it fits on one line. Text styled as
a comment in the title field in Word becomes the separate `comment` string.
Red additional text uses a smaller font than the chords and lyrics, and each
red line shrinks further if needed to fit its row. The viewer adds
space around additional text and between Word paragraphs created with Return.
Lines separated by Shift+Return stay together. The admin chord viewer shows a notice
when an older import lacks the paragraph markers for consecutive lines. To
refresh just songs `0478` and `0611`, generate and apply this SQL file.

```sh
python3 tools/import_chants.py Chants.docx --song 0478 --song 0611 --format sql > chord-spacing.sql
mysql song_database < chord-spacing.sql
```

Use the image-checked command above to refresh the full catalog.

The song body preserves line breaks and underlining. Alternate chords use sky blue.
Right-hand annotations use smaller text, with golden yellow for pitch hints.
The viewer opens the sheet fitted to the available area. Pinch to enlarge it or
shrink it to half the fitted size, and drag to move around the sheet.
On Android, the sheet can be dragged past the screen edges at any zoom level.
On the website, you can also drag with the mouse and use Ctrl plus the mouse
wheel to zoom. With the sheet focused, `+` and `-` change the zoom and `0`
returns to the fitted size.

Tap the text chord sheet to hide the controls, right-hand annotations, credits,
capo information, and comments in the title and rows. Rows containing only
comments or asides collapse and the sheet refits to the freed space.
Tap again to restore them. On the website, Enter or Space also works when the
sheet has keyboard focus.

Phone-sized views use smaller side and bottom margins to give the sheet more
room. Wide sheets use landscape. Browsers and Android windows that stay in portrait
rotate the sheet within the viewer. Android fits the initial view to the
available width inside the safe area and keeps very wide sheets readable at a
minimum text size. Taller sheets start at the top and can be panned vertically.
Trailing spaces in chord and lyric rows do not count toward the fitted width.
The viewer controls avoid display cutouts. Zooming and panning can use the full screen.
When a wide sheet has spare height, the viewer uses some of it between a lyric
line and the next chord line.
Long or dense sheets can scroll at the fitted size, with the chord and lyric
rows moving together.

For command-line imports, `tools/chant-variants.json` maps repeated Word headings
to database IDs in **document order**. This order differs from the filename order
for `0159` and `0187`. The second `0484` arrangement has no assigned ID and
`06xx` is a placeholder, so the importer reports and skips them. Update the map
when arrangements are added or reordered. A mismatch in the number of mapped
arrangements stops the export.

## Transpose a chord sheet

On the web and Android, the inner arrows move by one semitone in the text chord
viewer. The outer double chevrons move down or up a perfect fifth (seven
semitones). The displayed amount wraps by octaves, so a fifth up from zero
shows `-5` and a fifth down shows `+5`.
The setting cycles between `-5` and `+6` and starts at `0` each time you open
a song. At `0`, the viewer uses the original chord spellings. At other settings,
it counts sharps and flats from the initial spellings `C#`, `Eb`, `F#`, `G#`
and `Bb`, including slash-chord bass notes. The entire sheet uses whichever
spelling occurs more often, with sharps winning ties. Accidentals in chord
qualities such as `b5` keep their meaning and spelling. The viewer treats both
`B` and `H` as B natural.

The viewer adjusts the spacing between chord symbols to keep them aligned with
the lyrics. Where a wider symbol needs more room, it shifts the following chord
and inserts the same number of columns in the corresponding lyric lines. Inside
a word, the first added column is a hyphen and any further columns are spaces.
Transposition applies to the displayed sheet. Audio plays in its recorded key.

For instrumental chords, set `"alignLyrics": false` on the chord row:

```json
{"kind": "chords", "alignLyrics": false, "runs": [{"text": "F C G"}]}
```

The row still transposes and makes room for longer chords within its own line.
It shares no spacing adjustments with the lyrics or neighboring chord rows.
In Word, use a paragraph style named `AkkordeInstrumental` for these rows.
You can base this style on the regular `Akkorde` style.

## Release the public website and Android app

Deploy the updated `web/` files together so the public viewer and editor can
load the shared renderer. Keep Apache Basic Auth enabled for `/admin/` and
`/vip/`.
The website uses the existing `chordmarkup` data as soon as the files are
deployed. Publish the updated Android build so users can fetch the sheets
through the regular archive update.

## Edit a song’s chord markup on the website

Open **Edit Song** in the admin page. Change the JSON in **Chord markup (JSON)**
and check the live landscape preview. The form opens first and loads the
preview when it comes into view or you edit the markup. On a narrow screen, the
preview appears below the editor. Use **Save** to apply the draft or clear the
field and save to remove the sheet.

**Extract from Chants.docx** looks for a single Word heading that starts with
the current song’s ID. Include any leading zeroes and suffix, such as `0159a`.
If that ID appears twice, give the arrangements distinct IDs in Word before
extracting. Extraction preserves `"enabled": false` from the current draft.
Review the preview and save when ready.

Deploy the contents of `web/` to the site’s document root, including
`.htaccess` and `admin/chord-import/import_chants.py`. Place `Chants.docx` at
the site root. The PHP worker needs Python 3 on its PATH, `proc_open`,
read access to the document and importer, and a writable PHP temporary directory.
Extraction errors in the editor show the song ID, paths used by PHP, exit status,
output byte counts, and the end of Python’s error output. If Python reports exit
status 120, check free space and write access in the reported temporary directory.
To test a source document directly from the website root, run
`python3 -u -X utf8 admin/chord-import/import_chants.py Chants.docx --exact-id --song 0090`
with the relevant song ID.
Keep Apache Basic Auth on `/admin/`. Before placing `Chants.docx` in the
document root, verify that Apache denies direct downloads of it. The supplied
`.htaccess` rule also blocks direct downloads of the importer script.
Configure the same rule in the virtual host if Apache ignores
`.htaccess`.
