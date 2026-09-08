<p align="center">
  <img src="https://github.com/yuroyami/PINGY/blob/master/androidApp/src/main/ic_launcher-playstore.png" width="120" alt="Pingy">
</p>

<h1 align="center">Pingy</h1>

<p align="center">Ping graphs that redraw as fast as the replies come back.</p>

<p align="center">
  <img src="https://img.shields.io/badge/Android-8.0+-a4c639?logo=android&logoColor=white" alt="Android 8.0+">
  <img src="https://img.shields.io/badge/iOS-16.0+-555?logo=apple&logoColor=white" alt="iOS 16.0+">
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
lands, and disappears the moment the probe times out.

## Features

- **Many hosts at once**: one panel per host, up to 24 side by side.
- **Live sliders**: packet size (16 to 480 bytes), time window (1 to 30 s), graph
  ceiling, graph height, zoom curve. Every change applies to the very next probe.
  Nothing restarts.
- **Adaptive cadence**: the next probe leaves as soon as the previous reply arrives,
  or when it times out at 3 s. A 10 ms floor stops a sub-millisecond LAN target from
  being hit a thousand times a second. Faster links give you more samples per second.
- **Rolling stats**: average, jitter, loss, dead-time share, and the low-to-high
  range, all on screen at once. Attempts that never left your device (no DNS
  answer, no route, no socket) are reported on their own and never counted as
  packet loss.
- **Domain or IP**: a name is resolved once per panel, not once per probe.
- **Quick presets**: Cloudflare, Google, Quad9, OpenDNS, your LAN gateway.
- **No telemetry**: no analytics, no crash reporter, no ads, no account.

## Platform Support

| Target | Status |
|:---|:---|
| **Android** | 8.0 (API 26) and above |
| **iOS** | 16.0 and above |
| **Desktop (JVM)** | macOS and Linux. A Compose Desktop app builds and runs; `packageDistributionForCurrentOS` produces a DMG or DEB. Monitoring pauses while the window is minimized, the same as leaving the foreground on mobile. Sleep and wake are not detected, so a machine suspending shows up as an ordinary gap. Windows is out: Winsock has no unprivileged ICMP socket, so there is no MSI target. |

## Privacy

No telemetry, no analytics, no crash reporter, no ads, no account, no backend.

Pingy sends ICMP probes to the hosts you add, plus a DNS lookup when you type a name
instead of a numeric address. It monitors nothing until you ask it to, and nothing
leaves your device beyond those probes. Targets you mark as remembered are stored
locally in app-private storage. Full details in
[PRIVACY_POLICY.md](PRIVACY_POLICY.md).

Android asks for one permission, `INTERNET`. No
credentials or keystore files are ever committed: `local.properties`, `*.jks`, and
the `keystore/` directory are all `.gitignore`d.

## Building

**Requirements**

- Android Studio 2025.3.1+ (Kotlin 2.4, Gradle 9.4)
- JDK 21 (the Gradle toolchain fetches it for you)
- Xcode 26+ for iOS. Compose Multiplatform 1.11 links against `UIUtilities`,
  which the Xcode 16.x SDKs do not ship. The simulator target is arm64 only, so
  building for a simulator needs an Apple Silicon Mac.
- CMake 3.22.1+ (the NDK manages it on Android)

**Android**

```
./gradlew :androidApp:assembleDebug
```

Release signing reads three keys from `local.properties`, which is `.gitignore`d:
`keystore.keyAlias`, `keystore.keyPassword`, `keystore.storePassword`. Debug
builds use the automatic debug key and need no keystore.

**Desktop**

```
./gradlew :desktopApp:packageDistributionForCurrentOS
```

That produces an ad-hoc signed DMG or DEB, which is fine for running locally
and not fine for handing to somebody else: macOS Gatekeeper refuses a normal
download of an unsigned app, and a local launch never shows that. For a build
other people can install, set these and run the same command:

| Variable | What it is |
|:---|:---|
| `PINGY_MAC_SIGN` | `1` to turn signing on |
| `PINGY_MAC_IDENTITY` | the Developer ID Application identity |
| `PINGY_APPLE_ID` | the Apple ID used for notarization |
| `PINGY_APPLE_APP_PASSWORD` | an app-specific password for it |
| `PINGY_APPLE_TEAM` | the team identifier |

Then notarize and check the result before publishing it:

```
./gradlew :desktopApp:notarizeDmg
```

```
spctl --assess --type open --context context:primary-signature -v Pingy-1.0.0.dmg
```

**iOS**

```
open iosApp/iosApp.xcodeproj
```

No CocoaPods step. A Gradle build phase inside the Xcode project builds and embeds
the Kotlin framework, so opening the project and pressing Run is enough.

## Dependencies

Every artifact the build downloads is pinned by SHA-256 in
`gradle/verification-metadata.xml`, so a mirror serving different bytes fails
the build instead of ending up in a release.

The catch: the file has to be regenerated whenever a version changes, or the
build stops with a verification error naming the artifact it did not expect.

```
./gradlew --refresh-dependencies --write-verification-metadata sha256 :shared:jvmTest :shared:iosSimulatorArm64Test :shared:nativeTest :shared:linkReleaseFrameworkIosArm64 :androidApp:assembleRelease :androidApp:bundleRelease :androidApp:lintDebug :desktopApp:packageDistributionForCurrentOS buildEnvironment
```

The task list matters. Anything a task never resolves does not get an entry, and
the missing entry only shows up later as a failed build.

## Tests

```
./gradlew :shared:jvmTest :shared:iosSimulatorArm64Test :shared:nativeTest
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

CI runs all three suites on every push and fails if no tests were executed.

## Feedback

[Open an issue](https://github.com/yuroyami/PINGY/issues/new) or [start a discussion](https://github.com/yuroyami/PINGY/discussions).

---

<p align="center">
  <sub>Licensed under <a href="https://www.gnu.org/licenses/agpl-3.0.en.html">AGPL-3.0</a></sub>
</p>
