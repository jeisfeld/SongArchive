# Behavior and data contracts

## Website

| Workflow | Entry points and behavior |
| --- | --- |
| Browse and search | Public `web/index.html` and admin `web/admin/index.html` use `web/js/songbook.js`. An empty input loads the default list. A shared URL can set `?q=…`. Public shuffle sends the special query `@@shuffle@@`. |
| Query handling | `web/search.php` accepts a query in the URL. Text search matches catalog fields and ranks title, lyrics, and keyword results. Exact ID lookup returns lyrics and grouped meanings. A list of IDs separated by spaces, pipes, commas, or semicolons returns the requested songs in first-occurrence order. |
| Visibility | Public browsing, text search, and shuffle filter out IDs starting with `X` or `Y`. The admin listing requests expanded results. The Basic Auth-protected `/vip/` route sets a PHP session flag and redirects to the public page with the supplied query. Exact ID lookup uses its own query path. |
| Song viewers and player | The lyrics popup fetches full song details and can show linked meanings. In landscape, the popup centers the lyrics and fits their font size and line spacing to the viewport, including the space beneath the auto-hiding controls. In portrait, it increases the font size when the longest line leaves room across the width, then reduces line spacing if the lyrics are taller than the viewport. Long lyrics remain scrollable at that font size, and the size and spacing controls can override the fit. On mobile, the popup uses short lyrics in landscape when available. The chord button on both the public and admin pages opens valid chord text by default. It falls back to the image in `/img/songs/` when the text is missing, invalid, or [disabled for the song](chord-markup.md#disable-chord-text-for-a-song). Chord text starts fitted to the viewport and supports zoom and panning. The text heading fits one line and preserves the gray comments marked in Word. Red notes use smaller type, each fit one line, and have extra space at Word paragraph boundaries. The admin chord viewer identifies older imports that lack those boundaries. The player streams from `/audio/songs/`, can cycle through two recordings, and keeps the active song visible when search results change. |
| Admin editing | `web/js/songadmin.js` opens the PHP add and edit forms in an iframe. Successful add, edit, and delete actions notify the parent page so it refreshes the listing. The editor can clone a song, manage its meaning links, and [edit or extract chord markup](chord-markup.md#edit-a-songs-chord-markup-on-the-website) with a live landscape preview. `web/admin/addsong_external.php` accepts the Android upload form for `Y` IDs. |

The hosted site relies on Apache directory-level Basic Auth for `/admin/` and `/vip/`. It uses local password files and an untracked `web/db_config.php` that supplies a `mysqli` connection as `$conn`. PHP needs `mysqli` for the database and `ZipArchive` to generate the chord download. Media files and database contents live outside this checkout. The local test stack supplies its own Apache configuration and a minimal schema for the tested endpoints.

## Android

| Area | Entry points and behavior |
| --- | --- |
| Song list and search | `ui/MainActivity.kt` and `ui/SongTable.kt` render the archive. `db/SongViewModel.kt` normalizes queries and stored text. `db/SongDao.kt` owns filtering, ranking, and default order. Normalization covers diacritics, sharp S, apostrophe variants, and line breaks. |
| Local songs and viewers | The app can create or clone an editable song with a `Y` ID and attach a selected document as a chord sheet. `util/LocalTabUtils.kt` stores selected document URIs as `local_uri:<uri>`. The lyrics and chords viewers read from Room, stored images, or a selected local document. The chords viewer prefers valid, enabled text over a downloaded image and gives a locally attached image priority. Text sheets fit around display cutouts and support pinch zoom and panning. Wide sheets request landscape, with in-view rotation when the window stays in portrait. |
| Favorites | `db/FavoriteListViewModel.kt` and `db/FavoriteListDao.kt` maintain lists and per-list entries. A custom title and a position belong to the entry, so the original song can appear under different titles in different lists. The Nearby import accepts entry metadata and an older comma-separated song ID payload. |
| Audio and Nearby | `audio/AudioPlayerService.kt` plays the downloaded recording when available and otherwise streams it. `network/NearbyConnectionHandler.kt` handles server and client modes, display commands, and favorite-list sharing. See [Android 17 upgrade notes](android-17-upgrade.md) for the permission flow. |
| Database upgrades | `db/AppDatabase.kt` registers migrations from version 11 through version 19. Version 17 adds nullable `chordmarkup`. Versions 18 and 19 add the chord text and fallback image revisions to app metadata. Preserve upgrade paths when the schema changes, especially for favorite entries and local songs. |

Android source paths in the table are relative to `app/src/main/java/de/jeisfeld/songarchive/`.

## Sync across the web and Android

- `/admin/download_data.php` returns `songs`, `meanings`, and `song_meanings`. IDs for songs are strings and can have leading zeros, a letter suffix, or a prefix. Meaning IDs may arrive as numeric strings. `app/…/sync/ApiService.kt` and `RemoteMetadata.kt` define the Android caller and JSON models.
- Standard sync excludes `X` songs and their meaning links. When the optional companion is verified, the Android request includes `user=private`. Many lyrics and media fields are nullable, including `lyrics_short`, `lyrics_paged`, `chordmarkup`, and the recording filenames.
- Android refreshes downloaded songs and meanings in Room, keeps local `Y` rows during the clear step, and restores saved favorite entries whose songs still exist. Changes here should be checked with a local song, a retained downloaded song, and a downloaded song removed from the server.
- `/admin/check_update.php` returns the tab count and chord ZIP size, either of which can be unavailable. The app downloads chord images through `/admin/download_chords.php` and streams recordings individually.
- The updated Android app requires the fallback manifest from the updated server. It requests `fallback_chords=1` with catalog and update requests. The catalog includes the fallback JPG filenames and a revision based on their names and contents. Android downloads `chord-fallbacks.zip` from `/admin/download_chord_fallbacks.php` when that revision changes or an expected image is missing during sync. The ZIP includes existing JPGs for songs with missing, disabled, or invalid chord markup in the selected catalog. Locally referenced images already on the device are retained. Older clients continue to use `/admin/download_chords.php` and the full `chords.zip`.
- A chord text revision change can update the catalog on its own. Android validates and installs a new image ZIP before publishing the refreshed catalog. The legacy update check also offers synchronization when its cached full ZIP is missing.

## Offline audio

In Android Settings, open **Offline audio** and enable **Keep songs available offline**. Downloads default to Wi-Fi only, and **Any connection** also permits mobile data. Android queues a sync immediately after enabling the feature and checks periodically in the background. **Sync now** queues another check using the same network preference. Settings shows the local file count and size, progress, and the last successful sync.

The authenticated `/admin/audio_manifest.php` endpoint lists available recordings from both filename fields in the selected catalog. It follows the same `user=private` scope as catalog sync. Each unique filename has a byte count, modification timestamp, and version timestamp. Android downloads missing or changed recordings from the existing `/audio/songs/` path and publishes each complete file atomically. Completed downloads are reused when work resumes. A missing manifest entry never removes an existing download. Deploy the manifest endpoint before enabling offline audio in the app.

Turning sync off keeps recordings available. **Delete downloaded audio** requires confirmation, turns sync off if needed, and clears local recordings. Downloaded recordings are stored in private app storage and excluded from Android backup.

## Nearby message format

Connected devices exchange UTF-8 JSON with a `command` string and a `params` object. Parameter values are strings and the sender omits null values. Song display commands can carry a `songId`, a `style`, and optional `lyrics` and `lyricsShort` strings. `DISPLAY_SONG` and `DISPLAY_CHORDS` can also carry a `chordmarkup` string. Older receivers read the existing fields and use their local chord sheets. Updated chord receivers prefer valid, enabled received markup, even for a song missing from their catalog. They use the local sheet or image if received markup is missing, invalid, or disabled. The sender omits the optional markup if the encoded message would exceed Nearby’s byte limit. A blank display uses `DISPLAY_TEXT` with style `REMOTE_BLACK`.

A favorite-list message includes `name`, comma-separated `songIds`, and a string `sorted` flag. When present, `entries` is a JSON array encoded as a string and can carry positions and custom titles. The recipient also accepts older messages that omit `entries` and `sorted`.
