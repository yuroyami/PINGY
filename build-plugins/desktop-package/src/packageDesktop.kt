package com.yuroyami.pingy.buildplugins.desktoppackage

import org.jetbrains.amper.plugins.Classpath
import org.jetbrains.amper.plugins.CompilationArtifact
import org.jetbrains.amper.plugins.ExecutionAvoidance
import org.jetbrains.amper.plugins.Input
import org.jetbrains.amper.plugins.Output
import org.jetbrains.amper.plugins.TaskAction
import java.nio.file.Path
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream
import kotlin.io.path.ExperimentalPathApi
import kotlin.io.path.Path
import kotlin.io.path.absolutePathString
import kotlin.io.path.copyTo
import kotlin.io.path.createDirectories
import kotlin.io.path.deleteIfExists
import kotlin.io.path.deleteRecursively
import kotlin.io.path.exists
import kotlin.io.path.isDirectory
import kotlin.io.path.isExecutable
import kotlin.io.path.isRegularFile
import kotlin.io.path.listDirectoryEntries
import kotlin.io.path.moveTo
import kotlin.io.path.name
import kotlin.io.path.outputStream
import kotlin.io.path.readBytes
import kotlin.io.path.readLines
import kotlin.io.path.writeBytes
import kotlin.io.path.writeText

private enum class Host(val id: String) { Mac("macos"), Windows("windows"), Linux("linux") }

private val host: Host = System.getProperty("os.name").lowercase().let {
    when {
        "mac" in it -> Host.Mac
        "win" in it -> Host.Windows
        else -> Host.Linux
    }
}

/** The architecture name in Skiko's native file names: `arm64` or `x64`. */
private val arch: String = when (System.getProperty("os.arch").lowercase()) {
    "aarch64", "arm64" -> "arm64"
    else -> "x64"
}

/** The Compose Gradle plugin passed this option to every desktop app. It sets the Swing look and the macOS menu bar. */
private const val SWING_GLOBALS = "-Dcompose.application.configure.swing.globals=true"

/** The prefix of a Developer ID signing identity. */
private const val DEVELOPER_ID = "Developer ID Application: "

/** The entitlements that the Compose Gradle plugin used by default: the JVM needs JIT and unsigned native code. */
private val ENTITLEMENTS = """
    <?xml version="1.0" encoding="UTF-8"?>
    <!DOCTYPE plist PUBLIC "-//Apple//DTD PLIST 1.0//EN" "http://www.apple.com/DTDs/PropertyList-1.0.dtd">
    <plist version="1.0">
    <dict>
        <key>com.apple.security.cs.allow-jit</key>
        <true/>
        <key>com.apple.security.cs.allow-unsigned-executable-memory</key>
        <true/>
        <key>com.apple.security.cs.disable-library-validation</key>
        <true/>
    </dict>
    </plist>
""".trimIndent()

/**
 * The Developer ID identity when `PINGY_MAC_SIGN=1`, or null for an ad hoc signature.
 * `PINGY_MAC_IDENTITY` may hold the full name or only the part after "Developer ID Application: ".
 */
private fun signingIdentity(): String? {
    if (host != Host.Mac || System.getenv("PINGY_MAC_SIGN") != "1") return null
    val identity = System.getenv("PINGY_MAC_IDENTITY").orEmpty().trim()
    check(identity.isNotEmpty()) { "PINGY_MAC_SIGN=1 needs PINGY_MAC_IDENTITY, the Developer ID Application identity." }
    return identity.removePrefix(DEVELOPER_ID)
}

/**
 * Builds the installer of this host into [outputDir]: a DMG on macOS, a DEB on Linux. jpackage comes from
 * the JDK that the toolchain provisioned for [jdkVersion], so the bundled runtime has the same major version
 * as the app's bytecode. On macOS, the app image is built first, the Info.plist keys go into it, and it is
 * signed: ad hoc by default, with the Developer ID and the hardened runtime when `PINGY_MAC_SIGN=1`.
 *
 * Like the Compose Gradle plugin, the task keeps only this host's Skiko library: it removes every native
 * library from the Skiko runtime jars, puts this host's library next to the jars, and points
 * `skiko.library.path` at it.
 */
