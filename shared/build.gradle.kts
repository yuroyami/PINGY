
plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.android.kmp.library)
    alias(libs.plugins.compose.plugin)
    alias(libs.plugins.compose.compiler)
    alias(libs.plugins.kotlin.serialization)
}

kotlin {
    jvmToolchain(21)

    compilerOptions {
        // Backing fields and context parameters are stable language features
        // since Kotlin 2.4; only the expect/actual-classes opt-in remains.
        freeCompilerArgs.addAll(
            "-Xexpect-actual-classes",
        )
    }

    android {
        namespace = "com.yuroyami.pingy"
        compileSdk = providers.gradleProperty("android.compileSdk").get().toInt()
        minSdk = providers.gradleProperty("android.minSdk").get().toInt()
        androidResources { enable = true }
    }

    // JVM (desktop) target: library-only, no UI entry point. Exists to let us
    // share the JNI-based ICMP engine with any future desktop driver. The host
    // toolchain compiles `native/icmp_ping.c` into `libpingy_icmp.{dylib,so}`
    // via the `buildJvmNative` Exec task below, bundled into the jar under
    // `/native/{darwin,linux}-{arm64,x86_64}/`, and extracted at first use by
    // `com.yuroyami.pingy.utils.NativeIcmpPing`.
    jvm()

    // Activating iOS targets (iosMain)
    listOf(
        iosSimulatorArm64(), //We enable this only if we're planning to test on a simulator
        iosArm64()
    ).forEach {
        it.compilations.getByName("main") {
            @Suppress("unused") val nsKVO by cinterops.creating {
                defFile("src/nativeInterop/cinterop/NSKeyValueObserving.def")
            }
            @Suppress("unused") val icmpPing by cinterops.creating {
                defFile("src/nativeInterop/cinterop/IcmpPing.def")
                // The .def includes shared/native/icmp_core.h, the one protocol
                // implementation Android, the JVM and iOS all compile.
                compilerOpts("-I${projectDir}/native")
            }
        }
    }

    // iOS configuration. KiteSSOT handles pbxproj version/bundleId/appName
    // propagation via the `syncIosConfig` task hooked into framework linking.
    //
    // Direct framework embedding rather than CocoaPods. The Podfile consumed
    // exactly one pod, this project's own `shared` framework, so CocoaPods was
    // never providing a dependency; it was only a mechanism for getting the
    // Kotlin framework into the app. That mechanism cost a Ruby toolchain, a
    // generated Pods directory and podspec that kept landing in commits, three
    // extra Xcode build phases, two injected xcconfigs, and a `pod install` step
    // in CI that has to run after a Gradle task to work at all.
    //
    // SPM was considered and rejected: it solves distributing a framework to
    // other projects, and there is one local consumer in this same repository.
    targets.withType<org.jetbrains.kotlin.gradle.plugin.mpp.KotlinNativeTarget>().configureEach {
        binaries.framework {
            baseName = "shared"
            isStatic = false
        }
    }

    sourceSets {
        all {
            languageSettings {
                optIn("org.jetbrains.compose.resources.ExperimentalResourceApi")
                optIn("androidx.compose.material3.ExperimentalMaterial3Api")
                optIn("androidx.compose.ui.ExperimentalComposeUiApi")
                optIn("kotlin.RequiresOptIn")
                optIn("kotlin.experimental.ExperimentalNativeApi")
                optIn("kotlin.uuid.ExperimentalUuidApi")
                optIn("kotlin.ExperimentalUnsignedTypes")
                optIn("kotlin.ExperimentalStdlibApi")
                optIn("kotlin.io.encoding.ExperimentalEncodingApi")
                optIn("androidx.compose.material3.ExperimentalMaterial3ExpressiveApi")
                optIn("kotlin.time.ExperimentalTime")
                // cinterop markers. These only exist on Apple targets, so
                // Android and JVM compiles emit one "unresolved opt-in marker"
                // warning each. Scoping them to nativeMain is not an option:
                // Kotlin requires a source set and its dependents to declare
                // the same opt-in set, so it would have to be repeated on every
                // leaf. Two known warnings is the smaller cost.
                optIn("kotlinx.cinterop.ExperimentalForeignApi")
                optIn("kotlinx.cinterop.BetaInteropApi")
            }
        }

        commonMain.dependencies {
            /* Forcing Kotlin libs to match the compiler */
            implementation(libs.kotlin.stdlib)

            /* Explicitly specifying a newer coroutines version */
            implementation(libs.kotlin.coroutines.core)

            /* Official JetBrains Kotlin Date 'n time manager (i.e: generating date from epoch) */
            implementation(libs.kotlinx.datetime)

            /* JSON codec for persisted panel specs */
            implementation(libs.kotlinx.serialization.json)

            /* Preferences DataStore (KMP core) for cross-session persistence */
            implementation(libs.androidx.datastore.preferences)

            /* Compose core dependencies */
            implementation(libs.bundles.compose.multiplatform)

            /* ViewModel support */
            implementation(libs.compose.viewmodel)

            /* Navigation support with the modern nav3 library */
            implementation(libs.bundles.navigation3)

            /* Logging */
            implementation(libs.logging.kermit)

            /* Localization. Runtime API only, no annotation processor: KSP
               trails new Kotlin releases and translations should not be
               coupled to that. */
            implementation(libs.lyricist)
        }

        androidMain.dependencies {
            /* Backward compatibility APIs from Google's Jetpack AndroidX */
            /* Contains AndroidX Libs: Core (+CoreSplashScreen +CorePiP), AppCompat, Activity Compose, DocumentFile */
            implementation(libs.bundles.jetpack.androidx.extensions)

            /* Extended coroutine support for Android threading */
            implementation(libs.kotlin.coroutines.android)
        }

        iosMain.dependencies {
            /* Nothing needed here */
        }

        commonTest.dependencies {
            implementation(libs.kotlin.test)
            implementation(libs.kotlin.coroutines.test)
        }

        jvmMain.dependencies {
            /* Desktop flavor of coroutines: Dispatchers.IO etc. */
            implementation(libs.kotlin.coroutines.core)
        }
    }
}

