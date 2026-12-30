import java.time.Duration
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    kotlin("jvm") version "2.0.21"
    id("org.jetbrains.kotlin.plugin.compose") version "2.0.21"
    id("org.jetbrains.compose") version "1.7.3"
}

group = "com.scancade.scanner"
version = "0.71.0"

dependencies {
    implementation(compose.desktop.currentOs)
    implementation(compose.material3)
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-swing:1.9.0")
    // Draws the QR code; also reads it back in the tests, as the phone would.
    implementation("com.google.zxing:core:3.5.3")
    implementation("org.json:json:20240303")
    // Colours the Windows title bar navy, like the rest of the window.
    implementation("net.java.dev.jna:jna:5.15.0")

    testImplementation(kotlin("test-junit"))
    testImplementation("junit:junit:4.13.2")
    // Clicks through the real screens (delete, clear history) without opening a window.
    @OptIn(org.jetbrains.compose.ExperimentalComposeLibrary::class)
    testImplementation(compose.uiTest)
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

kotlin {
    compilerOptions { jvmTarget.set(JvmTarget.JVM_17) }
}

/** Writes down every library in the app, such as "org.json:json:20240303", for the test that looks for it on the Licenses page. */
abstract class ListLibraries : DefaultTask() {
    @get:Input
    abstract val libraries: SetProperty<String>

    @get:OutputFile
    abstract val list: RegularFileProperty

    @TaskAction
    fun write() = list.get().asFile.writeText(libraries.get().sorted().joinToString("\n"))
}

val listLibraries = tasks.register<ListLibraries>("listLibraries") {
    libraries.set(configurations.runtimeClasspath.flatMap { it.incoming.artifacts.resolvedArtifacts }.map { all -> all.map { it.id.componentIdentifier.displayName } })
    list.set(layout.buildDirectory.file("licenses/libraries.txt"))
}

// Scancade's own license, from the front of the project, for the Licenses page. The word list is the phone app's.
tasks.processResources {
    from("../ScancadeAndroid/app/src/main/assets") { include("words.txt", "words-credits.txt") }
    from("../LICENSE") {
        into("licenses")
        rename { "scancade.txt" }
    }
}

tasks.test {
    maxHeapSize = "2g"
    // Several groups of tests at a time, on computers that have the room for it.
    maxParallelForks = (Runtime.getRuntime().availableProcessors() / 4).coerceIn(1, 6)
    // A stuck test fails the run instead of hanging it (all of them together take about a minute).
    timeout.set(Duration.ofMinutes(10))
    // Pictures of every screen, for checking the look: build/screens/*.png
    // Never the folder of the Scancade that is installed here.
    systemProperty("scancade.home", layout.buildDirectory.dir("test-home").get().asFile.absolutePath)
    systemProperty("scancade.screens", layout.buildDirectory.dir("screens").get().asFile.absolutePath)
    // The Android app beside this folder, to check the shared protocol code has not drifted.
    systemProperty("scancade.android", rootDir.resolve("../ScancadeAndroid").absolutePath)
    // What the app contains, for the test of the Licenses page.
    inputs.files(listLibraries)
    systemProperty("scancade.libraries", layout.buildDirectory.file("licenses/libraries.txt").get().asFile.absolutePath)
}

// gradlew run -Pscancade.loopbackOnly=true -Pscancade.home=C:\somewhere  (see Main.kt)
tasks.withType<JavaExec>().configureEach {
    listOf("scancade.loopbackOnly", "scancade.home").forEach { key ->
        providers.gradleProperty(key).orNull?.let { systemProperty(key, it) }
    }
}

// Java's usual settings are for servers: on a computer with much memory they take a lot of it from the start and
// rarely give any back. These start small, and hand memory back after a large photo. The most it may use stays
// a quarter of the computer's memory. Compare with "gradlew memoryCheck" before changing them.
val smallMemory = arrayOf("-XX:+UseSerialGC", "-Xms24m", "-XX:MinHeapFreeRatio=10", "-XX:MaxHeapFreeRatio=30", "-XX:-ShrinkHeapInSteps")
// Java would otherwise keep a file about each running program in the shared temporary folder.
val noTraces = arrayOf("-XX:-UsePerfData")

// Runs the app in this process and photographs its window while a made-up phone sends to it.
tasks.register<JavaExec>("liveCheck") {
    group = "verification"
    description = "Opens the real window (127.0.0.1 only), sends made-up scans to it, saves screenshots to build/live"
    classpath = sourceSets["test"].runtimeClasspath
    mainClass.set("com.scancade.scanner.desktop.LiveCheckKt")
    args(layout.buildDirectory.dir("live").get().asFile.absolutePath)
}

// Says how much memory and processor time the real window takes: waiting, editing four large photos, and after.
tasks.register<JavaExec>("memoryCheck") {
    group = "verification"
    description = "Opens the real window (127.0.0.1 only), edits made-up photos in it and prints the memory it takes"
    classpath = sourceSets["test"].runtimeClasspath
    mainClass.set("com.scancade.scanner.desktop.MemoryCheckKt")
    System.getProperty("scancade.shot")?.let { systemProperty("scancade.shot", it) }
    jvmArgs(*smallMemory)
}

compose.desktop {
    application {
        mainClass = "com.scancade.scanner.desktop.MainKt"
        jvmArgs(*smallMemory, *noTraces)
        nativeDistributions {
            packageName = "Scancade"
            packageVersion = project.version.toString()
            description = "Receives and edits scans from the Scancade phone app"
            vendor = "Scancade"
            // From suggestRuntimeModules, plus the Access Bridge so screen readers can read the window, and the
            // kind of encryption GitHub uses, for the update check.
            modules("java.instrument", "jdk.unsupported", "jdk.accessibility", "jdk.crypto.ec")
            windows {
                iconFile.set(project.file("src/main/packaging/scancade.ico"))
            }
        }
    }
}

// Makes the installer people download, with Inno Setup (jrsoftware.org, or "winget install JRSoftware.InnoSetup"):
// build/installer/Scancade-Windows-Setup-<version>.exe. What it does is in src/main/packaging/installer.iss.
tasks.register<Exec>("packageSetup") {
    group = "distribution"
    description = "Makes the Windows installer in build/installer"
    dependsOn("createDistributable")
    val compilers = listOfNotNull(System.getenv("LOCALAPPDATA")?.let { "$it/Programs" }, System.getenv("ProgramFiles(x86)")).map { file("$it/Inno Setup 6/ISCC.exe") }
    val app = layout.buildDirectory.dir("compose/binaries/main/app/Scancade").get().asFile
    val output = layout.buildDirectory.dir("installer").get().asFile
    val version = project.version
    executable = (compilers.firstOrNull { it.exists() } ?: compilers.last()).path
    args("/Qp", "/DAppVersion=$version", "/DAppImage=$app", "/DOutput=$output", file("src/main/packaging/installer.iss").path)
}
