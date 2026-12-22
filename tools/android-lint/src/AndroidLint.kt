import com.android.tools.lint.Main
import java.io.File
import java.util.zip.ZipFile
import kotlin.system.exitProcess

/**
 * Runs Android Lint on one Android app module, like `lintDebug` of the Android Gradle plugin.
 *
 * The toolchain has no lint task. This tool describes the app in a lint project file and runs lint on it.
 * The app sources, resources and manifest are linted. The other modules and the libraries are binary
 * dependencies, as with the default `checkDependencies = false`. The library list comes from the debug
 * build of the toolchain, so build the app first: `./kotlin build -p android -m <app>`.
 *
 * Usage: `./kotlin run -m android-lint -- <app module> [lint options]`. Reports go to `build/android-lint/<app>/`.
 * The exit code is 1 when lint finds an error, like `abortOnError`.
 */
fun main(args: Array<String>) {
    val app = args.firstOrNull() ?: fail("Name the app module, for example: ./kotlin run -m android-lint -- androidApp")
    val root =
        generateSequence(File(System.getProperty("user.dir")).absoluteFile) { it.parentFile }
            .firstOrNull { File(it, "project.yaml").isFile }
            ?: fail("Run this tool inside the Pingy project: no project.yaml found.")
    val sdk =
        (System.getenv("ANDROID_HOME") ?: System.getenv("ANDROID_SDK_ROOT"))
            ?.let(::File)
            ?.takeIf { it.isDirectory }
            ?: fail("Set ANDROID_HOME to the Android SDK.")
    val moduleDir = File(root, app)
    if (!File(moduleDir, "module.yaml").readTextOrNull().orEmpty().contains("product: android/app")) {
        fail("$app is not an Android app module.")
    }
    val settings = settingsText(moduleDir)

    // The toolchain builds Android through a generated Gradle project. Its settings file lists every
    // resolved library of the app as an absolute path.
    val build = "./kotlin build -p android -m $app"
    val generated = File(root, "build/tasks/_${app}_buildAndroidDebug/gradle-project/settings.gradle.kts")
    if (!generated.isFile) fail("No Android build of $app found. Run `$build` first.")
    val ownAar = File(root, "build/tasks/_${app}_aarAndroidDebug").path
    val libraries =
        Regex("\"(/[^\"]+\\.(?:jar|aar))\"")
            .findAll(generated.readText())
            .map { File(it.groupValues[1]) }
            // Skip the toolchain's own Gradle plugin jars and the archive of the app itself.
            .filter { "/extra/jars/" !in it.path && !it.path.startsWith(ownAar) && it.isFile }
            .distinctBy { it.absolutePath }
            .toList()
    val sources = sourceFiles(File(moduleDir, "src"))
    // An app without Kotlin or Java files (Pingy keeps its code in shared) has no compiled classes.
    val classes = File(root, "build/artifacts/CompiledJvmArtifact/${app}androiddebug/kotlin-output")
    if (sources.isNotEmpty() && !classes.isDirectory) fail("Missing $classes. Run `$build` first.")
    val rClasses = File(root, "build/tasks/_${app}_prepareAndroidDebug/R.jar")

    val out =
        File(root, "build/android-lint/$app").apply {
            deleteRecursively()
            mkdirs()
        }
    // Lint reads minSdk, targetSdk and the version only from the manifest, but the toolchain sets them
    // from the module settings. The copy adds them on the existing lines, so the line numbers stay the same.
    val manifest = File(moduleDir, "src/AndroidManifest.xml")
    val lintManifest = File(out, "AndroidManifest.xml")
    lintManifest.writeText(withVersionAndSdk(manifest.readText(), settings))

    val project =
        buildString {
            appendLine("<project>")
            appendLine("""  <sdk dir="${sdk.xml()}"/>""")
            appendLine("""  <root dir="${root.xml()}"/>""")
            appendLine(
                """  <module name="$app" android="true" library="false" compile-sdk-version="${setting(settings, "apiLevel")}">""",
            )
            appendLine("""    <manifest file="${lintManifest.xml()}"/>""")
            appendLine("""    <resource file="$app/res"/>""")
            // Lint skips a <src> folder without a warning, so the project file lists each source file.
            sources.forEach { appendLine("""    <src file="${it.xml()}"/>""") }
            if (classes.isDirectory) appendLine("""    <classpath dir="${classes.xml()}"/>""")
            if (rClasses.isFile) appendLine("""    <classpath jar="${rClasses.xml()}"/>""")
            libraries.forEachIndexed { index, library ->
                if (library.extension == "aar") {
                    // Lint reads the classes and resources of a library from its unpacked AAR.
                    val dir = File(out, "aars/$index-${library.nameWithoutExtension}").apply { mkdirs() }
                    unzip(library, dir)
                    appendLine("""    <aar file="${library.xml()}" extracted="${dir.xml()}"/>""")
                } else {
                    appendLine("""    <classpath jar="${library.xml()}"/>""")
                }
            }
            appendLine("  </module>")
            appendLine("</project>")
        }
    val projectFile = File(out, "project.xml").apply { writeText(project) }
    println("Linting $app with ${libraries.size} libraries (project file: $projectFile)")

    System.setProperty("java.awt.headless", "true")
    val lintArgs =
        arrayOf(
            "--project",
            projectFile.path,
            "--sdk-home",
            sdk.path,
            "--html",
            File(out, "report.html").path,
            "--xml",
            File(out, "report.xml").path,
            "--text",
            File(out, "report.txt").path,
            "--exitcode",
        ) + args.drop(1)
    val code = Main().run(lintArgs)
    // Point the findings in the manifest copy back to the real manifest.
    for (report in listOf("report.txt", "report.xml", "report.html").map { File(out, it) }.filter { it.isFile }) {
        report.writeText(
            report
                .readText()
                .replace(lintManifest.path, manifest.path)
                .replace(lintManifest.toRelativeString(root), manifest.toRelativeString(root)),
        )
    }
    File(out, "report.txt").takeIf { it.isFile }?.let { print(it.readText()) }
    println("Lint reports: ${File(out, "report.html")}")
    exitProcess(code)
}

