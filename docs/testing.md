# Testing

Run commands from the repository root. The automated suites use synthetic data and require no production account or song catalog.

## Android

```sh
# Fast JVM tests and both debug APK builds
./gradlew :app:testDebugUnitTest :app:assembleDebug :songarchivexplugin:assembleDebug

# Room and Compose UI tests with an API 26+ Android device or emulator connected
./gradlew :app:connectedDebugAndroidTest
```

JVM tests cover the Nearby permission matrix and message formats, local chord URI storage, decoding the archive sync payload, and favorite row placement while dragging across rows of different heights. The Room tests exercise the real DAO queries for ranking and default song order, preserve local songs and their favorite entries during the catalog clear step, and verify favorite order, per-list titles, and chord settings. Compose tests cover editing favorite chord settings, displaying a shared capo, adding the capo to the transposition in **Chords (no capo)** mode, and dragging the last favorite row to the top across several screens. To compile the instrumentation APK without a device, run `./gradlew :app:assembleDebugAndroidTest`.

The JVM HTML report is at `app/build/reports/tests/testDebugUnitTest/index.html`. Gradle writes instrumentation results under `app/build/outputs/androidTest-results/connected/` and the report under `app/build/reports/androidTests/connected/`.

### Companion installation order

On a clean emulator with both debug APKs and the instrumentation APK built, install the archive and its test APK first. The following test uses the real provider without contacting the archive server.

```sh
adb install app/build/outputs/apk/debug/app-debug.apk
adb install app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
test_class=de.jeisfeld.songarchive.sync.PrivateSongAccessTest
runner=de.jeisfeld.songarchive.test/androidx.test.runner.AndroidJUnitRunner
adb shell am instrument -w -e class "$test_class" -e pluginInstalled false "$runner"
adb install songarchivexplugin/build/outputs/apk/debug/songarchivexplugin-debug.apk
adb shell am instrument -w -e class "$test_class" -e pluginInstalled true "$runner"
```

Repeat on a clean emulator with the companion installed first and run the final check. The provider test skips when the expected installation state is unspecified. The separate `SongSynchronizationTest` simulates installation and removal during the same session using a local archive fixture.

## Android release

Build the R8-optimized release bundle with `./gradlew :app:bundleRelease`. Keep the matching `app/build/outputs/mapping/release/mapping.txt` for crash reports. Use the release upload key to sign the bundle and test it on the Play internal track. On the optimized build, check archive sync, offline audio after an app update, Nearby sharing with an older build, and camera OCR with the configured service. Review the bundle’s DEX optimization metrics in Play Console before rollout.

