plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
}

android {
    namespace = "com.scancade.scanner"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.scancade.scanner"
        minSdk = 26
        targetSdk = 35
        versionCode = 17
        versionName = "0.12.1"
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
        unitTests.all { it.maxHeapSize = "3g" }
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