@OptIn(ExperimentalPathApi::class)
@TaskAction(ExecutionAvoidance.Disabled)
fun packageDesktop(
    @Input settings: DesktopPackageSettings,
    mainClass: String?,
    jdkVersion: Int,
    @Input jar: CompilationArtifact,
    @Input runtimeClasspath: Classpath,
    @Output workDir: Path,
    @Output outputDir: Path,
) {
    check(host != Host.Windows) {
        "No Windows installer: Winsock has no unprivileged ICMP socket, so the app cannot ping on Windows."
    }
    checkNotNull(mainClass) { "Set settings.jvm.mainClass in the module file." }
    val identity = signingIdentity()
    val jpackage = findJdk(jdkVersion).resolve("bin/jpackage")
    workDir.deleteRecursively()
    outputDir.deleteRecursively()
    outputDir.createDirectories()

    // jpackage wants one folder with every jar of the app.
    val input = workDir.resolve("input").createDirectories()
    val jars = (listOf(jar.artifact) + runtimeClasspath.resolvedFiles).distinct().filter { it.name.endsWith(".jar") }
    val names = mutableSetOf<String>()
    var skikoLibraries = 0
    for (file in jars) {
        var name = file.name
        var index = 1
        while (!names.add(name)) name = "${index++}-${file.name}"
        if (file.name.startsWith("skiko-") && "-awt-runtime" in file.name) {
            skikoLibraries += splitSkikoRuntime(file, input.resolve(name), input)
        } else {
            file.copyTo(input.resolve(name))
        }
    }
    check(skikoLibraries > 0 || jars.none { it.name.startsWith("skiko-") && "-awt-runtime" in it.name }) {
        "The Skiko runtime jar has no library for ${host.id}-$arch."
    }

    val common = buildList {
        add("--name"); add(settings.packageName)
        add("--app-version"); add(settings.packageVersion)
        settings.vendor?.let { add("--vendor"); add(it) }
        settings.description?.let { add("--description"); add(it) }
    }
    val javaOptions = buildList {
        add(SWING_GLOBALS)
        addAll(settings.jvmArgs)
        // jpackage's launcher replaces $APPDIR with the folder that holds the jars.
        if (skikoLibraries > 0) add("-Dskiko.library.path=\$APPDIR")
        if (host == Host.Mac) add("-Xdock:name=${settings.packageName}")
    }
    val image = buildList {
        add(jpackage.absolutePathString())
        addAll(common)
        add("--input"); add(input.absolutePathString())
        add("--main-jar"); add(jar.artifact.name)
        add("--main-class"); add(mainClass)
        javaOptions.forEach { add("--java-options"); add(it) }
        if (settings.modules.isNotEmpty()) {
            add("--add-modules"); add(settings.modules.joinToString(","))
        }
        val icon = if (host == Host.Mac) settings.macIcon else settings.linuxIcon
        icon?.let { add("--icon"); add(it.absolutePathString()) }
        if (host == Host.Mac) settings.macBundleId?.let { add("--mac-package-identifier"); add(it) }
        if (host == Host.Linux) settings.linuxPackageName?.let { add("--linux-package-name"); add(it) }
    }

    if (host == Host.Linux) {
        run(image + listOf("--type", "deb", "--dest", outputDir.absolutePathString()))
        println("Installer: ${outputDir.listDirectoryEntries().joinToString()}")
        return
    }

    val images = workDir.resolve("image")
    run(image + listOf("--type", "app-image", "--dest", images.absolutePathString()))
    val app = images.resolve("${settings.packageName}.app")
    val plist = app.resolve("Contents/Info.plist")
    // The Compose Gradle plugin wrote these keys: the app may run on the integrated GPU, and the
    // minimum macOS is 10.13 (jpackage alone writes 10.11).
    run(listOf("/usr/bin/plutil", "-replace", "NSSupportsAutomaticGraphicsSwitching", "-bool", "YES", plist.absolutePathString()))
    val plistKeys = mapOf("LSMinimumSystemVersion" to "10.13") + settings.macInfoPlistKeys
    for ((key, value) in plistKeys) {
        run(listOf("/usr/bin/plutil", "-replace", key, "-string", value, plist.absolutePathString()))
    }

    val signing = if (identity == null) {
        run(listOf("/usr/bin/codesign", "--force", "--deep", "--sign", "-", app.absolutePathString()))
        emptyList()
    } else {
        val entitlements = workDir.resolve("entitlements.plist").apply { writeText(ENTITLEMENTS) }
        // jpackage signs every file of the image, but not the native libraries inside the jars.
        app.resolve("Contents/app").listDirectoryEntries("*.jar").forEach { signNativeLibrariesInJar(it, workDir, identity) }
        listOf("--mac-sign", "--mac-signing-key-user-name", identity, "--mac-entitlements", entitlements.absolutePathString())
    }
    if (signing.isNotEmpty()) {
        // Signs the finished image inside out, with the hardened runtime that notarization needs.
        run(listOf(jpackage.absolutePathString(), "--type", "app-image", "--app-image", app.absolutePathString()) + signing)
    }
    run(
        listOf(jpackage.absolutePathString()) + common +
            listOf("--type", "dmg", "--app-image", app.absolutePathString(), "--dest", outputDir.absolutePathString()) + signing,
    )
    println("App image: $app")
    println("Installer: ${outputDir.listDirectoryEntries().joinToString()}")
    if (identity != null) run(listOf("/usr/bin/codesign", "--verify", "--deep", "--strict", "--verbose=2", app.absolutePathString()))
}

