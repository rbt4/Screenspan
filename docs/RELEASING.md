# Releasing ScreenSpan

The app checks for the newest GitHub release and offers to update the phone and TV together. It verifies the file name, SHA-256, package name, version and signing certificate before Android asks to install.

Releases are signed with a private key. Its encrypted archive is `app/screenspan-release.p12.b64`, and the password must exist only as the GitHub Actions secret `SCREENSPAN_KEYSTORE_PASSWORD`. Always use the same key, because Android rejects an update signed with a different one.

1. Raise `versionCode` and `versionName` in `app/build.gradle`.
2. Push a branch named `release/vX.Y.Z` with the same version.

The workflow tests, builds and verifies the APK, then publishes `ScreenSpan-vX.Y.Z.apk` and its `.sha256` file.
