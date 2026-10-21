# Contributing to Pingy

Open work lives in [GitHub issues](https://github.com/yuroyami/PINGY/issues). Start each change from an issue, and close it with `Fixes #n` in the commit body.

## Checks before a commit

Run the local check for every change under `shared/`:

```bash
./gradlew :shared:jvmTest :shared:nativeTest :shared:linkDebugTestIosSimulatorArm64
```

The last task links the iOS test binary and boots no simulator. CI runs the iOS suite.

After a change under `shared/native/`, also run the Linux header check. A Mac never compiles the `__linux__` branches, and its C library does not hide POSIX names the way glibc does. Kotlin/Native keeps real glibc headers in its cache:

```bash
SR=~/.konan/dependencies/x86_64-unknown-linux-gnu-gcc-8.3.0-glibc-2.19-kernel-4.9-2/x86_64-unknown-linux-gnu/sysroot
cc --target=x86_64-unknown-linux-gnu --sysroot="$SR" -std=gnu11 -Wall -Wextra -Werror -fsyntax-only \
  -Ishared/native shared/native/test/icmp_core_test.c
```

No output means it passed. If the folder is missing, say so in the pull request; CI gives the first Linux build.

A change to the iOS shell also needs the device build, with no simulator:

```bash
xcodebuild -project iosApp/iosApp.xcodeproj -scheme iosApp -configuration Debug -sdk iphoneos -destination 'generic/platform=iOS' CODE_SIGNING_ALLOWED=NO build
```

## Tests

- Write the test first. Watch it fail for the reason the issue gives, then make it pass.
- Tests that use real time (`Thread.sleep`, `runBlocking` with `delay`) go in `shared/src/jvmTest`. Everything else goes in `shared/src/commonTest`, so it runs on both runtimes.
- A test never needs a reply from the internet. Use `127.0.0.1`, `::1`, or an address that never answers, such as `192.0.2.1`.
- Never make a test pass by deleting its assertion or by skipping it on CI.

## Strings

- Every new user-facing text is a field in `shared/src/commonMain/kotlin/com/yuroyami/pingy/i18n/Strings.kt`. It gets a value in all 21 catalogues in the same change. Keep every placeholder.
- Add each new plain `String` field to `LocalesTest.fields()`, and each new lambda to `placeholders_survive_translation()`.
- Stats strip labels have 10 characters or fewer.

## Code

- The C core stays one header, `shared/native/icmp_core.h`. It must compile with the NDK, the host `cc` and Kotlin/Native cinterop. Use `static inline`, and keep JNI out of the header.
- Add no dependency without a reason. A new or changed dependency needs `gradle/verification-metadata.xml` regenerated with the command in the README "Dependencies" section.
- Keep the current playful design and change it in small steps. Every new animation calls `reduceMotion()` from `ui/ReduceMotion.kt` and skips the motion when it returns true.

## Writing

- No em dashes in comments, docs, UI text or commit messages. The `—` that stands for a missing number in the stats strip stays.
- Comments are one or two lines and say why, not what.
- Text that people read uses short sentences, active voice, one name per thing and plain words.
- Commit subjects use the existing prefix style, for example `fix(engine): ...` or `feat(ios): ...`.
