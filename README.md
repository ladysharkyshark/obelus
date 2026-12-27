<div align="center">

<img src="fastlane/metadata/android/en-US/images/icon.png" width="112" alt="Obelus icon">

# Obelus

**An Android music player for your own files, sorted by album artist.**<br>
Material 3 on the outside, Rust on the inside.

[**Download the latest release**](https://github.com/ladysharkyshark/obelus/releases/latest)

</div>

<table>
  <tr>
    <td width="33%"><img src="fastlane/metadata/android/en-US/images/phoneScreenshots/1.png" alt="The library: covers in rows under the name of each album artist"></td>
    <td width="33%"><img src="fastlane/metadata/android/en-US/images/phoneScreenshots/2.png" alt="The player, with a large album cover and colors taken from it"></td>
    <td width="33%"><img src="fastlane/metadata/android/en-US/images/phoneScreenshots/3.png" alt="Synced lyrics in the place of the cover, with the current line highlighted"></td>
  </tr>
  <tr>
    <td align="center">Library</td>
    <td align="center">Player</td>
    <td align="center">Synced lyrics</td>
  </tr>
  <tr>
    <td width="33%"><img src="fastlane/metadata/android/en-US/images/phoneScreenshots/4.png" alt="A visualizer that looks like swirling pink and blue ink"></td>
    <td width="33%"><img src="fastlane/metadata/android/en-US/images/phoneScreenshots/5.png" alt="The queue, with a handle beside each song to move it"></td>
    <td width="33%"><img src="fastlane/metadata/android/en-US/images/phoneScreenshots/6.png" alt="A look back at November 2026: time listened, plays, songs, albums and artists"></td>
  </tr>
  <tr>
    <td align="center">Visualizer</td>
    <td align="center">Queue</td>
    <td align="center">Monthly look back</td>
  </tr>
</table>

## Features

**Your library**

- Albums are listed by album artist, so guest appearances don't fill the list with extra artists.
- Covers come from the tags or from a `cover` image in the album's folder (AVIF, JPEG, PNG or WebP),
  whichever has the higher resolution.
- Folders with a `.nomedia` file are scanned too, so covers can stay out of the photo gallery.
- Related [genres](docs/genres.md) are grouped into families, and missing ones are looked up on MusicBrainz.
- Artists show their genres, and which of your songs by them are the most [popular](docs/popular-songs.md)
  on ListenBrainz.
- Names work in any script, and "View metadata" shows a song's tags exactly as they are in the file.

**Listening**

- ReplayGain evens out the volume by track, by album, or automatically. Songs without usable gain tags
  are measured on the phone.
- Synced lyrics come from the tags or from `.lrc` files.
- Five visualizers move to the music: living cover, ribbons, scope, ink and halftone.
- The queue can be rearranged, several songs at a time, and cleared. Songs that were already played stay
  above the current one, where they can be selected or played again.
- Stop ends playback and takes the notification away. The queue and your place in it stay.
- You decide what interrupts the music and when it resumes. It can also keep playing alongside videos.
- [ListenBrainz](docs/listenbrainz.md) can get your plays and favorites, if you want.

**Looking back**

- Favorites, your own playlists, and a list of favorites you haven't played in a while.
- A [sleep timer](docs/sleep-timer.md) that waits until you stop using the phone, and keeps what plays while you sleep out of your statistics.
- [Statistics](docs/wrapped.md) for the current week, month or year, and a "Wrapped" for any month or year. Both can be saved as pictures to share.
- [Sharing](docs/sharing.md) a song or album as a link to a streaming service or its MusicBrainz page.
- [Backups](docs/backup.md) of your history, playlists and settings, in a documented format.
- An [import from Musicolet](docs/musicolet.md) for play counts, favorites and playlists.

Most of this can be adjusted. [docs/settings.md](docs/settings.md) lists every setting.

## Installing

You need **Android 17** and a 64-bit ARM phone.

- **With updates:** add `https://github.com/ladysharkyshark/obelus` to
  [Obtainium](https://obtainium.imranr.dev), which installs new releases from here.
- **By hand:** download the APK from the
  [latest release](https://github.com/ladysharkyshark/obelus/releases/latest) and open it on the phone.

On the first start, Obelus asks for access to all files and for your music folder. Android's own list of
music leaves out folders with a `.nomedia` file, which is why it reads the folder itself.

Uninstalling the app deletes your listening history, so save a backup in the settings first, or let
Obelus make them automatically.

## Your music files

Obelus plays FLAC, MP3, Opus and Vorbis. Songs have to be in a folder for the album, inside a folder for
the artist:

```
Music/
└── Artist/
    └── (2026) Album/
        ├── cover.avif
        ├── 01 - Song.opus
        └── 01 - Song.lrc
```

Tags always win, and the names of files and folders fill in what they leave out. The year, the track
numbers, the cover and the lyrics are optional, and an album can have a folder for each disc.

Reissues and remasters are listed under the year the album first came out, if their tags have an
original date (`ORIGINALDATE`, `ORIGINALYEAR`, or `TDOR` and `TORY` in MP3 files). Picard writes it.

EPs and singles are listed apart from albums if their tags say so (`RELEASETYPE=ep` or `single`, in MP3
files `TXXX:MusicBrainz Album Type`). Picard writes it. The scan report lists songs without it.

Artists are told apart by their MusicBrainz IDs if the tags have them, and by name otherwise.

## Privacy

Obelus never changes your music files. It goes online only for five things, which you can switch off one by one,
or together, in the settings:

- [Missing genres](docs/genres.md) are looked up on MusicBrainz, which sees the IDs of those albums and
  artists.
- [Popular songs](docs/popular-songs.md) are looked up on ListenBrainz, which sees the IDs of all your
  songs, but not what you listen to.
- Your [plays and favorites](docs/listenbrainz.md) can be sent to your account on ListenBrainz, where
  everybody can see them. This is off until you switch it on.
- Your [status on Discord](docs/discord.md) can show what you play. This is off until you switch it on. The
  Discord app gets the title, artist and album, and the Cover Art Archive sees the IDs of the album.
- [Links](docs/sharing.md) for a song or album are looked up when you share it. MusicBrainz sees its ID,
  and Deezer and Apple its code if MusicBrainz has no link to them.

All of these servers see your IP address, and the app's name and version.

## Building it

With Nix, and a phone on Android 17 with USB debugging on:

```sh
nix develop
just deploy-debug
```

[docs/development.md](docs/development.md) explains this, the emulator, the tests, and how the code is
laid out.

## License

[Apache License 2.0](LICENSE). The app lists the software in it on the page **Licenses** in the settings.
