# Credit-KeepAlive for Android

Kotlin and Jetpack Compose. It talks to `/api/v1/` in `app.py`.

## Build

Needs JDK 17 or later and the Android SDK (platform 36). Set `sdk.dir` in `local.properties`.

    ./release.sh

This also copies the signed app and its version into `android-app/`, which the container serves to phones.

The release APK is signed only if `keystore.properties` exists here:

    storeFile=/path/to/credit-keepalive-release.jks
    storePassword=...
    keyAlias=credit-keepalive
    keyPassword=...

Never commit the key or that file. Android only installs an update signed with the same key, so keep a backup.
Raise `versionCode` and `versionName` in `app/build.gradle.kts` for each release.

## Test

    python3 tests/app_test_server.py          # from the repository root, leave it running
    cd android && ./gradlew :app:testDebugUnitTest

Without that server the screen tests are skipped. The server's own tests: `python3 -m unittest discover tests`.
