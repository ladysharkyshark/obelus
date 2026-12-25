# Sharing

**Share** in the menu of a song or an album page shares a link to it, never the file. Tapping a service opens
Android's share sheet with the title, the artist and the link. The button beside it only copies the
link. The service you used last comes first.

The links come from [MusicBrainz](https://musicbrainz.org/), so the files need MusicBrainz IDs in their tags,
as Picard writes them. If it has no link to Deezer or Apple Music, Obelus asks them directly. The page
on MusicBrainz itself is always there, also offline. For well-known services without a link, you can share
a search for the artist and title instead.

## What is sent

Nothing is looked up before you open the sheet. Then these get to see your IP address, the name and
version of the app, and:

- musicbrainz.org: the MusicBrainz ID of the song or album
- deezer.com: the ISRC of the song or the barcode of the album, which MusicBrainz knows
- apple.com: the barcode of the album, and the country that your phone is set to

Each has a switch in the settings, and the one for the whole internet goes before them. Without
MusicBrainz, the others aren't asked either. Answers are kept for 30 days, unless Android needs the space.

## In the code

- `ui/ShareSheet.kt` is the sheet, and `sharing/StreamingService.kt` the list of services.
- `sharing/LinkFinder.kt` decides whom to ask, and keeps the answers in `cache/links`. Most releases on
  MusicBrainz have no links, but nearly every album has a release with some, so it asks for all releases
  of the release group and puts the links of your own first.
- `sharing/Catalogs.kt` asks Deezer and Apple. Apple finds albums by their barcode but no songs, so
  songs are looked for on the album: by length, and title or track number.

Tests use servers on the phone itself, and never the real ones.