/**
 * Notarizes the DMG in [packageDir] with `notarytool` and staples the ticket to it. It needs the Developer ID
 * build (`PINGY_MAC_SIGN=1`) and PINGY_APPLE_ID, PINGY_APPLE_APP_PASSWORD and PINGY_APPLE_TEAM.
 */
@TaskAction(ExecutionAvoidance.Disabled)
fun notarizeDesktop(
    @Input packageDir: Path,
) {
    check(host == Host.Mac) { "Notarization runs on macOS only." }
    check(signingIdentity() != null) { "Set PINGY_MAC_SIGN=1 and PINGY_MAC_IDENTITY: Apple notarizes only a Developer ID build." }
    val variables = listOf("PINGY_APPLE_ID", "PINGY_APPLE_APP_PASSWORD", "PINGY_APPLE_TEAM").associateWith { System.getenv(it).orEmpty() }
    val missing = variables.filterValues { it.isBlank() }.keys
    check(missing.isEmpty()) { "Notarization needs ${missing.joinToString()}." }
    val dmg = packageDir.listDirectoryEntries("*.dmg").singleOrNull()
        ?: error("Expected one DMG in $packageDir, found ${packageDir.listDirectoryEntries().map { it.name }}.")
    run(
        listOf(
            "/usr/bin/xcrun", "notarytool", "submit", "--wait",
            "--apple-id", variables.getValue("PINGY_APPLE_ID"),
            "--team-id", variables.getValue("PINGY_APPLE_TEAM"),
            "--password", variables.getValue("PINGY_APPLE_APP_PASSWORD"),
            dmg.absolutePathString(),
        ),
        // The command line holds the app-specific password, so the log shows only the tool name.
        echo = false,
    )
    run(listOf("/usr/bin/xcrun", "stapler", "staple", dmg.absolutePathString()))
    println("Notarized and stapled: $dmg")
}

/** Signs each `.dylib` and `.jnilib` entry of [jar] with the Developer ID and the hardened runtime, in place. */
@OptIn(ExperimentalPathApi::class)
private fun signNativeLibrariesInJar(jar: Path, workDir: Path, identity: String) {
    val native = ZipFile(jar.toFile()).use { zip ->
        zip.entries().asSequence().filter { !it.isDirectory && (it.name.endsWith(".dylib") || it.name.endsWith(".jnilib")) }
            .map { it.name }.toList()
    }
    if (native.isEmpty()) return
    val scratch = workDir.resolve("jar-sign/${jar.name}").apply { deleteRecursively(); createDirectories() }
    val signed = native.associateWith { name ->
        val file = scratch.resolve(name.substringAfterLast('/'))
        ZipFile(jar.toFile()).use { zip -> file.writeBytes(zip.getInputStream(zip.getEntry(name)).readBytes()) }
        run(listOf("/usr/bin/codesign", "--force", "--timestamp", "--options", "runtime", "--sign", DEVELOPER_ID + identity, file.absolutePathString()))
        file.readBytes()
    }
    val rewritten = scratch.resolve(jar.name)
    ZipFile(jar.toFile()).use { zip ->
        ZipOutputStream(rewritten.outputStream()).use { out ->
            for (entry in zip.entries()) {
                out.putNextEntry(ZipEntry(entry.name))
                val replacement = signed[entry.name]
                when {
                    replacement != null -> out.write(replacement)
                    !entry.isDirectory -> zip.getInputStream(entry).use { it.copyTo(out) }
                }
                out.closeEntry()
            }
        }
    }
    jar.deleteIfExists()
    rewritten.moveTo(jar)
    println("Signed ${native.size} native libraries in ${jar.name}")
}

