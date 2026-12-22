<p align="center">
  <img src="https://github.com/yuroyami/PINGY/blob/master/androidApp/ic_launcher-playstore.png" width="120" alt="Pingy">
</p>

<h1 align="center">Pingy</h1>

<p align="center">Ping graphs that redraw as fast as the replies come back.</p>

<p align="center">
  <img src="https://img.shields.io/badge/Android-8.0+-a4c639?logo=android&logoColor=white" alt="Android 8.0+">
  <img src="https://img.shields.io/badge/iOS-15.0+-555?logo=apple&logoColor=white" alt="iOS 15.0+">
  <img src="https://img.shields.io/badge/Kotlin_Multiplatform-7F52FF?logo=kotlin&logoColor=white" alt="Kotlin Multiplatform">
  <img src="https://img.shields.io/badge/Compose_Multiplatform-4285F4?logo=jetpackcompose&logoColor=white" alt="Compose Multiplatform">
  <img src="https://img.shields.io/badge/License-AGPL--3.0-blue" alt="License">
</p>

<p align="center">
  <a href="https://github.com/yuroyami/PINGY/releases">Releases</a> ·
  <a href="PRIVACY_POLICY.md">Privacy</a> ·
  <a href="LICENSE">License</a>
</p>

<p align="center"><sub>Not yet published to the App Store or Google Play.</sub></p>

---

Type a host. `1.1.1.1`, `google.com`, your router, a game server. Pingy sends real
ICMP packets and paints each reply as a bar in a rolling graph. A bar that is still
waiting shifts color as the probe gets older, locks to its final shade when the reply
lands, and leaves a red mark at the bottom of the graph when the probe times out.

## Features

- **Many hosts at once**: one panel per host, up to 24 side by side.
- **Live sliders**: packet size (16 to 480 bytes), time window (1 to 30 s), graph
  ceiling, graph height, zoom curve. Every change applies to the very next probe.
  Nothing restarts.
- **Adaptive cadence**: the next probe leaves 10 ms after the previous reply, or after
  250 ms without one. A probe without a reply counts as lost after 3 s. The 10 ms floor
  stops a sub-millisecond LAN target from being hit a thousand times a second, and it
  gets longer when the battery is low or the device is hot.
- **Rolling stats**: average, jitter, loss, dead-time share, and the low-to-high
  range, all on screen at once. Attempts that never left your device (no DNS
  answer, no route, no socket) are reported on their own and never counted as
  packet loss.
- **Read any moment**: hold the graph, or drag sideways over it, to stop it and read
  single probes.
- **Domain or IP**: a name is looked up when its panel starts, after a change of network,
  and when the target stops answering. It is never looked up for each probe. When a name
  has several addresses, a silent one makes room for the next.
- **Follows your network**: when the device moves from Wi-Fi to mobile data, every panel
  opens a new socket on the new network at once.
- **Quick presets**: Cloudflare, Google, Quad9, OpenDNS, your LAN gateway.
- **No telemetry**: no analytics, no crash reporter, no ads, no account.

## Platform Support

| Target | Status |
|:---|:---|
| **Android** | 8.0 (API 26) and above |
| **iOS** | 15.0 and above |
| **Desktop (JVM)** | macOS and Linux. A Compose Desktop app builds and runs; `./kotlin do packageDesktop -m desktopApp` produces a DMG or DEB. Monitoring pauses while the window is minimized, the same as leaving the foreground on mobile. The time that the machine sleeps counts as not monitored, not as loss. Windows is out: Winsock has no unprivileged ICMP socket, so there is no MSI target. |

## Privacy

No telemetry, no analytics, no crash reporter, no ads, no account, no backend.

Pingy sends ICMP probes to the hosts you add, plus a DNS lookup when you type a name
instead of a numeric address. It monitors nothing until you ask it to, and nothing
leaves your device beyond those probes. Targets you mark as remembered are stored
locally in app-private storage. Full details in
[PRIVACY_POLICY.md](PRIVACY_POLICY.md).

The Android app has two permissions, and Android grants both at install without a
question: `INTERNET` to send probes, and `ACCESS_NETWORK_STATE` to notice that the
device moved to another network.

No credentials or keystore files are ever committed: `local.properties`,
`keystore.properties`, `*.jks`, and the `keystore/` directory are all `.gitignore`d.

## Building

