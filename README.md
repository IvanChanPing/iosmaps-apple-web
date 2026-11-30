# Maps Web for Android

Maps, place details and turn-by-turn navigation for Android.

- Explore standard, satellite and hybrid maps.
- Find places, browse photos, and view opening hours and ratings.
- Save favourites as stars on the map.
- Swipe through photos and pinch to zoom.
- Get turn-by-turn directions without leaving the app.

## Download

Get the APK from [Releases](https://github.com/IvanChanPing/iosmaps-apple-web/releases).

Requires Android 10 or newer on an ARM64 device.

## Build

### Build on GitHub

Every push to **main** builds the APK and publishes a release with a SHA-256 checksum. To start a build manually, open **Actions → Build APK → Run workflow**.

Signing uses the `ANDROID_DEBUG_KEYSTORE_BASE64` repository secret.

### Build locally

Use JDK 21, Android SDK 36 and the included Gradle wrapper. Set `ANDROID_HOME` to your SDK directory and install the dependencies listed in the [build workflow](.github/workflows/build-apk.yml).

```bash
./gradlew --no-daemon --max-workers=1 :app:assembleDebug
cp app/build/outputs/apk/debug/app-debug.apk iosmaps-apple-web-debug.apk
```

Application ID: `com.iosmaps.appleweb`.

## Credits

Includes navigation components from [Vela](https://github.com/PimpinPumpkin/Vela), distributed under [GPLv3](vendor/Vela/LICENSE).