/** The Kotlin and Java files under [dir]. */
private fun sourceFiles(dir: File): List<File> =
    dir
        .walkTopDown()
        .filter { it.isFile && it.extension in setOf("kt", "java") }
        .sortedBy { it.path }
        .toList()

/** The module file of the app, followed by the templates that it applies. */
private fun settingsText(moduleDir: File): String {
    val module = File(moduleDir, "module.yaml").readText()
    val templates =
        Regex("""(?m)^\s*-\s*(\S+\.module-template\.yaml)\s*$""")
            .findAll(module)
            .map { it.groupValues[1] }
            // A path that starts with // counts from the project root.
            .map { if (it.startsWith("//")) File(moduleDir.parentFile, it.drop(2)) else File(moduleDir, it) }
            .map { it.readText() }
    return (sequenceOf(module) + templates).joinToString("\n")
}

/** The first value of the setting [name] in [settings], for example `minSdk: 26`. */
private fun setting(
    settings: String,
    name: String,
): String =
    Regex("""(?m)^\s+$name:\s*"?([^"\s#]+)""").find(settings)?.groupValues?.get(1)
        ?: fail("No $name in the module file or its templates.")

/** Adds `versionCode` and `versionName` to the `<manifest>` tag, and `<uses-sdk>` right after it. */
private fun withVersionAndSdk(
    manifest: String,
    settings: String,
): String {
    val tag = Regex("""<manifest\b[^>]*>""").find(manifest) ?: fail("No <manifest> tag in the app manifest.")
    val versioned =
        tag.value.removeSuffix(">") +
            """ android:versionCode="${setting(settings, "versionCode")}"""" +
            """ android:versionName="${setting(settings, "versionName")}">""" +
            """<uses-sdk android:minSdkVersion="${setting(settings, "minSdk")}"""" +
            """ android:targetSdkVersion="${setting(settings, "targetSdk")}"/>"""
    return manifest.replaceRange(tag.range, versioned)
}

private fun unzip(
    archive: File,
    into: File,
) = ZipFile(archive).use { zip ->
    for (entry in zip.entries()) {
        val target = File(into, entry.name).canonicalFile
        // Never write outside the target folder, whatever the entry names say.
        if (!target.path.startsWith(into.canonicalPath + File.separator)) continue
        if (entry.isDirectory) {
            target.mkdirs()
        } else {
            target.parentFile.mkdirs()
            zip.getInputStream(entry).use { input -> target.outputStream().use(input::copyTo) }
        }
    }
}

private fun File.readTextOrNull(): String? = takeIf { it.isFile }?.readText()

private fun File.xml() = path.replace("&", "&amp;").replace("\"", "&quot;").replace("<", "&lt;")

private fun fail(message: String): Nothing {
    System.err.println(message)
    exitProcess(2)
}
