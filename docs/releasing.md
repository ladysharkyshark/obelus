# Releasing

Releases are signed APKs on GitHub's releases page. [Obtainium](https://obtainium.imranr.dev) finds
them there and keeps the app up to date.

## Making one

1. In a pull request, raise `versionCode` and `versionName` in `app/build.gradle.kts`, and describe
   what is new in `fastlane/metadata/android/en-US/changelogs/<versionCode>.txt`, in at most 500
   characters. Run `just test-update`, which checks that updating keeps everyone's data. If the
   library, the player, the queue or the wrapped look different now, run `just screenshots`, and look
   at the pictures before committing them. Merge it.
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
Both the file and its password are secret:

- Keep both somewhere that isn't this computer and isn't GitHub, such as a password manager. GitHub
  never shows a secret again.
- Never commit them. Git ignores `signing-key*.jks` in the main folder.
- Don't sign with a file whose password is `obelus`. That was the password up to version 0.10.0, and
  it is still in the Git history.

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
4. Add two environment secrets, from the folder of this repository. The second command asks for the
   password, so that it doesn't end up in the shell's history:

   ```sh
   base64 -w0 signing-key.jks | gh secret set SIGNING_KEY --env release
   gh secret set SIGNING_KEY_PASSWORD --env release
   ```

The workflow builds the app in one job and signs it in another, so the code of the dependencies never
runs where the key is.

### Changing the password

This keeps the key and its certificate, so phones accept the updates as before. It asks for the old
password and the new one:

```sh
cp signing-key.jks signing-key-old.jks
keytool -storepasswd -keystore signing-key.jks
keytool -list -keystore signing-key.jks
```

The last command has to show the keystore type PKCS12, for which this also changes the password of the
key inside, and the fingerprint from above. Then set both secrets again as in step 4, and keep the old
file until a release was signed with the new one.

## F-Droid

Not submitted yet. F-Droid builds apps from source itself. It can publish them with our signature, so
that updates from there and from GitHub fit together, if its build is identical to ours. For that:

- The build leaves out what differs between computers: folder names, the number of cores, and the
  list of dependencies that Google encrypts.
- `fastlane/metadata/android` has the texts for the app's page. `just screenshots`
  puts the pictures into `en-US/images/phoneScreenshots`, only with invented albums.
- Their build needs the versions of Rust, the NDK and Gradle that `flake.lock` leads to.

Its [inclusion policy](https://f-droid.org/docs/Inclusion_Policy/) asks for about six months of
public development first.
