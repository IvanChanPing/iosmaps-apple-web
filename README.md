# Maps Web for Android

An iOS-styled Android map with Apple web browsing, Apple place information and Vela navigation inside the same app.

- Package: `com.iosmaps.appleweb` (installs separately from `com.iosmaps.rea`).
- Android 10 or newer; ARM64.
- Saved favourites appear as star markers. Search starts collapsed.
- Place photos open in an animated swipe-and-zoom viewer.
- No personal Google Maps API key is required or included.

## Build

### Build on GitHub

Every push to **main** automatically compiles the APK, verifies its signature and package identity, uploads the APK plus its SHA-256 checksum, and publishes a GitHub release. You can also use **Actions → Build APK → Run workflow**; the manual run lets you turn release publishing off.

The repository's encrypted `ANDROID_DEBUG_KEYSTORE_BASE64` Actions secret preserves the signing identity of the existing APKs. Forks must configure their own secret; the workflow stops rather than silently signing with a different key. Each update gets its own run; newer pushes do not cancel pending builds.

### Build locally

Use JDK 21 and Android SDK 36. The Gradle wrapper pins Gradle 9.4.1. Set `ANDROID_HOME` to your SDK directory.

Fetch the external Vela runtime binaries before building:

```bash
set -eu
mkdir -p vendor/Vela/core/libs vela-core/libs vela-app-runtime/libs
for file in osmand-java.jar osmand-shared-jvm.jar gnu-trove-osmand.jar kxml2-vela.jar; do
  curl --fail --location --output "vendor/Vela/core/libs/$file" \
    "https://github.com/PimpinPumpkin/Vela/releases/download/obf-runtime/$file"
done
(cd vendor/Vela && grep '  core/libs/.*\.jar$' ../../vela-upstream.sha256 | sha256sum --check -)
cp vendor/Vela/core/libs/*.jar vela-core/libs/
curl --fail --location --output vela-app-runtime/libs/sherpa-onnx-1.13.3.aar \
  https://github.com/PimpinPumpkin/Vela/releases/download/tts-runtime/sherpa-onnx-1.13.3.aar
echo '243ad797a3b6e75ebbeaf7a2ab4aec0777e7d71b730685abb762a120940b07b6  vela-app-runtime/libs/sherpa-onnx-1.13.3.aar' | sha256sum --check -

# Large generated vendor assets are fetched from the pinned donor revision.
for file in app/src/main/assets/flock_cameras.bin docs/screenshots/01-map.png docs/screenshots/08-map-light.png; do
  mkdir -p "vendor/Vela/$(dirname "$file")"
  curl --fail --location --output "vendor/Vela/$file" \
    "https://raw.githubusercontent.com/IvanChanPing/applemaps-consumer-nav/b35d178bec4c28c53a7b5701425a16d51381242d/vendor/Vela/$file"
done
(cd vendor/Vela && grep -E '  (app/src/main/assets/flock_cameras.bin|docs/screenshots/(01-map|08-map-light).png)$' ../../vela-upstream.sha256 | sha256sum --check -)
./gradlew --no-daemon --max-workers=1 :app:assembleDebug
cp app/build/outputs/apk/debug/app-debug.apk iosmaps-apple-web-debug.apk
```

The APK is distributed as a release asset, not a Git source blob. Signing keys, local SDK configuration and downloaded runtimes are excluded from source control.

## Provenance and boundaries

The native shell derives from the local iOS Maps project at `e29006e25e311fee8f8779171662f47eb2022c1e`. Apple web integration and Vela modules derive from [applemaps-consumer-nav](https://github.com/IvanChanPing/applemaps-consumer-nav) at `8f1cef3f31e40d461221286dc66975f1bcd4e887`. Vela source and its GPLv3 license are retained under `vendor/Vela`.

Apple's consumer web service requires connectivity and can change independently. Photos and place fields reflect the data supplied by Apple; a reported total can exceed the images returned. Browse traffic and 3D controls are not supported by this web renderer; Vela has its own navigation map. Compilation is distinct from testing the phone UI and real-world guidance.
