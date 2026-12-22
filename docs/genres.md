# Genres

## Families

The genres page sorts related genres into families, such as shoegaze and post-rock into rock. What
decides about a genre, in this order:

1. **Your choice.** Open the genre, and pick a family from the menu in the corner. It can also be a
   family of its own. Choices are kept in the table `GenreChoice`, and are part of
   [backups](backup.md).
2. **The list** in [`genres.txt`](../crates/obelus-core/src/library/genres.txt), which knows more than
   a thousand genres. Case, spaces and punctuation don't matter.
3. **The end of the name.** "Norwegian Black Metal" isn't in the list, but "Black Metal" is.

Genres that are still without a family are listed at the top of the page, to be sorted out by hand.

To add a genre to the list, or to move it, edit `genres.txt`. The order of the families is the order
in which the app offers them. A test fails if a genre is there twice.

## Missing genres

Songs without any genre in their tags get the genres that
[MusicBrainz](https://musicbrainz.org/) has for their album, or else for its album artist. This needs
the MusicBrainz ID of the release group or release in the tags, as Picard writes it. Music files are
never changed, and genre tags always win: a song with tags doesn't get any from elsewhere.

This is the only thing Obelus uses the internet for. The settings have a switch for it, and one that
keeps the whole app offline. MusicBrainz gets to see the IDs of the albums and artists that are looked
up, your IP address, and the name and version of the app. Switching it off keeps the genres that were
already found.

Everything is asked only once and then kept on the phone. Albums for which nothing was found are
tried again after 90 days, or with **Look up again** in the settings.

### In the code

- `musicbrainz/GenreWorker.kt` starts after every scan, and waits for a connection.
- `musicbrainz/GenreFinder.kt` decides what to ask for, and what to keep: up to five genres per album,
  those with the most votes. People tag all kinds of things on MusicBrainz ("seen live"), so only
  genres from the list count.
- `musicbrainz/MusicBrainz.kt` sends the requests, by the
  [rules](https://musicbrainz.org/doc/MusicBrainz_API/Rate_Limiting): at most one per second, with a
  `User-Agent` that leads to this repository. It uses the search, which answers for 50 albums at once.
- MusicBrainz is often too busy to answer. `GenreFinder` then asks up to six times within about a
  minute. After that, Android starts the worker again later. Its reasons are in `adb logcat -s GenreWorker`.
- `library/Genres.kt` has the tables. `GenreLookup` remembers what was asked, and `FoundGenre` the
  answers. Queries about genres use `GENRES_OF_SONGS`, which combines them with the tags.

Whatever goes online next needs a switch of its own in `Settings`, combined with `internet` like
`findGenresOnline`.

Tests use `FakeMusicBrainz`, a server on the phone itself, and never the real one.

### Licenses

Who tagged what on MusicBrainz is available under
[CC BY-NC-SA 3.0](https://creativecommons.org/licenses/by-nc-sa/3.0/). So the answers are for personal
use, and none of them are in this repository. `genres.txt` is based in part on the genre tree of
[beets](https://beets.io/), under the [MIT license](../app/src/main/assets/licenses/beets.txt).
