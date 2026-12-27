# Contributing to Pingy

Open work lives in [GitHub issues](https://github.com/yuroyami/PINGY/issues). Start each change from an issue, and close it with `Fixes #n` in the commit body.

## Building

Pingy builds with the [Kotlin Toolchain](https://github.com/JetBrains/kotlin-toolchain).
The `./kotlin` script in the repository root downloads the toolchain, its JDKs and
Kotlin/Native on first use. There is no Gradle build.

### Requirements

- The Android SDK, with `ANDROID_HOME` set to its folder. The Android build also
  needs the SDK packages `ndk;30.0.16248370` and `cmake;4.1.2`, the versions in
  `androidApp/module.yaml`.
- A C compiler on the `PATH` (`cc`). It builds the JNI library of the desktop
  app and the C tests.
- Xcode 26+ for iOS. Compose Multiplatform links against `UIUtilities`, which
  the Xcode 16.x SDKs do not ship. The simulator target is arm64 only, so
  building for a simulator needs an Apple Silicon Mac.

### Android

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

### Desktop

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

### iOS

```
./kotlin build -m iosApp -p iosSimulatorArm64
```

The simulator app is in
`build/tasks/_iosApp_buildIosAppIosSimulatorArm64Debug/bin/Debug-iphonesimulator/`.
You can also open `iosApp/module.xcodeproj` and press Run. No CocoaPods step: the
"Build Kotlin" phase inside the Xcode project runs `./kotlin` to build the Kotlin
framework.

### App version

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

The `kiteconfig` folder holds the KiteConfig plugin module. Do not edit
the files in it. To update KiteConfig, run its install script in the project folder:

```
curl -fsSL https://raw.githubusercontent.com/yuroyami/KiteConfig/main/toolchain/install-kiteconfig.sh | bash
```

### Legal texts

`shared/composeResources/files/legal/` holds copies of `LICENSE`, `NOTICE`,
`THIRD_PARTY_NOTICES.md`, `PRIVACY_POLICY.md` and `licenses/`, so every platform
ships them. After you change one of them, write the copies again and commit
them:

```
./kotlin do syncLegalTexts
```

`./kotlin check legalTexts` fails when a copy is not current.

## Checks before a commit

Run the local check for every change under `shared/`:

```bash
./kotlin test -m shared -p jvm
./kotlin check nativeTest legalTexts kiteAndroid kiteIos
./kotlin task :shared:linkIosSimulatorArm64TestDebug
```

The last command links the iOS test binary and boots no simulator. CI runs the iOS suite when the iOS app, the iOS sources, the C core or the build files change, and before every release.

After a change under `shared/native/` or `shared/cinterop@ios/`, also run the Linux header check. A Mac never compiles the `__linux__` branches, and its C library does not hide POSIX names the way glibc does. Kotlin/Native keeps real glibc headers in its cache:

```bash
SR=~/.konan/dependencies/x86_64-unknown-linux-gnu-gcc-8.3.0-glibc-2.19-kernel-4.9-2/x86_64-unknown-linux-gnu/sysroot
cc --target=x86_64-unknown-linux-gnu --sysroot="$SR" -std=gnu11 -Wall -Wextra -Werror -fsyntax-only \
  -Ishared/cinterop@ios/include shared/native/test/icmp_core_test.c
```

No output means it passed. If the folder is missing, say so in the pull request; CI gives the first Linux build.

A change to the iOS shell also needs the device build, with no simulator:

```bash
xcodebuild -project iosApp/module.xcodeproj -scheme app -configuration Debug -sdk iphoneos -destination 'generic/platform=iOS' CODE_SIGNING_ALLOWED=NO build
```

## Run the tests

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

## Write tests

- Write the test first. Watch it fail for the reason the issue gives, then make it pass.
- Tests that use real time (`Thread.sleep`, `runBlocking` with `delay`) go in `shared/test@jvm`. Everything else goes in `shared/test`, so it runs on both runtimes.
- A test never needs a reply from the internet. Use `127.0.0.1`, `::1`, or an address that never answers, such as `192.0.2.1`.
- Never make a test pass by deleting its assertion or by skipping it on CI.
- `ScreenPixelsTest` and `PingyUiTest` draw whole screens and compare them with the pictures in `build/ui-baseline/`. Git ignores that folder, because fonts differ between machines. The first run records the pictures and reports the tests as skipped, so run the tests once before you change the UI.
- When a picture differs, the test writes the old picture, the new one and the difference to `build/ui-failures/`. When the change is wanted, delete that one picture from `build/ui-baseline/` and run the test again.

## Strings

- Every new user-facing text is a field in `shared/src/com/yuroyami/pingy/i18n/Strings.kt`. It gets a value in all 21 catalogues in the same change. Keep every placeholder.
- Add each new plain `String` field to `LocalesTest.fields()`, and each new lambda to `placeholders_survive_translation()`.
- Stats strip labels have 10 characters or fewer.

## Code

- The C core stays one header, `shared/cinterop@ios/include/icmp_core.h`. It must compile with the NDK, the host `cc` and Kotlin/Native cinterop. Use `static inline`, and keep JNI out of the header.
- `ProbeHub` runs one loop for all targets, and only that loop touches a `ProbeSession`. Code on another thread posts a command to it.
- `Cockpit` holds the state of the app for the whole process. A window, an activity or a view controller only shows it.
- Colours, text styles and sizes come from `PingyTheme` and `PingyDimens`. A composable has no colour value of its own.
- Add no dependency without a reason. A new or changed dependency needs `dependency-checksums.txt` written again with the commands under [Dependencies](#dependencies).
- Keep the current playful design and change it in small steps. Every new animation reads `PingyTheme.motion` and skips the motion when `reduced` is true.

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

## Writing

- No em dashes in comments, docs, UI text or commit messages. The `—` that stands for a missing number in the stats strip stays.
- Comments are one or two lines and say why, not what.
- Text that people read uses short sentences, active voice, one name per thing and plain words.
- Commit subjects use the existing prefix style, for example `fix(engine): ...` or `feat(ios): ...`.
