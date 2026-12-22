# Importing from Musicolet

**Settings → Listening history → Import from Musicolet** reads a backup that
[Musicolet](https://krosbits.in/musicolet/) saved, shows what is in it, and only then stores it:

- **Play counts**, by month as far as the backup has them, else by year, else only in total.
- **When each song was last played.**
- **Favorites.** They have no date, so they count as older than all others.
- **Playlists**, with their order and repeated songs.

Make the backup right before switching, so that nothing gets lost in between. Importing again is safe:
the play counts replace those of the earlier import, favorites are only added, and a playlist that
already exists by that name only gets the songs it lacks. That also brings back favorites and songs
that were removed in the meantime.

Songs are recognized by the path of their file. If it was moved or renamed, title, album, length and at
least a part of the artist's name have to match one single song. The others are listed before importing.
Their plays count toward the total, and their places in playlists are kept.

## How it is stored

Musicolet only counts, so nobody knows when each play was. Instead of inventing dates, the counts are
in tables of their own, `ImportedSong` and `ImportedPlays`, apart from the plays in `Play`. The queries
of `ListeningDao` add up both. Things to know when using them:

- **No play is in two rows.** Plays that are known only by year have month 0, and those whose year
  isn't known either have year 0. So any selection of rows can be added up.
- **Listening time is an estimate:** plays times the length of the song.
- **Statistics by day, week or time of day** can only use `Play`.
- `Favorite.addedAt` is 1, 2, 3 and so on for imported favorites.

The code is in the package [`musicolet`](../app/src/main/kotlin/io/github/ladysharkyshark/obelus/musicolet).

## The backup

Undocumented, and any version of Musicolet can change it. Worked out with the help of
[musicolet-mcp](https://github.com/jtbrennan-git/musicolet-mcp) and checked with format version 553.

It is a ZIP file. Each file in it is encrypted by itself: Blowfish, ECB, PKCS padding, with the ASCII
key `JSTMUSIC_2`.

| File | Decrypted |
| --- | --- |
| `0.musicolet.backup` | JSON. `v` is the format version, `time` when it was made. |
| `DB_SONGS_LOG` | SQLite, every song and its totals |
| `PCs_M_<year>.<month>` | SQLite, plays in a finished month. **Months count from zero:** `2026.10` is November. |
| `PCs_Y_<year>` | SQLite, plays in a finished year |
| `PCs_W_<year>.<week>` | SQLite, plays in a finished week. Not used. |
| `0.favs` | JSON, favorites |
| `<name>.mpl` | JSON, a playlist |
| `0.names` | The names of the playlists, as a serialized Java list. Not used. |
| `0.qstk` | JSON, queues. Not used. |

A song is identified by the `content://` address of its file, in `COL_PATH` and `S_P`. The databases
are in WAL mode.

`TABLE_SONGS` in `DB_SONGS_LOG` has the tags, `COL_DURATION` in milliseconds, `COL_NUM_PLAYED` in total,
`COL_LAST_PLAYED` in milliseconds since 1970, and `COL_NUM_PLAYED_W`, `_M` and `_Y`. In the files of
finished periods it has only `COL_PATH` and `COL_NUM_PLAYED`. The JSON lists are objects of lists with
one entry per song: `S_P` address, `S_T` title, `S_AL` album, `S_AR` artist, `S_D` length in
milliseconds.

- **`_W`, `_M` and `_Y` count the period of the song's last play**, not the current one. They are the only
  source for the month and year that haven't ended yet.
- **There are files for the last twelve finished months only.** Older ones are known by year.
- **A period without plays is empty**, zero bytes instead of a database.
- **Months begin at midnight in the phone's time zone.** Read in that zone, the months never exceed the
  years, nor the years the total.

Never commit a real backup or anything from one: it is personal, and this repository is public. The
tests make theirs with `GeneratedBackup.kt`.
