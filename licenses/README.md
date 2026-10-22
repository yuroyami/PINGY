# Where these licenses come from

These are the master copies of every license text that ships inside Pingy.
`shared/composeResources/files/legal/` holds a copy of each one, so Android, iOS
and desktop all package the same texts. `./kotlin check legalTexts` fails when a
copy differs from its master here. CI checks the copies inside the APK, the
desktop jar and the simulator app against these files. The app reads them from
its own resources rather than opening a browser.

## Native graphics inventory

Compose Multiplatform `1.13.0-alpha02` resolves Skiko `0.153.0`. The inventory
below was taken against Skia tag `m153-e63f5d6129`, full commit
`e63f5d612988fa982c5a75496c7cfc19103eae64`. The Apple arm64 bundle of that tag
is:

```text
https://github.com/JetBrains/skia/releases/download/m153-e63f5d6129/Skia-m153-e63f5d6129-ios-Release-arm64.zip
SHA-256 1d7fef68a4351851f81553f07b926f2cbee29d46b795986b71a3fd0c633b36c7
```

The SHA-256 is the digest that GitHub publishes for the archive. The m153
archive itself was not opened.

Two sources feed this list. The linked libraries come from the Skia libraries
that Skiko's build script declares (`skiko/build.gradle.kts` at tag `v0.153.0`),
and the pinned source revisions come from the Skia tag's `DEPS` file. Reading
the static libraries inside the archive is a third, independent check that the
components below are all really in there.

| Component | Revision in Skia `DEPS` | License file |
|:---|:---|:---|
| Skia | `e63f5d612988fa982c5a75496c7cfc19103eae64` | `SKIA-BSD-3-CLAUSE.txt` |
| HarfBuzz | `9cb1fee51069b206effb4736e443b038d230789d` | `HARFBUZZ-OLD-MIT.txt` |
| ICU | `d578f2e8b7bd5938e21cfb6bf15c079e0aa5b738` | `ICU-UNICODE-3.0.txt` |
| libpng | `d5515b5b8be3901aac04e5bd8bd5c89f287bcd33` | `LIBPNG-2.0.txt` |
| libjpeg-turbo | `e14cbfaa85529d47f9f55b0f104a579c1061f9ad` | `LIBJPEG-TURBO.txt` |
| WebP | `845d5476a866141ba35ac133f856fa62f0b7445f` | `WEBP-BSD-3-CLAUSE.txt` |
| Wuffs | `e3f919ccfe3ef542cfc983a82146070258fb57f8` | `WUFFS-APACHE-2.0.txt` |
| Expat | `6154446fccefbf3ca644894f598969113b0c7bcd` | `EXPAT-MIT.txt` |
| zlib | `646b7f569718921d7d4b5b8e22572ff6c76f2596` | `ZLIB.txt` |
| PIEX | `bb217acdca1cc0c16b704669dd6f91a1b509c406` | `PIEX-APACHE-2.0.txt` |
| DNG SDK | `dbe0a676450d9b8c71bf00688bb306409b779e90` | `ADOBE-DNG-SDK.txt` |

Wuffs has no static library of its own in Skiko's list: Skia builds it into
`libskia.a`.

## Update procedure

When Compose or Skiko changes:

1. Resolve the exact Skiko version and its `dependencies.skia` tag. The
   version is in `./kotlin show dependencies -m desktopApp --filter org.jetbrains.skiko:skiko-awt`,
   and the tag is in `skiko/gradle.properties` of that Skiko tag.
2. Inspect Skiko's native linker list and the matching Skia binary archive.
   Do not work out the inventory from the resolved dependencies alone.
3. Read the matching Skia `DEPS` revisions, then replace the license texts
   straight from those exact upstream commits.
4. Update `THIRD_PARTY_NOTICES.md` and this file.
5. Run `./kotlin do syncLegalTexts`. It copies the legal texts and every license
   into `shared/composeResources/files/legal/`, which all apps ship.
6. Build both distributables and verify the legal files inside the final APK,
   AAB, simulator app, and device app.
