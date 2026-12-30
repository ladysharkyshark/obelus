# Decisions

What was decided about Obelus and why, so that nobody has to find out again, or builds what was already
turned down. How things work is in the other documents.

"The owner" is who the app is made for. Only the owner reopens the first two parts.

## What Obelus is for

- One person's daily music player, shared with whoever likes it. No Google Play, and no support for old
  phones: Android 17 only.
- The reasons it exists: album artists instead of performing artists, covers, ReplayGain, folders with
  `.nomedia`, and names in any script. "†††" has to look right, sort and be found.
- It should feel like a part of modern Android: Material 3, and what the system offers instead of our own.
  So there is no output picker in the player, for example, because Android has one.
- For people who like to adjust things. Make configurable what is reasonable, from simple to expert. The
  defaults are what most people expect.
- As much Rust as is reasonable, but no wheel is reinvented. Android's libraries win where they do the job.

## Decided by the owner

**Never build:** home screen widgets, an equalizer, Android Auto, output to USB converters past Android's
mixer, vibration to the music.

**Library**

- File names need no certain format. A song only has to be in an album's folder inside an artist's folder.
- Albums by several artists are listed under each of them, with a setting for the joint name. Names are never
  split at "&" or commas, only by tags and MusicBrainz IDs.
- Artists are sorted by the name that is shown. Sorting by the tags' sort name was confusing, so it is a setting.
- Albums have the date they first came out, not the date of the reissue.
- The cover with the higher resolution is shown, whether it is embedded or a file.
- EPs and singles have sections of their own.

**Listening**

- Opus gain tags aren't trusted, and what is missing is measured. Songs that can't be leveled yet play at -8 dB.
- By default other apps interrupt the music, like everywhere on Android. "Play alongside" is a switch.
- A tap in search plays only that song, by default.
- Searching for a year finds the albums from it, but not their songs.
- Clearing the queue only asks first while music plays.
- A play counts after 30 seconds or half of the song, by default.
- Automatic playlists are only favorites and forgotten favorites.

**Interface**

- The start page is a wall of covers. The bar at the bottom has the library, genres, playlists and statistics.
- The cover is large and in the center of the player. Lyrics or the visualizer take its place.
- **Controls are at the bottom, within the thumb's reach,** never in the top corners, and the player gets no
  button that it could do without. That is why holding the visualizer button opens the list of visualizers.
- The queue is a page of its own, below the player. Swiping down closes the player, but never from the queue.
- Album and year are above the title in the player. Tapping the album opens it, and tapping the year searches
  for it.
- The five visualizers were picked from twelve, and living cover has to stay calm.
- The icon is black and white: bars rising out of a liquid. Nothing in it may look like a cross or dagger.
- Larger changes to how a screen looks get a sketch first, with only what Compose can do.

**Privacy and distribution**

- One switch for the whole internet, on by default, and one for each feature that goes online.
- Whatever shows others what you listen to is off by default.
- Sharing sends a link, never the file.
- Android's own backup of the app stays on. Whoever doesn't want it switches it off in Android.
- Apache License 2.0. Code from GPL apps, such as Auxio, can't be copied into Obelus.
- Releases come from GitHub, for Obtainium. F-Droid may follow. IzzyOnDroid is out: it refuses code written by
  AI and APKs over 30 MB.
- Obelus is also the name of a finance app and of other projects, but no music player was found. It stays.

## Not confirmed

Choices that were made while building. They work, but the owner never explicitly agreed, so they can change
without reopening anything:

- **Scanner:** damaged text is only repaired if there is one possible reading, and otherwise reported. Genres
  are split at commas and semicolons only. If the embedded cover and the file are equally large, the embedded
  one wins. Covers in the folders of discs are ignored. Releases without a type are albums.
- **Search:** a year only counts as a whole. "198" doesn't find the eighties, because a single digit would find
  most albums.
- **Genres:** metal and punk are families of their own, not a part of rock. MusicBrainz is only asked about songs
  without any genre.
- **ReplayGain:** a boost of 15 dB at most. An album uses only tags or only measurements, never both.
- **Playlists:** a song isn't added twice, unless a setting allows it. Songs whose files are gone stay listed.
- **Backups:** restoring adds and never deletes, so a removed favorite comes back. Automatic ones are off by default.
- **Import from Musicolet:** importing again replaces the counts, and listening time assumes full plays.
- **Settings:** one long page, Simple as the default level, and which setting is on which level.
- **Statistics:** songs are ranked by plays, and everything else by time. Songs that are gone still count.
- **Sleep timer:** changing the volume counts as using the phone. No fading out, and no movement sensor.
- **ListenBrainz:** its own rule for what a play is. Loved songs only go from here to there. No "playing now".
- **Discord:** nothing is shown while paused, and there is no button or link.
- **Sharing:** links are looked up by default, and the service used last comes first.
- **Stop** keeps the queue and the position in it.

## Open questions

The owner was asked and hasn't answered. Don't build these before.

- Should sorting artists ignore a leading "The"?
- Swiping down over the songs of the queue first scrolls to those already played, and only then returns to
  the player. If that gets in the way, the played songs could be behind a button.

## Ideas

Nobody has asked for them. They need the owner's yes.

- Shrinking the app with R8. In 0.9.1, 40 of 47 MB were unshrunk code. JNA and UniFFI need rules for it.
- Comparing screenshots in tests. It was put off until the screens change less often.
- A notification when a month or year is complete for the wrapped.
- Making the slowest tests faster: `QueueTest`, `SleepTimerTest`, `PlaylistTest`, `PlaybackTest` and `GainTest` were
  three quarters of the time in the emulator.
