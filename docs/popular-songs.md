# Popular songs

The page of an artist shows up to five of your songs by them that people listen to the most, with how
often all users of [ListenBrainz](https://listenbrainz.org/) together have played them. That is a
small part of the world, so the numbers are better for comparing songs than by themselves. A song that
is on several of your albums is listed once.

This needs the MusicBrainz ID of the recording in the tags, as Picard writes it. Songs without one, and
those that nobody on ListenBrainz has played, are left out. So are songs that you don't have.

ListenBrainz gets to see the recording IDs of your whole library, your IP address, and the name and
version of the app. This doesn't tell it what you listen to; [sending your plays](listenbrainz.md) is separate, and off by
default. The settings have a switch for this, which
also hides the songs, and one that keeps the whole app offline.

The answers are kept on the phone, and asked for again after 30 days.

## In the code

- `listenbrainz/PopularityWorker.kt` starts after every scan, and waits for a connection.
- `listenbrainz/PopularityFinder.kt` decides what to ask for: new songs, and those with an old answer.
- `listenbrainz/ListenBrainz.kt` sends the requests, by the
  [rules](https://listenbrainz.readthedocs.io/en/latest/users/api/index.html): at most one per second,
  with a `User-Agent` that leads to this repository. It asks for the
  [popularity](https://listenbrainz.readthedocs.io/en/latest/users/api/popularity.html) of up to 1000
  recordings at once. There is also a list of an artist's top recordings, but that takes a request for
  each artist, is mostly about songs you don't have, and by the server's code needs an account.
- If the server is busy, Android starts the worker again later. If it refuses to answer, the next scan
  does. The reasons are in the [log](development.md#the-log).
- `library/Popularity.kt` has the table with the answers, and the query for the page.

Tests use `FakeListenBrainz`, a server on the phone itself, and never the real one.
