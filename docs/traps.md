# Traps

What already cost time once, and can't be seen from the code. Traps of tests are in
[testing.md](testing.md#traps).

## Playback

- **Audio focus** belongs to one app. Keeping it and ignoring its loss doesn't work, because Android then fades
  the app out. So "Play alongside" never asks for it, and `Interruptions.kt` notices calls by the audio mode.
- **Android refuses focus in the background** until the service is in the foreground. That is why
  `Interruptions.kt` tries again for three seconds.
- **After Android ends the process,** it restarts the service without a controller. Only `addSession` in
  `onCreate` gets it to the foreground then.
- **The card that continues the last song** needs a `MediaLibraryService`, and the restored queue must not be
  prepared: Media3 only sends the full data of a song while the player is idle.
- **`ExoPlayer.stop()` keeps `playWhenReady`,** so `QueuePlayer` pauses as well. Media3 also keeps the notification
  of a stopped player, unless told never to.
- **Other apps can connect to the media session.** `SessionCallback.onConnect` turns away those that Android doesn't
  trust. They can't be simulated in `androidTest`, which runs as the same user, so `SessionCallbackTest` calls it
  directly.
- **The player works ahead of what is heard,** and `currentPosition` stands still between refills of the audio
  buffer. Whatever is drawn in time with the music needs `SmoothPosition`.

## Loudness

- **Opus gain tags** should be relative to -23 LUFS, 5 dB below ReplayGain. `opusenc` 0.2 writes the ReplayGain
  value unchanged if the source has a track gain but no album gain. Players that follow the standard then play
  it 5 dB too loud, and the tag doesn't show which kind it is. So we measure.
- **The gain in the header of Opus files** is separate from the tags. Android's decoder applies it, but
  `symphonia-adapter-libopus` doesn't, so `gain/measure.rs` does.
- **Our audio processor is the last one,** because it returns floats, which those of Media3 refuse. It gets
  16-bit samples, also from 24-bit FLAC.
- **Media3 flushes the processors at every song,** which is how the gain changes without a gap. What a processor
  holds back at the end has to come from `getOutput`, not from `onQueueEndOfStream`.
- **MP3s made by LAME** at 128 kbit/s measure about 0.5 dB quieter than their source. That isn't a mistake.

## Tags and files

- **`.ogg` can be Opus or Vorbis.** Lofty goes by the extension, so the kind is found by looking inside.
- **`MUSICBRAINZ_TRACKID` is the ID of the recording.** The one of the track is `MUSICBRAINZ_RELEASETRACKID`.
- **Lofty leaves out text that it can't decode,** without saying so, and doesn't repair wrongly labeled ID3
  text. `library/text.rs` does that.
- **Android can't read database rows over about 2 MB.** An overlong title once crashed the app at every start, even
  after its file was deleted. Cut every new text before storing it.
- **No file may end the app.** The scanner runs at every start, so a crash there would come back every time.
- **Raise `SCANNER_VERSION`** in `library.rs` whenever songs have to be read again. That takes a while on
  the phone, so say it in the release notes.
- **Removing symbols from names** for sorting or searching leaves nothing of "†††".

## Database

- **Queries about genres** have to use `GENRES_OF_SONGS`. The table `SongGenre` only has those from tags.
- **New playlists** go through `addOnTop` or `create`. With `insert` they get no position.
- **A subquery** can't use columns of the outer query in its `ORDER BY` ("no such column").

## Compose

- **`rememberUpdatedState(::localFunction)` never updates,** because references to a local function are equal. Use
  a lambda. This once made songs in the queue drop in the wrong place.
- **Scrolling is off while something is dragged,** both of the list and of the pages.

## Android

- **`ACTION_USER_PRESENT` comes from the System UI app,** so a receiver that isn't exported never gets it.
- **Canceling a request** made with `HttpURLConnection` in `runInterruptible` can throw an `InterruptedIOException`,
  which looks like a network error, instead of a `CancellationException`.

## Services

- **Discord shows nothing, and no error,** if sharing activity is off in its own settings. It once stopped
  after an update of Obelus until the Discord app was force stopped. Look at `DiscordConnection` in the log first.
- **ListenBrainz can take hours** to show plays that it has accepted. One malformed ID makes it refuse a
  whole request for popularity.
- **MusicBrainz answers 503** to most requests when it is busy, which is normal.
- **Apple finds albums by barcode,** all editions at once, and unrelated ones for invalid barcodes. So `Catalogs.kt`
  compares titles. Searching it by ISRC finds nothing.
- **song.link can't be used** without an account any more.

## Building

- **Gradle's own `aapt2`** doesn't run under Nix. The flake points to the SDK's instead.
- **Changing `CFLAGS`** doesn't rebuild libopus. Delete `target/*/release/build/opusic-sys*` to test that.
- **Maven Central** sometimes refuses data centers with "429 Too Many Requests". An init script in
  `~/.gradle/init.d` that uses `https://maven-central.storage-download.googleapis.com/maven2` helps.