Release bundles omit the unused AndroidX `libandroidx.graphics.path.so` library. The release build fails if R8 still finds reachable `androidx.graphics.path` classes, so a dependency change cannot silently leave those classes without their native library. Debug builds retain the dependency as published. To verify the release packaging, list the AAB contents and check that they contain no `base/lib/<abi>/libandroidx.graphics.path.so` entries. Gradle collects native function symbols for any other native libraries that provide them. [Android native symbols guide](https://developer.android.com/build/include-native-symbols)

## Web

Use Docker with Compose v2, Node.js 20 or newer, and npm. Playwright runs real PHP requests and Chromium UI flows against a local Apache server. MariaDB is preloaded with the synthetic schema and seed data in `tests/web/fixture.sql`.

```sh
npm --prefix tests/web ci
npm --prefix tests/web exec -- playwright install chromium
docker compose -f tests/web/compose.yaml up --build --wait
npm --prefix tests/web test
docker compose -f tests/web/compose.yaml down
```

On Linux, Playwright's `install --with-deps chromium` can also install missing system libraries. Set `PLAYWRIGHT_CHROMIUM_EXECUTABLE` to use an existing local Chromium. Set `SONGARCHIVE_TEST_PORT` in the shell to change the port for both Compose and Playwright.

The suite covers the web app manifest and icons, text and ID search, browse and shuffle, shared song links, lyrics and meanings, lyric paging on public and admin pages, chord viewing, audio controls, the VIP session, sync JSON, serving a seeded chord ZIP, admin add/edit/delete, and the Android upload endpoint. The audio controls test uses a stub for media playback. To reset the fixture after an interrupted admin test, bring the test stack down and start it again. Playwright writes failure artifacts under `tests/web/test-results/`.

On an iPhone or iPad, add the public site to the Home Screen from Safari. Open the **Heilsame Lieder** icon and check that it launches the archive and opens a song.

## Android workflow coverage

Use a test device and, for sync or upload, a configured test archive account.

| Workflow | Automated coverage | Device check |
| --- | --- | --- |
| Sync with the web database | PHP catalog and chord ZIP responses, Android JSON decoding, local-song retention, and a recreated ZIP with the new chord available as soon as sync finishes | Sync a test catalog with an existing local song and favorites. Verify retained entries and open downloaded songs and chords offline. On a test server, remove its cached chord ZIP and add a new chord image. Accept the startup prompt, confirm the icon appears immediately, and restart to verify the prompt has cleared. |
| Audio playback and queue | Selection and recording order, playback-mode cycling, Next in stop mode, and skipping unavailable recordings | Play a recording and verify the media notification shows title, elapsed time, duration, and working seek, pause, resume, and stop. Cycle through all three playback modes from the notification and verify Settings shows the same mode. Verify Previous is on the left, Next is on the right in every mode, and Stop stays in the same position. Test Previous and Next in each mode, including both ends of the continuous queue. In stop mode, verify Next switches between two playable recordings and stops playback when there is no playable alternate. At the end of a continuous queue, verify Next leaves playback as it is. Play a song with two recordings in continuous mode and check the primary and alternate play before the next song. In continuous mode, start from a filtered search and from ordered and shuffled favorites. |
| Limit repetition duration | Timer expiry and reset, ending allowance, decimal parsing, and restoring the previous mode | Use the song-table Repeat button to enable Repeat for a configured song, disable it to restore the previous mode, and long-press while Repeat is active to set **Repetition duration** to 0.5 minutes. Pause and resume during that time. Verify the app switches to **Stop after current song** after 30 seconds of playback when the repeat ends at the recording’s end. With a ten-second ending after the repeat boundary, check that the switch happens ten seconds earlier. With multiple repeat parts, verify expiry during an earlier part waits until the last part is playing. |
| Repeat a configured section | Admin edit validation, storage and sync revision, Android JSON parsing, seek mapping, centered crossfade windows, stereo PCM mixing, decoded clip boundary ramps, Android decoding of synthetic MP3 tones, and playback-mode transition planning | Configure a section away from the beginning of a test recording. In Repeat mode, start from the beginning, listen at several loop boundaries, verify the full duration and the playhead jump in the app and notification, and switch between Repeat and Stop while playing and paused. Listen for replay at the instant of the switch and check a switch during an active crossfade. Set `crossfade` to 2.5 and listen for the two passages blending around the repeat jump. Listen for clicks at both edges of the blend over several passes. Turn Repeat off before the blend and listen as playback crosses the former cut into the ending. Repeat the check with streamed and offline MP3s. With two repeat parts and different crossfades, verify the first pass plays through the last end and each later transition uses the incoming part’s crossfade. During the cycle, seek into another part and verify that playback jumps to the following part in the listed order at the selected boundary. Seek into the ending after the repeat boundary from both the app and the notification, then verify playback continues from the chosen position. Verify an unconfigured song repeats the full recording. |
| Repeat each part separately with `parts2` | Admin validation and sync, choosing both configured repeat styles, repeat count, playback through gaps and ending, and per-part crossfade planning | Enable Repeat on a recording with two separated parts and a short finite repetition duration. Verify each part repeats the same number of times, the final traversal continues across the gap, and the final part plays through to the ending. Set a duration between two achievable runtimes and verify playback finishes at the shorter runtime that meets the duration. With Infinite selected, seek into each part from another part and from the ending, then verify it loops in place. Seek into a part after its crossfade has started and verify the first jump still occurs at its end. Add a regular section or a `parts` array to the same song. From continuous mode, verify the song-table button cycles through regular repeat, individual-part repeat with its distinct icon, and back to continuous mode. Switch during a crossfade and check that it finishes before the new style takes over. Verify long-press opens the duration dialog for either active style. |
| Keep recordings offline | Authenticated manifest scope and matching MP3 responses, version and file-length checks, removal of recordings absent from the manifest, downloaded alternate availability, and opening and closing Offline Audio from Settings | Download a song with two recordings over Wi-Fi. Turn off connectivity and play both recordings. Reconnect, replace an MP3 on the test server, and confirm **Sync now** updates it. Remove a recording from the test catalog and manually sync songs over Wi-Fi. Verify the download is removed. Repeat a manual song sync on mobile data with **Wi-Fi only** selected and verify it does not queue audio sync. Switch to **Any connection** and verify a manual song sync queues audio sync on mobile data. Turn off sync and verify playback still works offline. Delete local audio and verify it stays deleted. |
| Search for a song | Room query ranking and browse order | Search from the app, clear the query, and open the expected result. |
| Display lyrics | Nearby lyrics message format | Open a song with full and short lyrics and verify the text in portrait and landscape. |
| Display chords as an image | Local chord URI encoding and the web chord image viewer | Open a downloaded sheet and a locally attached image. The Android viewer currently requests orientation based on the image dimensions. |
| Open a meaning from the chords view | Web meaning display and Android sync decoding | Open a chord sheet for a song with a linked meaning and use the meaning control. |
| Switch lyric pages | Paged lyrics field in the sync payload | Open a song with multiple lyric pages and move forward and back. |
| Add a song manually | Room local-song retention and web editor creation | Create a local song in the app, reopen it, and verify its title, lyrics, and any selected image. |
| Upload a song to the database | PHP accepts a local song, handles a duplicate ID, and returns the new song in the sync download | Upload from the Android app and verify the new song in a test archive. |
| Change language in Settings | — | Switch between available languages and verify the preference after restarting the app. |
| Change battery optimization | Android tests exercise the per-app battery launch and fallback intents | On Android 17, tap **Configure battery optimizations**. Verify that it opens this app's battery controls or its **App info** page. On a device using **App info**, follow the hint to **Battery** and verify that the options are editable. |
| Set a default network connection | Nearby permission rules | Select a default connection, restart the app, and verify the shortcut starts the chosen mode. |
| Create sorted and unsorted favorite lists | Room entry order and custom titles, plus both sort flag values in the sharing payload | Create both list types, add the same song to each, and verify ordering after reopening. Change capo and transposition in one list, then reopen the sheet from both lists and verify their settings. On the favorite lists screen and in an ordered list, hold a row and drag it across several rows in both directions. Check that the row follows the finger and the drop line moves. In a long list, drag the last row to the top edge and hold it while earlier items scroll into view. Verify the held row stays visible even after its original slot scrolls out of view. Release it at the top and reopen the list to verify the new order. Repeat from the first row toward the bottom edge. |
| Send songs over Nearby | Outbound song, lyrics, chords, blank-display, disconnect, and favorite-list JSON, plus decoding of existing text and favorite-list messages | Connect two devices, send songs and lyric-only updates, verify the text and chord client modes, then reconnect and check that the current display is restored. In **Chords (no capo)** mode, send a sheet with transposition −1 and capo 3. Verify that the receiver displays the chords at +2 and that the capo marking stays hidden when the toolbar opens. Send a song with an explicit capo of 0, reset to the original capo, and send again. Share a favorite list and verify the imported entries open with their saved capo and transposition. |

Also check audio track switching and notification controls with the screen off, and capture an image with OCR configured when changing the camera flow. For Nearby permission and reconnection cases, see the [Android 17 upgrade notes](android-17-upgrade.md).

Check edge-to-edge on Android 15 or later and on an older Android version. With gesture navigation and three-button navigation, open search, Settings, and both favorites screens. Check that the top controls and last rows stay clear of the system bars and that opening the keyboard keeps the search results reachable. Simulate a display cutout and open lyrics, a text chord sheet, and an image chord sheet in portrait and landscape. Check that the viewers use the full screen around the cutout, both system bars start hidden, and an edge swipe reveals them temporarily. Open a tall text chord sheet and verify that the last row is visible at the initial scale. Zoom in and pan the sheet through the area around the cutout.