Pingy builds with the [Kotlin Toolchain](https://github.com/JetBrains/kotlin-toolchain).
The `./kotlin` script in the repository root downloads the toolchain, its JDKs and
Kotlin/Native on first use. There is no Gradle build.

**Requirements**

- The Android SDK, with `ANDROID_HOME` set to its folder. The Android build also
  needs the SDK packages `ndk;30.0.16248370` and `cmake;4.1.2`, the versions in
  `androidApp/module.yaml`.
- A C compiler on the `PATH` (`cc`). It builds the JNI library of the desktop
  app and the C tests.
- Xcode 26+ for iOS. Compose Multiplatform links against `UIUtilities`, which
  the Xcode 16.x SDKs do not ship. The simulator target is arm64 only, so
  building for a simulator needs an Apple Silicon Mac.

**Android**

```
./kotlin build -m androidApp -p android
```

The debug APK is in `build/tasks/_androidApp_buildAndroidDebug/`. The debug
build uses the automatic debug key and has the same application ID as the
release build.

```
./kotlin package -m androidApp
```

That builds the release bundle (AAB) and prints its path. Release signing reads
`keystore.properties` in the repository root, which is `.gitignore`d. A relative
`storeFile` starts at `androidApp/`:

```
storeFile=../keystore/pingykey.jks
storePassword=...
keyAlias=...
keyPassword=...
```

Without that file the bundle stays unsigned. `./kotlin build -m androidApp -p android -v release`
builds the release APK. Both release builds print a warning when
`keystore.properties` or a file in `keystore/` can be read by other accounts on
the machine. The fix is `chmod 600` on that file.

**Desktop**

```
./kotlin run -m desktopApp
```

```
./kotlin do packageDesktop -m desktopApp
```

That produces an ad-hoc signed DMG on macOS or a DEB on Linux, in
`build/desktop/desktopApp/`. This is fine for running locally and not fine for
handing to somebody else: macOS Gatekeeper refuses a normal download of an
unsigned app, and a local launch never shows that. For a build other people can
install, set these and run the same command:

| Variable | What it is |
|:---|:---|
| `PINGY_MAC_SIGN` | `1` to turn signing on |
| `PINGY_MAC_IDENTITY` | the Developer ID Application identity |
| `PINGY_APPLE_ID` | the Apple ID used for notarization |
| `PINGY_APPLE_APP_PASSWORD` | an app-specific password for it |
| `PINGY_APPLE_TEAM` | the team identifier |

Then notarize and check the result before publishing it. The first command
builds the signed DMG again, sends it to Apple and staples the ticket to it:

```
./kotlin do notarizeDesktop -m desktopApp
```

```
spctl --assess --type open --context context:primary-signature -v build/desktop/desktopApp/Pingy-1.0.0.dmg
```

**iOS**

```
./kotlin build -m iosApp -p iosSimulatorArm64
```

The simulator app is in
`build/tasks/_iosApp_buildIosAppIosSimulatorArm64Debug/bin/Debug-iphonesimulator/`.
You can also open `iosApp/module.xcodeproj` and press Run. No CocoaPods step: the
"Build Kotlin" phase inside the Xcode project runs `./kotlin` to build the Kotlin
framework.

**App version**

The app name, version and app IDs live in one place:
`app-identity.module-template.yaml`. [KiteConfig](https://github.com/yuroyami/KiteConfig)
reads that file and generates `kiteconfig.generated.KiteBuildConfig` for the shared
code. To release a new version:

1. Change `version` in `app-identity.module-template.yaml`.
2. Change `versionName` and `versionCode` in `androidApp/module.yaml` to match. The
   Kotlin Toolchain does not let a plugin set them.
3. Run `./kotlin do kiteSyncIos`. It writes the version, the build number and the
   bundle ID into the Xcode project.
4. Run `./kotlin check kiteAndroid kiteIos`. It fails when the Android or the Xcode
   values differ from the template, and it prints the values to write.
5. Commit the changed files.

KiteConfig does not set the app name on each platform. Keep `android:label` in
`androidApp/src/AndroidManifest.xml` and `PRODUCT_NAME` in the Xcode project equal to
the template by hand. The desktop installer has its own version (`packageVersion` in
`desktopApp/module.yaml`), because jpackage needs a first number above 0.

The `kiteconfig` folder holds the KiteConfig plugin module, version 3.3.0. Do not edit
the files in it. To update KiteConfig, run its install script in the project folder:

```
curl -fsSL https://raw.githubusercontent.com/yuroyami/KiteConfig/main/toolchain/install-kiteconfig.sh | bash
```

**Legal texts**

`shared/composeResources/files/legal/` holds copies of `LICENSE`, `NOTICE`,
`THIRD_PARTY_NOTICES.md`, `PRIVACY_POLICY.md` and `licenses/`, so every platform
ships them. After you change one of them, write the copies again and commit
them:

```
./kotlin do syncLegalTexts
```

`./kotlin check legalTexts` fails when a copy is not current.

## Dependencies

Every library file the build downloads is pinned by SHA-256 in
`dependency-checksums.txt`. Run the check after a build:

```
python3 scripts/verify_dependencies.py
```

A mirror that serves different bytes fails the check instead of ending up in a
release. CI runs it in every job.

The catch: the list has to be written again whenever a version changes, or the
check fails with a line for each file it does not know. Build every platform
first, so that every file is in the toolchain cache, then write the list:

```
./kotlin build
python3 scripts/verify_dependencies.py --write
```

The list covers the libraries of the project. It does not cover the tools that
the toolchain downloads for itself, such as its JDKs and Kotlin/Native. The
`kotlin` script checks the toolchain archive with the SHA-256 that it carries.

## Tests

```
./kotlin test -m shared -p jvm -p iosSimulatorArm64
./kotlin check nativeTest
```

The engine suite runs against real loopback sockets on both the JVM and
Kotlin/Native, because a socket bug that shows up on one runtime can be
completely invisible on the other. `nativeTest` compiles the shared C core with
AddressSanitizer and UndefinedBehaviorSanitizer and exercises the packet format,
checksum and parser directly.

On Linux the loopback tests need unprivileged ping sockets:

```
sudo sysctl -w net.ipv4.ping_group_range="0 2147483647"
```

Android Lint runs as a small tool on the debug build:

```
./kotlin build -m androidApp -p android
./kotlin run -m android-lint -- androidApp
```

CI runs in three workflows, and each one fails if no tests were executed:

| Workflow | When | What |
|:---|:---|:---|
| `ci.yml` | every push and pull request, unless it only changes the README or other repository documents | desktop and C tests, debug APK, Android Lint |
| `ios.yml` | a change to the iOS app, the iOS sources, the C core or the build files | Kotlin/Native tests, simulator app |
| `release.yml` | a published release | both of the above, then every package |

[RELEASING.md](RELEASING.md) lists the checks on real devices for each release.

## Feedback

[Open an issue](https://github.com/yuroyami/PINGY/issues/new) or [start a discussion](https://github.com/yuroyami/PINGY/discussions).

---

<p align="center">
  <sub>Licensed under <a href="https://www.gnu.org/licenses/agpl-3.0.en.html">AGPL-3.0</a></sub>
</p>
