# ListenBrainz

Obelus can send what you play to your account on [ListenBrainz](https://listenbrainz.org/), a free and
open source service that keeps listening histories and makes statistics and recommendations from them.

It is off by default, because everybody can see the listening history of an account there. To use it:

1. Switch on **Send what you play to ListenBrainz** in the settings, under **Internet**.
2. Tap **ListenBrainz account**, and enter the user token from your
   [settings on ListenBrainz](https://listenbrainz.org/settings/).

## What is sent

- **Plays**, by the rule of ListenBrainz: at least half of the song, or four minutes. **What counts
  as a play** in the settings doesn't matter for this. ListenBrainz gets when the song started, its title, artist, album
  and length, and its MusicBrainz IDs if the tags have them.
- **Earlier plays** as well, with everything in the listening history of Obelus. That includes what you
  play while this is switched off, if you switch it on again. Plays imported from [Musicolet](musicolet.md)
  aren't sent, because nobody knows when exactly they were.
- **Favorites** become loved songs, and ordinary ones again when you remove them. This has a switch of its
  own, on the level Advanced. It needs the MusicBrainz ID of the recording in the tags, as Picard writes it,
  and the song in the library. It goes in one direction only: songs that you love on ListenBrainz don't
  become favorites, and Obelus leaves those alone that it didn't send.
- With each request, your IP address, the token, and the name and version of the app.

Without a connection, everything waits in the listening history, however long that takes. **ListenBrainz
account** says how many plays are waiting, or how many ListenBrainz has accepted. **Send now** below it does it
right away, and then says how many plays ListenBrainz has. While the [sleep timer](sleep-timer.md) is on, plays wait until it
is over, and those that you slept through are left out unless they count in the settings.

Deleting something on ListenBrainz doesn't change Obelus, and it isn't sent again. Disconnecting only stops
sending. After connecting another account, that one gets the whole history.

If plays are missing there, the [log](development.md#the-log) says what was sent, and what ListenBrainz
answered. **Send everything again**, after tapping the account, sends the whole history once more.
ListenBrainz ignores what it has already.

## The token

Whoever has the token can change your account. It is only in `no_backup/listenbrainz.json`, in the app's
own storage, where other apps can't read it. It is neither in the [backup file](backup.md) nor in Android's
own backup, so a new phone has to be connected again. That sends the history again, and ListenBrainz ignores
what it has already. If the token gets into the wrong hands, make a new one on ListenBrainz.

## In the code

- `listenbrainz/ListenSender.kt` decides what to send, and remembers the account. For plays, it remembers
  the ID of the last one it sent, so a restored backup is sent too.
- `listenbrainz/ListenWorker.kt` starts it when there may be something new, and waits for a connection. If
  the server is busy, Android starts it again later. The reasons are
  in the log, without the token.
- `listenbrainz/ListenBrainz.kt` sends the requests, also those for [popular songs](popular-songs.md): at most
  one per second. It sends up to 200 plays at once. The
  [documentation](https://listenbrainz.readthedocs.io/en/latest/users/api/core.html) has the rules.
- `listenbrainz/ListenBrainzRows.kt` has the rows of the settings page.
- `library/Listens.kt` has the queries.

If ListenBrainz refuses a play, such as one from when the phone's clock was wrong, it refuses all that came
with it. Obelus then sends smaller and smaller groups, and leaves out the one that is wrong. The account says how many those were, and the log which.

Tests use `FakeListenBrainz`, a server on the phone itself, and never the real one.
