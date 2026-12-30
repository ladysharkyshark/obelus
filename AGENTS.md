# Working on Obelus

For coding agents, and anyone else who changes this repository. Codex reads this file by itself, and
Claude Code through `CLAUDE.md`. It has to stay short: details belong in `docs/`.

Obelus is an Android 17 music player for local files, sorted by album artist. The interface is Kotlin with
Compose and Material 3, playback is Media3, the database is Room, and a Rust core reads tags, measures
loudness and analyzes sound. It is in daily use, and the listening history on people's phones can't be
recreated.

Where things stand is in the open issue "Start here". What is planned is in the other
[issues](https://github.com/ladysharkyshark/obelus/issues).

## What to read

| Before you | Read |
| --- | --- |
| do anything | [docs/decisions.md](docs/decisions.md): what was decided, dropped, and never confirmed |
| build, or look for code | [docs/development.md](docs/development.md) |
| run or write tests | [docs/testing.md](docs/testing.md) |
| touch playback, Compose, SQLite, tags or loudness | [docs/traps.md](docs/traps.md): what already went wrong once |
| add or change a setting | [docs/settings.md](docs/settings.md#for-developers) |
| store something new | [docs/backup.md](docs/backup.md#adding-to-it) |
| add something that goes online | [docs/genres.md](docs/genres.md#in-the-code), as the example to follow |
| prepare a release | [docs/releasing.md](docs/releasing.md) |

Each feature has a document of its own, listed at the end of docs/development.md.

## Rules

- **This repository is public.** Never commit or post music, covers, lyrics, backups or logs of real
  people, personal details, or anything secret. Tests only use generated music and invented names.
- **Security problems** that aren't fixed yet don't go into issues, pull requests or commits. Tell the
  owner directly.
- **Never lose data.** Every change to the tables needs a new database version, a migration, and a test in
  `MigrationTest`. Published versions never change, and only one branch at a time may add one.
- **Never change `applicationId`,** the names of settings and their options, or what is in old backup files.
- **Releases are the owner's.** Don't raise the version without being asked, and never start the Release
  workflow, approve a signing or publish a draft. Never ask for the signing key or its password.
- **Never uninstall the release app** from a phone, or clear its storage. Both delete the listening history.
  `connectedAndroidTest` uninstalls what it tested, so only use it through `just test`, on the emulator.
- **Warn before building something expensive to keep,** such as several versions of the same thing behind a
  setting. Say what it costs and suggest something cheaper. Cheap things need no warning.
- **Mark your own choices.** If the owner didn't decide something, say so in the pull request, and add it to
  "Not confirmed" in docs/decisions.md if it matters later.
- **Check instead of assuming.** Read the documentation or source of the version we use before relying on an
  API. Use the latest stable versions, and nothing proprietary beyond the Android SDK.
- **Tools come from the flake.** Never install anything globally, and no Docker. A new routine command gets
  a recipe in the `justfile`.

## Code

- Look for an existing helper, component or pattern before writing one.
- Use Android's own libraries where they do the job, and Rust for what doesn't need Android.
- No abstractions for later. A little repetition is better than a wrapper around one or two lines, or a
  helper with a single use. Share code once three places need it, or when it is really complex.
- Comments say why, in plain and short sentences. Look at the files around for the style, also for texts in
  the app and the documentation.
- Titles of pages, sections, cards and dialogs are in Title Case. Buttons, menu items, names of settings and
  questions are in sentence case.

## Checks

Run everything inside `nix develop`, or with `nix develop --command`. Keep the output short, and look only at
what failed.

| After changing | Run |
| --- | --- |
| Rust | `just lint` and `just test-rust` |
| Rust dependencies | `just licenses` |
| Kotlin without Android | `just test-kotlin` |
| Screens, playback, the database | `just test-app NameOfTheTest` while working on it |
| Anything, before merging | `just test`, once, on the final commit. Takes about 10 minutes with everything built |

- A fixed bug gets a test that fails without the fix. A new screen, gesture or setting gets one too.
- After a failure, run only what failed until it passes. A test that fails now and then is a bug.
- Don't tap through the emulator by hand for what a test could check.
- Say plainly what wasn't tested, such as anything that needs a real phone.
- Update the documents in `docs/` and the README in the same pull request.

## Issues, branches and pull requests

1. Take an issue without the label `status: in progress`. Add the label, and comment which parts of the code
   you expect to change. Leave issues with the label alone, unless you are asked to take one over.
2. Work in a git worktree and on a branch of your own, made from the newest `master`. Other agents and the
   owner may be working at the same time.
3. Open a pull request into `master`, with `Closes #number` in its text. GitHub runs all tests for it, in 12
   to 25 minutes.
4. Merge only after all tests have passed, here or on GitHub, and only if the owner said that you may, once for
   this pull request or in general. Use a merge commit, which can be undone. An installed database version
   can't be, so take the most care there.
5. Never push to `master` directly, rewrite its history, or push to a branch of somebody else.
6. Take the label off, and update "Start here" if it isn't right any more.

**If you have to stop early,** commit what you have, even if it doesn't work, and push the branch. Comment on
the issue with the name of the branch, what works, what is left, and what you found out. Take the label off.
Nobody else can see your conversation, so whatever matters has to be in the repository or its issues.

## In the sandbox of Codex

Tried with Codex 0.180.0 on Linux. Its default sandbox, `workspace-write`, isn't enough for everything here:

- **It has no network, not even to this computer.** So Cargo and Gradle can't download, Gradle can't reach its
  own daemon, and `adb`, `gh` and `git push` fail with "Operation not permitted".
- **It can only write in this folder and `/tmp`,** not in `~/.gradle`, `~/.cargo` or
  `~/.local/share/obelus-emulator`.
- **It has no `/dev/kvm`,** whatever the configuration, so the emulator never starts in it.
- **`.git` is read-only,** so each commit needs approval.

Ask to run these outside the sandbox instead of working around it: `nix develop`, `just test`, `just test-app`,
`just test-update`, `just emulator`, `just deploy-debug`, and what uses git or GitHub. These errors say nothing
about the code. Don't change the code or the scripts because of them.
