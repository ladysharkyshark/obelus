# Backups

**Settings → Backup and Reset → Back up** saves a file named like `obelus-2026-12-22.json.gz`. It
holds every play, every favorite, every playlist you made, the [families](genres.md) you chose for
genres, the play counts imported from Musicolet and the settings, but no music, queue or
[ListenBrainz](listenbrainz.md) account.

**Restore a backup** merges such a file into what is already on the phone:

- Nothing on the phone is deleted or replaced, so restoring an old file is safe.
- A play that is already there isn't counted again. Two plays are the same if they started in the same
  millisecond and have the same title, artist and album. If one was backed up while the song was still
  playing, the longer listening time wins. If the [sleep timer](sleep-timer.md) marked it as slept through
  in either place, it stays marked.
- A song that is already a favorite keeps its date. One that stopped being a favorite after the backup
  becomes one again.
- A playlist that is already there stays as it is now, even if it was renamed or its songs changed since
  the backup. One that was deleted comes back, below the others. If there are no playlists on the phone,
  they come back in the same order.
- A genre whose family you chose on this phone keeps that family.
- Imported play counts are only restored if there are none on the phone. Otherwise those stay as they
  are.
- The whole file is read and checked first, and then stored in a single step. A damaged or incomplete
  file changes nothing.
- Settings are the exception, because each has only one value. So if the file has other ones, you see them
  side by side and pick which to take over.

Songs with MusicBrainz IDs are recognized wherever their files are. Others are known by their path. If
the music folder is a different one now, their paths are changed to match, except for files that still
are at the old place. So on a new phone, choose the music folder first and then restore.

## Automatic backups

**Automatic backups**, in the same place, saves the same kind of file every day, week or month to a folder
that you choose. Restore it like any other.

- The folder is chosen with Android's folder picker, so it survives uninstalling Obelus, and it can belong
  to a cloud storage app if that app offers its folders there. A folder on the phone is lost with the phone,
  unless another app, such as Syncthing, copies it elsewhere. Obelus itself doesn't go online for this, so
  the internet switch doesn't matter.
- Nothing is saved if nothing has changed since the last file, unless that file is gone.
- By default, the latest 5 files are kept. Obelus only deletes files that it made automatically, and only
  after the new one is complete. It doesn't touch those of another phone in the same folder, those from
  before it was reinstalled, or those in a folder used earlier.
- Android decides on the exact time. Obelus looks twice a day whether a backup is due, and tries again if
  one failed. While they don't work, the settings button on the start page has a dot, and **Last automatic
  backup** says what to do. Tapping that makes a backup at once.
- A new phone gets the choices from a restored backup, except for the folder, which has to be chosen again.

`AutoBackup` does the work, `BackupWorker` starts it, and what they remember is in
`no_backup/auto backup.json`.

## The file

Gzipped JSON in UTF-8, so `zcat obelus-*.json.gz | jq` shows it. The playlists and their songs are in
order.

```json
{
  "obelusBackup": 1,
  "createdAt": 1797926400000,
  "libraryFolder": "/storage/emulated/0/Music",
  "plays": [
    {
      "songKey": "0b9ab1c5-4bd6-4c0e-8b4f-7e1c5b0a7a11",
      "startedAt": 1797922800000,
      "listenedMs": 181000,
      "durationMs": 215000,
      "title": "A song",
      "artist": "Somebody",
      "album": "An album",
      "albumArtist": "Somebody",
      "asleep": true
    }
  ],
  "favorites": [{ "songKey": "0b9ab1c5-4bd6-4c0e-8b4f-7e1c5b0a7a11", "addedAt": 1797922900000 }],
  "playlists": [
    {
      "name": "Night bus",
      "createdAt": 1797923000000,
      "changedAt": 1797923100000,
      "songs": [
        {
          "songKey": "0b9ab1c5-4bd6-4c0e-8b4f-7e1c5b0a7a11",
          "path": "/storage/emulated/0/Music/Somebody/An album/A song.opus",
          "title": "A song",
          "artist": "Somebody",
          "album": "An album",
          "addedAt": 1797923100000
        }
      ]
    }
  ],
  "genreFamilies": [{ "genreKey": "shoegaze", "familyKey": "pop" }],
  "importedSongs": [
    {
      "songKey": "0b9ab1c5-4bd6-4c0e-8b4f-7e1c5b0a7a11",
      "title": "A song",
      "artist": "Somebody",
      "album": "An album",
      "albumArtist": "Somebody",
      "durationMs": 215000,
      "lastPlayedAt": 1797800000000,
      "plays": [{ "year": 2026, "month": 12, "plays": 4 }]
    }
  ],
  "settings": { "pure_black": true, "gain_mode": "AUTOMATIC", "gain_preamp": 0.0 }
}
```

Dates are in milliseconds since 1970. `songKey` is the MusicBrainz release track ID, or the path of the
file if it has none. `asleep` is only there for songs that were slept through. Empty lists are left out.
[musicolet.md](musicolet.md#how-it-is-stored) explains the years and months of imported plays.

`settings` has everything with a level in [settings.md](settings.md) except the folders for music and automatic backups, by its name
there, including what is at its default. Settings that are missing, unknown or have an impossible value
are skipped when restoring.

## Adding to it

New settings get in by themselves. The code for everything else is in the package
[`backup`](../app/src/main/kotlin/io/github/ladysharkyshark/obelus/backup).

1. Add a property with a default value to `Backup`, or to one of the classes in it. The default is what
   files from before it get. It has a class of its own instead of one of the database's, so that a new
   database version can't change what old files mean.
2. Fill it in `Backups.write`, and merge it in `Backups.restore`. Put song keys through `songKey()`
   there. Everything has to be stored in the same transaction, so do it beside the others in `withWriteTransaction`.
3. Test in `BackupTest` that it comes back, and that restoring twice changes nothing.

Older versions of the app skip what they don't know, so a new property needs no new version number.
Raise `VERSION` only if an older app would misunderstand the file. It then refuses the file and asks for
an update. Never rename or remove a property, and don't change the example in `BackupFileTest`: files
like it are on people's computers.
