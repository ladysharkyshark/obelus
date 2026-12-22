# Statistics and Wrapped

The page **Stats** shows the current week, month or year, or everything. The card **Wrapped** on it
looks back at a single month or year: the time listened, the top album artists, albums, songs and
genres, artists who were new, and at which days and hours there was music. A month or year that isn't
over yet can be opened as well, and says so. "All months and years" lists every one with music in it.

## What counts

- **Everything is in the order of the time listened**, except for songs, which are in the order of
  their plays. Otherwise long songs would always win.
- **What a play is** depends on the setting `play_rule`. Time counts every second regardless.
- **Songs that are no longer in the library still count.** The history has their names. They just
  can't be tapped. Only their genres are unknown.
- **Songs belong to album artists**, like everywhere in Obelus. A joint album counts in full for each
  of its artists, and a song with several genres for each of those, so such lists can add up to more
  than the total.
- **Days begin at midnight** in the phone's time zone, and a song belongs to the moment it began.
- **"New to you"** only lists artists who certainly weren't heard before. Imported plays that are known
  only by year may have been earlier in that year, so for a month they count as earlier. Without any
  earlier history, everybody would be new, so the card is left out.
- **The comparison with the period before** is left out while the period isn't over.

## Imported plays

[Plays from Musicolet](musicolet.md#how-it-is-stored) are added to our own. They come from another app,
so no play is in both, and a month in which both apps were used gets the sum. They only have a month,
or even just a year, so:

- those with a month count for the month and its year, those with only a year for the year,
- those without either are only in "All" on the page Stats,
- the bars, days, hours and streaks leave out what they can't know, and the cards say so.

## In the code

Nothing is stored. `library/Wrapped.kt` works everything out from the history when a wrapped is
opened, with the queries of `ListeningDao` and the functions in `library/Statistics.kt` that the page
Stats uses as well. A `Span` says which part of the history to look at, and takes care of the two ways
to tell time. The cards are in `ui/WrappedScreen.kt`.
