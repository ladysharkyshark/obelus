# Testing

```sh
just test
```

This runs every test there is, and only shows what fails. It needs Nix and KVM, and starts the
emulator by itself. GitHub runs the same command for every pull request and for `master`. No APK goes
out, and nothing is merged, before it passes.

## Which kind of test

Use the first one that can fail for the reason you have in mind. The higher ones are faster and say
more precisely what is wrong.

| What could break | Where its tests are | Runs on |
| --- | --- | --- |
| Scanning, tags, names, lyrics, loudness | `crates/obelus-core/tests`, and beside the code | the PC |
| Kotlin logic that needs no Android | `app/src/test` | the PC |
| The database, playback, Android's own rules | `app/src/androidTest` | the emulator |
| What a person sees and does | `app/src/androidTest/…/ui` | the emulator |

## When to add one

- **Every fixed bug gets a test that fails without the fix.** Check that it does: undo the fix, run
  the test, and put the fix back.
- **Every new screen, gesture and setting gets a test of what it is for**, such as "songs stay where
  they are dropped". Not one for every button.
- **Every change to the database gets one in `MigrationTest`**, because the listening history can't be
  recreated.

If you find yourself tapping through the emulator to check something, write it as a test instead.

## Tests that use the app

They extend `AppTest`, which starts the whole app, with nothing replaced by a stand-in, before every
test: default settings, an empty queue, and the generated music in `TestLibrary.kt`. Use only
generated music, because this repository is public.

- **Do what a finger does.** Find things by their text or description, then tap, swipe or drag.
  `queue()` and `settings` may be used to get to the starting point quickly.
- **Check the result, not the way there.** After a drag, `QueueTest` checks what the player will play
  as well as what the screen shows.
- **Never sleep.** Compose waits for its own animations, but not for the database or the player. Use
  `eventually` and `eventuallyEquals` for those.
- **A test that fails now and then is a bug**, in the test or in the app. Don't run it again until it
  passes, and don't switch it off.

They reset the settings and queue of the debug app, and leave the release app alone.

Two runs can go at the same time, from two worktrees: the second one starts another emulator, named
`obelus-2`. A third waits until one of them is done, and so does a second run in the same worktree.

`test.sh` stops the emulator when it's done, unless it was already running. To keep it for several
runs, start it first with `just emulator --headless --only-start`, and stop it afterwards with
`just stop-emulator`.

To run only one class of them, after the other kinds of tests:

```sh
just test-app QueueTest
```

Append `#` and the name of a test to run only that one, in quotes. `just test-rust` and
`just test-kotlin` run the tests that need no emulator. When a run fails on GitHub, its page has the
full reports as a download named `test-reports`.

## Updating from the last release

```sh
just test-update
```

`MigrationTest` checks the database by itself. This checks the whole app: it installs the latest
release in the emulator, gives it music, 300 plays, favorites, playlists, imported counts, a queue and
settings, and updates it to what is in this worktree. Then it opens the app a few times, and compares.
It fails if

- a row of any table was lost, added or changed, apart from what the scanner finds again
- a setting is gone, or was renamed
- the app crashes, or the queue doesn't go on where it was

`just test` does this as well on every branch that changes the database, so problems show up long
before a release. Before a release, run it in any case.

It replaces the release app in the emulator. The debug app stays as it is. The APK of the release and
its data are kept in `~/.local/share/obelus-emulator/releases`, where anything unused for 60 days is
deleted. So is the APK of every commit that was checked, and the one that becomes the next release
doesn't have to be built again.

The data comes from `update-test/seed.sql`. After a release with a new table, the check asks for
something to put into it.

## Traps

- **A run of no tests also says "All tests passed".** `just test-app 'QueueTest#name'` finds nothing if the class
  runs with parameters, because its names end in `[Below]` or `[Right]`. Use
  `./test.sh -Pandroid.testInstrumentationRunnerArguments.tests_regex='.*QueueTest.*name.*'`.
- **The listening history stays between tests.** The songs last 4 seconds, so on a slow machine even a short
  moment counts as a play. Tests that depend on plays empty it first, like `FavoritesTest`.
- **Settings are saved in the background.** After a tap, check them with `eventuallyEquals`.
- **Back arrives later than `pressBack()` returns.** Wait for the page it leads to before the next tap.
- **`swipeLeft()` across the whole screen turns two pages.** Pass `startX` and `endX`.
- **While a song is dragged,** the list can't scroll, so `hasScrollToIndexAction` finds nothing.
- **A list pulled past its end** takes the next touch until its stretch is over, which `waitForIdle` ignores.
- **Covers show the title as text** only if the album has no picture. `album()` finds both.
- **The emulator has no lock screen.** `SleepTimerTest` shows how to switch one on, and off again.
- **Never wrap `test.sh` in `flock` with `build.lock`.** It takes that lock itself, and would wait forever.
- **"sending message to a Handler on a dead thread"** from MediaCodec has been in the log of tests since the
  first ones. Nobody has looked for the cause.

## Without KVM

The emulator is unusably slow then, as in most cloud containers. This still finds most mistakes, in about
10 minutes the first time, and GitHub runs the rest on the pull request:

```sh
just lint
just test-rust
just test-kotlin
gradle --quiet :app:compileDebugAndroidTestKotlin
```

## What they can't tell

How smooth it feels, how it sounds, Bluetooth, battery use, and what Samsung does differently. That
takes a phone.