// The canonical legal texts, staged into the shared Compose resources so every
// platform ships them. Only Android used to package them, which left the iOS
// and desktop artifacts without the licence the app is distributed under.
val composeResourcesRoot = layout.buildDirectory.dir("generated/composeResources")

val stageComposeResources = tasks.register<Sync>("stageComposeResources") {
    group = "build"
    description = "Stage the checked-in Compose resources together with the canonical legal texts"

    // The plugin takes exactly one resources root, so the checked-in artwork
    // and font are staged alongside the generated legal texts rather than
    // being replaced by them.
    from(layout.projectDirectory.dir("src/commonMain/composeResources"))

    from(rootProject.layout.projectDirectory.file("LICENSE")) { into("files/legal") }
    from(rootProject.layout.projectDirectory.file("NOTICE")) { into("files/legal") }
    from(rootProject.layout.projectDirectory.file("THIRD_PARTY_NOTICES.md")) { into("files/legal") }
    from(rootProject.layout.projectDirectory.file("PRIVACY_POLICY.md")) { into("files/legal") }
    // Dependency licences keep their own folder so a viewer can address them
    // by a predictable path.
    from(rootProject.layout.projectDirectory.dir("licenses")) { into("files/legal/licenses") }

    into(composeResourcesRoot)
}

compose.resources {
    // The task provider carries the dependency, so the copy runs before the
    // resources are packed.
    customDirectory(
        sourceSetName = "commonMain",
        directoryProvider = stageComposeResources.map { composeResourcesRoot.get() },
    )
}

