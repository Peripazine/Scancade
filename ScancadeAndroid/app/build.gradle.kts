import groovy.json.JsonSlurper
import java.util.TreeMap
import java.util.zip.ZipFile

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
}

/**
 * Puts license texts into the app that are kept elsewhere: Scancade's own, and the notices that Google packs into its
 * libraries for the open-source parts in them. That way they always belong to the versions that are in the app. Many
 * libraries have the same notices, and those are put in once.
 */
abstract class CollectLicenses : DefaultTask() {
    @get:InputFiles @get:PathSensitive(PathSensitivity.NAME_ONLY)
    abstract val libraries: ConfigurableFileCollection

    @get:InputFile @get:PathSensitive(PathSensitivity.NONE)
    abstract val own: RegularFileProperty

    @get:OutputDirectory
    abstract val assets: DirectoryProperty

    @TaskAction
    fun collect() {
        val folder = assets.get().asFile.resolve("licenses").apply { deleteRecursively() }
        own.get().asFile.copyTo(folder.resolve("scancade.txt"))
        val titles = TreeMap<String, String>(String.CASE_INSENSITIVE_ORDER)
        val texts = LinkedHashMap<String, String>()
        for (library in libraries.filter { it.extension == "aar" }.sortedBy { it.name }) ZipFile(library).use { zip ->
            fun bytes(name: String) = zip.getEntry(name)?.let { entry -> zip.getInputStream(entry).use { it.readBytes() } }
            val all = bytes("third_party_licenses.txt") ?: return@use
            val places = JsonSlurper().parse(bytes("third_party_licenses.json")!!) as Map<*, *>
            for ((name, place) in places.toSortedMap(compareBy { it.toString() })) {
                val (start, length) = (place as Map<*, *>).let { (it["start"] as Int) to (it["length"] as Int) }
                val text = String(all, start, length, Charsets.UTF_8).trim()
                // The same words, perhaps with other spaces.
                val words = text.split(Regex("\\s+")).joinToString(" ")
                if (words.isEmpty()) continue
                val file = texts.getOrPut(words) {
                    val plain = name.toString().lowercase().replace(Regex("[^a-z0-9]+"), "-").trim('-')
                    val free = generateSequence(1) { it + 1 }.map { if (it == 1) "$plain.txt" else "$plain-$it.txt" }.first { it !in texts.values }
                    folder.resolve("google/$free").apply { parentFile.mkdirs() }.writeText(text + "\n")
                    free
                }
                val title = generateSequence(1) { it + 1 }.map { if (it == 1) "$name" else "$name, $it" }.first { titles[it] == null || titles[it] == file }
                titles[title] = file
            }
        }
        folder.resolve("google/index.txt").apply { parentFile.mkdirs() }.writeText(titles.entries.joinToString("") { (title, file) -> "$title = licenses/google/$file\n" })
    }
}

/** Writes down every library in the released app, such as "io.coil-kt:coil:2.7.0". */
abstract class ListLibraries : DefaultTask() {
    @get:Input
    abstract val libraries: SetProperty<String>

    @get:OutputFile
    abstract val list: RegularFileProperty

    @TaskAction
    fun write() = list.get().asFile.writeText(libraries.get().sorted().joinToString("\n"))
}

val listLibraries = tasks.register<ListLibraries>("listLibraries") { list.set(layout.buildDirectory.file("licenses/libraries.txt")) }

androidComponents {
    onVariants { variant ->
        val collect = tasks.register<CollectLicenses>("collect${variant.name.replaceFirstChar(Char::uppercase)}Licenses") {
            libraries.from(variant.runtimeConfiguration.incoming.files)
            own.set(rootDir.resolve("../LICENSE"))
        }
        variant.sources.assets?.addGeneratedSourceDirectory(collect, CollectLicenses::assets)
        if (variant.name == "release") listLibraries.configure {
            libraries.set(variant.runtimeConfiguration.incoming.artifacts.resolvedArtifacts.map { all -> all.map { it.id.componentIdentifier.displayName } })
        }
    }
}

android {
    namespace = "com.scancade.scanner"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.scancade.scanner"
        minSdk = 26
        targetSdk = 35
        versionCode = 31
        versionName = "0.50.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            // The text reader takes up to 11 MB for every kind of processor. Phones have one of these two; the
            // others are for emulators, which the debug build still runs on.
            ndk { abiFilters += listOf("arm64-v8a", "armeabi-v7a") }
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            // -PtestRelease: the phone tests run on the shrunk build, the one people get, instead of the debug build.
            if (providers.gradleProperty("testRelease").isPresent) {
                testBuildType = "release"
                signingConfig = signingConfigs.getByName("debug")
                proguardFile("proguard-tests.pro")
                testProguardFile("proguard-tests.pro")
            }
            // -PtryRelease: a copy that installs beside the real app, to check that the shrunk build runs.
            if (providers.gradleProperty("tryRelease").isPresent) {
                applicationIdSuffix = ".check"
                // Called "Scancade Test", to tell the two apart.
                sourceSets.getByName("release").res.srcDir("src/tryRelease/res")
                signingConfig = signingConfigs.getByName("debug")
            }
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
    buildFeatures {
        compose = true
    }
    // Made-up pages for the tests, both on the computer and on a phone.
    sourceSets {
        for (tests in listOf("test", "androidTest")) getByName(tests).java.srcDir("src/sharedTest/java")
    }
    testOptions {
        unitTests.isReturnDefaultValues = true
        unitTests.isIncludeAndroidResources = true
        unitTests.all {
            it.maxHeapSize = "3g"
            // What the released app contains, for the test that looks for it on the Licenses page.
            it.inputs.files(listLibraries)
            it.systemProperty("scancade.libraries", listLibraries.get().list.get().asFile.path)
        }
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    debugImplementation(libs.androidx.compose.ui.tooling)

    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.navigation.compose)

    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    ksp(libs.androidx.room.compiler)

    implementation(libs.androidx.work.runtime)
    implementation(libs.androidx.exifinterface)
    // The camera with the page's corners drawn on it.
    implementation(libs.androidx.camera.camera2)
    implementation(libs.androidx.camera.lifecycle)
    implementation(libs.androidx.camera.view)
    implementation(libs.coil.compose)
    implementation(libs.kotlinx.coroutines.play.services)

    // On-device ML Kit: scanning (edge detection, crop, cleanup), OCR, QR codes
    implementation(libs.mlkit.document.scanner)
    implementation(libs.mlkit.code.scanner)
    implementation(libs.mlkit.text.recognition)

    testImplementation(libs.junit)
    // Real JSON for JVM tests; Android's own copy is only a stub there.
    testImplementation(libs.json)
    // Runs the real screens, database and pictures on the computer, without a phone.
    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.test.core)
    testImplementation(libs.androidx.test.ext.junit)
    testImplementation(platform(libs.androidx.compose.bom))
    testImplementation(libs.androidx.compose.ui.test)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.ext.junit)
}
