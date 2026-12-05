# progeo-toolbox

**ProGeo Toolbox** (formerly LUA Flasher) is the service app for ProGeo technicians. It runs on Android 10+ and iOS 16+ and is built from one Kotlin codebase (Kotlin Multiplatform, Compose Multiplatform).

## TL;DR

- **What it does:**
  - Flashes LUA_WLAN firmware onto smartex microBOX boards (ESP8266/NodeMCU) over USB-OTG.
  - Sets up and updates Teltonika routers (RUT241/986/901) over their web API.
  - Services M5Stack CoreS3 devices running the ProGeo MicroPython firmware.
- **App ID:** `com.progeo.toolbox` on both platforms. The Kotlin packages are `com.progeo.toolbox` as well. Users of the old app move their data with the encrypted backup (*Settings → Backup*).
- **Debug builds** install as `com.progeo.toolbox.develop` with a grey icon, next to the Play app on the same device, each with its own data. For adb, give the classes in full: `com.progeo.toolbox.develop/com.progeo.toolbox.MainActivity`.
- **Build:**
  - Android: `./gradlew assembleDebug`.
  - Tests: `./gradlew :lang:jvmTest :core:jvmTest :teltonika:jvmTest :shared:testAndroidHostTest`.
  - iOS: needs a Mac (see [iOS](#ios)).
- **Code:** the app lives in `shared/`. `app/` and `iosApp/` are thin platform layers.
- **iOS limits:** no USB, so no flashing and no M5. Routers only over Wi-Fi.

## Build

#### Requirements

- JDK 17+.
- Android SDK 36.
- `com.progeo:progeo-core` from [progeo-android-core](https://github.com/Progeo-Monitoring-GmbH/progeo-android-core) (GitHub Packages). Put a token with `read:packages` as `gpr.user` / `gpr.key` in `~/.gradle/gradle.properties`.
- To build against a local checkout of the library, add `progeo.core.dir=../progeo-android-core` to `local.properties`.

```sh
./gradlew assembleDebug                    # app/build/outputs/apk/debug/app-debug.apk
./gradlew installDebug                     # onto a phone with USB debugging
./gradlew :shared:compileKotlinIosArm64    # checks the iOS code, also on Windows
```

#### Configuration

- **Version and backend URL:** `gradle.properties` (`luaflasher.versionName`, `luaflasher.versionCode`, `luaflasher.backendUrl`). They are shared by both platforms through the generated `BuildInfo`.
- **Firmware signing keys:** `keys/firmware-signing.pub.json`.
  - Keys whose ID starts with `mstack-` are accepted for M5 releases only.
  - Debug builds can add a test key with `-PextraFirmwareKeys=<file>`.

### iOS

You need a Mac with Xcode 16 and [XcodeGen](https://github.com/yonaskolb/XcodeGen):

```sh
brew install xcodegen
cd iosApp && xcodegen && open ProGeoToolbox.xcodeproj   # set the signing team, then Run
```

- Xcode compiles the Kotlin code into the framework `Shared` with Gradle.
- Swift only hosts the app and supplies CryptoKit: Ed25519 and AES-GCM (`CryptoKitBridge.swift`).
- The App ID needs the capabilities *Hotspot Configuration* and *Access Wi-Fi Information*.
- When you raise the version in `gradle.properties`, raise it in `iosApp/project.yml` too.

### Release (Google Play)

Release builds are signed with the upload key. Keep the keystore outside the repo and point to it in `~/.gradle/gradle.properties`:

```properties
luaflasher.upload.storeFile=C:/path/to/progeo-toolbox-upload.jks
luaflasher.upload.storePassword=…
luaflasher.upload.keyAlias=upload
```

On CI, set `LUAFLASHER_UPLOAD_*` instead.

Then:

1. Run `./gradlew :app:bundleRelease`.
2. Raise `luaflasher.versionCode` before every upload.

Release builds have no developer mode. Steps, store texts and the privacy notice are in [play-store/](play-store/README.md).

## Layout

| Path | Content |
| --- | --- |
| `shared/` | The app for Android and iOS: sync, bundle store, profiles, flash wizard, serial monitor, routers, Wi-Fi measurement, M5, backup, all screens. Platform-specific code goes through `AppPlatform`; `iosMain` implements it for iOS. Tests are in `src/androidHostTest`. |
| `app/` | Android layer: `AndroidPlatform`, USB serial, router network binding, ICMP ping, foreground services, WorkManager. |
| `iosApp/` | iOS layer: SwiftUI host, CryptoKit, Info.plist, entitlements, XcodeGen project. |
| `core/` | KMP, no UI: ESP8266 ROM bootloader, NodeMCU upload, bundle and signature checks, device config, MicroPython raw REPL, M5 installer. |
| `teltonika/` | KMP: router label codes, RutOS API client, certificate pinning, firmware checks. |
| `lang/` | KMP: `tr("English", "Deutsch")`. German on a German device, English otherwise. Tests run in English. |
| `keys/` | Public firmware signing keys. |

## What iOS cannot do

| | Android | iOS |
| --- | --- | --- |
| Flash microBOX, serial monitor, M5 over USB | yes | no (iOS gives apps no access to USB-UART adapters) |
| Routers | Wi-Fi and USB Ethernet | Wi-Fi only (iOS asks once per network) |
| Wi-Fi measurement | ICMP, RSSI, link rate | TCP connect times only |
| Background work | foreground service | about 30 s: keep the app open during a router update |

## M5Stack

The CoreS3 runs the ProGeo MicroPython firmware ([m5-stack](https://github.com/Progeo-Monitoring-GmbH/m5-stack), `mPy/`). The app reaches it over native USB and the raw REPL.

- **Config QR code:** its first line is `# progeo:m5-config:1`. Scanning it under *Profiles → Scan QR code* creates an encrypted M5 profile.
- **Writing the config:** the app writes the profile's config to `/flash/progeo/config.py`. If the M5 has a config for another device, the app asks first.
- **Firmware updates:**
  - Updates come from the signed channel `mstack`.
  - The app copies changed files as `.new` and checks each one by SHA-256. Only then does it switch to the new files, so an interrupted update leaves the old firmware running.
  - The app never soft-resets the M5, because that would stop the firmware's watchdog timer.
- **Status:** not yet tested on a real CoreS3.