// Protocol tests for the shared C core, with ASan and UBSan on. The Kotlin
// suites cover the engine; this covers the packet code underneath it, where an
// alignment or bounds mistake is invisible until it corrupts something.
val nativeTest = tasks.register<Exec>("nativeTest") {
    group = "verification"
    description = "Compile and run the icmp_core protocol tests under ASan and UBSan"

    val source = layout.projectDirectory.file("native/test/icmp_core_test.c")
    val header = layout.projectDirectory.file("native/icmp_core.h")
    val binary = layout.buildDirectory.file("nativeTest/icmp_core_test")

    inputs.file(source)
    inputs.file(header)
    outputs.file(binary)

    doFirst { binary.get().asFile.parentFile.mkdirs() }

    commandLine(
        "sh", "-c",
        "cc -std=c11 -Wall -Wextra -Werror -fsanitize=address,undefined " +
            "-I${projectDir}/native -o ${binary.get().asFile} ${source.asFile} && " +
            "${binary.get().asFile}",
    )
}

tasks.named("check") { dependsOn(nativeTest) }

// Host-OS compile of the unprivileged-ICMP JNI shim for the JVM target.
// Android compiles the same C source via CMake/NDK (see
// `androidApp/src/main/cpp/CMakeLists.txt`); here we just shell out to `cc`,
// which resolves to clang on macOS and gcc on Linux. The resulting shared
// library is written into `src/jvmMain/resources/native/<plat>-<arch>/` so
// `jvmProcessResources` picks it up and packages it into the jar.
//
// Windows is skipped entirely: Winsock has no SOCK_DGRAM+IPPROTO_ICMP, so
// NativeIcmpPing returns null there instead.
run {
    val hostOs = org.gradle.internal.os.OperatingSystem.current()
    val hostArch = System.getProperty("os.arch").lowercase()
    val platformSpec: Triple<String, String, String>? = when {
        hostOs.isMacOsX -> Triple("darwin", "dylib", "darwin")
        hostOs.isLinux -> Triple("linux", "so", "linux")
        else -> null
    }
    val archDir: String? = when {
        hostArch.contains("aarch64") || hostArch.contains("arm64") -> "arm64"
        hostArch.contains("x86_64") || hostArch.contains("amd64") -> "x86_64"
        else -> null
    }

    if (platformSpec != null && archDir != null) {
        val (platformDir, libExt, jniInclude) = platformSpec

        // Output goes to build/, never back into src/. Writing a compiled binary
        // into the source tree made it a tracked artifact: the committed dylib
        // carried an absolute developer path as its install name, declared a
        // minimum macOS of whatever the build machine happened to run, and was
        // only ad-hoc signed. None of that is distributable.
        val outDir = layout.buildDirectory.dir("nativeLibs/native/$platformDir-$archDir")
        val outFile = outDir.map { it.file("libpingy_icmp.$libExt") }

        val buildJvmNative = tasks.register<Exec>("buildJvmNative") {
            group = "build"
            description = "Compile libpingy_icmp for the host JVM"

            val srcFile = layout.projectDirectory.file("native/icmp_ping.c")
            val coreHeader = layout.projectDirectory.file("native/icmp_core.h")

            inputs.file(srcFile)
            inputs.file(coreHeader)
            outputs.file(outFile)

            doFirst { outDir.get().asFile.mkdirs() }

            val javaHome = System.getProperty("java.home")
            val args = mutableListOf(
                "cc", "-shared", "-fPIC", "-O2", "-fvisibility=hidden",
                "-Wall", "-Wextra",
                "-I${projectDir}/native",
                "-I$javaHome/include",
                "-I$javaHome/include/$jniInclude",
            )
            if (hostOs.isMacOsX) {
                // A stable, portable identity instead of the build machine's
                // absolute path and whatever SDK it happened to have.
                args += listOf(
                    "-install_name", "@rpath/libpingy_icmp.dylib",
                    "-mmacosx-version-min=11.0",
                )
            }
            args += listOf("-o", outFile.get().asFile.absolutePath, srcFile.asFile.absolutePath)
            commandLine(args)
        }

        // Packaged into the jar from build/, so `src/jvmMain/resources` stays
        // free of generated binaries.
        sourceSets.named("jvmMain") {
            resources.srcDir(layout.buildDirectory.dir("nativeLibs"))
        }
        tasks.named("jvmProcessResources") { dependsOn(buildJvmNative) }
    }
}