/**
 * Copies the Skiko runtime [jar] to [target] without its native libraries, and writes this host's
 * library and its `.sha256` file into [libraryDir]. Returns the number of libraries written.
 * The file name rules are the ones of the Compose Gradle plugin.
 */
private fun splitSkikoRuntime(jar: Path, target: Path, libraryDir: Path): Int {
    var written = 0
    ZipFile(jar.toFile()).use { zip ->
        ZipOutputStream(target.outputStream()).use { out ->
            for (entry in zip.entries()) {
                val fileName = entry.name.removeSuffix(".sha256").substringAfterLast('/')
                val native = fileName == "icudtl.dat" ||
                    (fileName.startsWith("libskiko") && (fileName.endsWith(".so") || fileName.endsWith(".dylib"))) ||
                    (fileName.startsWith("skiko") && fileName.endsWith(".dll"))
                if (!native) {
                    out.putNextEntry(ZipEntry(entry.name))
                    if (!entry.isDirectory) zip.getInputStream(entry).use { it.copyTo(out) }
                    out.closeEntry()
                    continue
                }
                val keep = fileName != "icudtl.dat" && "-${host.id}-$arch" in fileName
                if (!keep) continue
                libraryDir.resolve(entry.name.substringAfterLast('/')).outputStream().use { output ->
                    zip.getInputStream(entry).use { it.copyTo(output) }
                }
                if (!entry.name.endsWith(".sha256")) written++
            }
        }
    }
    return written
}

/**
 * Finds a full JDK with jpackage for [major]: PINGY_PACKAGE_JAVA_HOME, then the JDKs that the toolchain
 * extracted into its cache, then JAVA_HOME.
 */
private fun findJdk(major: Int): Path {
    System.getenv("PINGY_PACKAGE_JAVA_HOME")?.let { return Path(it) }
    val home = System.getProperty("user.home")
    val caches = listOfNotNull(
        "$home/Library/Caches/JetBrains/Kotlin/extract.cache",
        "$home/.cache/JetBrains/Kotlin/extract.cache",
    ).map { Path(it) }.filter { it.isDirectory() }
    // Each archive is extracted to <cache>/<archive>.d/<jdk folder>, with the JDK home there or in Contents/Home.
    val fromCache = caches.asSequence()
        .flatMap { cache -> cache.listDirectoryEntries().filter { it.isDirectory() }.asSequence() }
        .flatMap { archive -> archive.listDirectoryEntries().filter { it.isDirectory() }.asSequence() }
        .flatMap { folder -> sequenceOf(folder, folder.resolve("Contents/Home")) }
        .firstOrNull { it.isJdk(major) }
    val fromJavaHome = System.getenv("JAVA_HOME")?.let { Path(it) }?.takeIf { it.isJdk(major) }
    return fromCache ?: fromJavaHome
        ?: error("No JDK $major with jpackage found. Build the app once with ./kotlin build, or set PINGY_PACKAGE_JAVA_HOME.")
}

private fun Path.isJdk(major: Int): Boolean {
    val release = resolve("release")
    if (!release.isRegularFile()) return false
    val version = release.readLines().firstOrNull { it.startsWith("JAVA_VERSION=") }
        ?.substringAfter('=')?.trim('"') ?: return false
    val jpackage = resolve("bin/jpackage")
    return version.substringBefore('.') == major.toString() && jpackage.exists() && jpackage.isExecutable()
}

private fun run(command: List<String>, echo: Boolean = true) {
    println("> " + if (echo) command.joinToString(" ") else command.take(2).joinToString(" ") + " ...")
    val process = ProcessBuilder(command).redirectErrorStream(true).start()
    process.inputStream.bufferedReader().forEachLine(::println)
    val exit = process.waitFor()
    check(exit == 0) { "Exit code $exit: ${command.first()}" }
}
