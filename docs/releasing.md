# Releasing

Releases are signed APKs on GitHub's releases page. [Obtainium](https://obtainium.imranr.dev) finds
them there and keeps the app up to date.

## Making one

1. In a pull request, raise `versionCode` and `versionName` in `app/build.gradle.kts`, and describe
   what is new in `fastlane/metadata/android/en-US/changelogs/<versionCode>.txt`, in at most 500
   characters. Merge it.
2. Run `just release`, after signing in with `gh auth login` the first time. Or on GitHub, open
   **Actions**, **Release**, **Run workflow**. This runs all tests and builds the app.
3. Approve the signing when GitHub asks for it.
4. The result is a draft that only maintainers see, on the releases page. Install its APK on a phone,
   over the previous version, and check that the library and the listening history are still there.
5. Publish the draft. This also creates the tag, such as `v1.2.0`.

A published version can't be taken back from the phones that have it, and Android refuses to go back
to a lower `versionCode`. The way to undo a bad release is another release.

The tag has to be `v` and the `versionName`, because Obtainium compares the two. Mark a release as a
pre-release to keep it from everyone who hasn't asked Obtainium for those.

## The signing key

Android only installs an update that is signed with the same key as the installed app. If the key is
lost, nobody can update any more. If someone else gets it, they can make updates that phones accept.
Its password is in `app/build.gradle.kts` for everyone to see, so the file is all that protects it:

- Keep a copy somewhere that isn't this computer and isn't GitHub. GitHub never shows a secret again.
- Never commit it. `signing-key.jks` in the main folder is ignored by Git.

This is the certificate's SHA-256 fingerprint. It is public, and `apksigner verify --print-certs`
shows it for any APK:

```
10bc326b1c742f0cd5728bf116523e7cc4777a6d0609dcd147de44fe995496a6
```

### Setting up GitHub

This is needed once, in the repository's settings:

1. **Environments**, **New environment**, with the name `release`.
2. **Required reviewers**: yourself. Without this, anyone who can write to the repository can sign.
3. **Deployment branches and tags**: only `master`.
4. **Add environment secret** with the name `SIGNING_KEY` and what this prints:

   ```sh
   base64 -w0 signing-key.jks
   ```

The workflow builds the app in one job and signs it in another, so the code of the dependencies never
runs where the key is.

### Signing on your own computer

This works without giving GitHub the key. With `signing-key.jks` in the main folder:

```sh
just build
```

The signed APK is `app/build/outputs/apk/release/app-release.apk`. Create a release for it by hand,
from the same commit.

## F-Droid

Not submitted yet. F-Droid builds apps from source itself. It can publish them with our signature, so
that updates from there and from GitHub fit together, if its build is identical to ours. For that:

- The build leaves out what differs between computers: folder names, the number of cores, and the
  list of dependencies that Google encrypts.
- `fastlane/metadata/android` has the texts for the app's page. Screenshots go into
  `en-US/images/phoneScreenshots`, only with generated albums.
- Their build needs the versions of Rust, the NDK and Gradle that `flake.lock` leads to.

Its [inclusion policy](https://f-droid.org/docs/Inclusion_Policy/) asks for about six months of
public development first.
