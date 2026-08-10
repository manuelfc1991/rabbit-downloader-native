plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.jetbrains.kotlin.android)
    alias(libs.plugins.devtools.ksp)
    alias(libs.plugins.detekt)
    alias(libs.plugins.ktlint.gradle)

    // kapt or ksp will be needed for Room later
}

// ABIs to package, comma separated. Defaults to arm64-v8a.
//   -Prabbit.abis=x86_64             emulator-only build (smallest)
//   -Prabbit.abis=arm64-v8a,x86_64   both
//
// Shipping builds are arm64-v8a only because the bundled aria2 engine
// (app/src/main/jniLibs/arm64-v8a/libaria2c.so) exists only for arm64. An
// arm64-only APK cannot be installed on the standard x86_64 emulator
// (INSTALL_FAILED_NO_MATCHING_ABIS), so pass x86_64 for emulator testing.
// yt-dlp/ffmpeg/python ship all four ABIs, so everything except the aria2
// engine works in such a build; Aria2ProcessManager degrades gracefully when
// the binary is absent.
val defaultAbis = listOf("arm64-v8a")
val selectedAbis: List<String> = (providers.gradleProperty("rabbit.abis").orNull ?: "")
    .split(",")
    .map { it.trim() }
    .filter { it.isNotEmpty() }
    .ifEmpty { defaultAbis }

if (selectedAbis != defaultAbis) {
    logger.lifecycle(
        "rabbit.abis: packaging $selectedAbis instead of $defaultAbis. " +
            "The aria2 engine is arm64-only, so torrent/aria2 downloads are unavailable on other ABIs. " +
            "Do not use this for release builds."
    )
}

android {
    namespace = "com.rabbit.downloader"
    compileSdk = libs.versions.compileSdk.get().toInt()

    defaultConfig {
        applicationId = "com.rabbit.downloader"
        minSdk = libs.versions.minSdk.get().toInt()
        targetSdk = libs.versions.targetSdk.get().toInt()
        versionCode = 20
        versionName = "1.2.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        vectorDrawables {
            useSupportLibrary = true
        }

        ndk {
            abiFilters.addAll(selectedAbis)
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.getByName("debug")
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
        buildConfig = true
    }

    composeOptions {
        kotlinCompilerExtensionVersion = libs.versions.composeCompiler.get()
    }

    flavorDimensions += "distribution"
    productFlavors {
        create("play") {
            dimension = "distribution"
            buildConfigField("Boolean", "ENABLE_POLICY_FILTER", "true")
        }
        create("github") {
            dimension = "distribution"
            buildConfigField("Boolean", "ENABLE_POLICY_FILTER", "false")
        }
    }
    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
        jniLibs {
            // Kept legacy (extracted) packaging on purpose: libaria2c.so is exec()'d as a child
            // process from nativeLibraryDir, which only works when the loader extracts it.
            // 16 KB page-size compliance therefore depends on the ELFs themselves being built
            // with a 16384-byte max-page-size (verify with scripts/check-16kb-alignment.sh).
            useLegacyPackaging = true
            keepDebugSymbols += "**/*.so"
        }
    }
}

dependencies {

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.ui)
    implementation(libs.androidx.ui.graphics)
    implementation(libs.androidx.ui.tooling.preview)
    implementation(libs.androidx.material3)
    implementation(libs.material)
    implementation(libs.androidx.compose.material.icons.extended)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.coil.compose)
    implementation(libs.androidx.core.splashscreen)
    implementation(libs.androidx.work.runtime.ktx)
    implementation(libs.androidx.security.crypto)
    implementation(libs.androidx.biometric)

    // Room
    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    ksp(libs.androidx.room.compiler)
    
    // Networking
    implementation(libs.retrofit)
    implementation(libs.retrofit.converter.gson)
    implementation(libs.okhttp)

    // YouTube DL
    implementation(libs.youtubedl.android)
    implementation(libs.youtubedl.android.ffmpeg)
    
    // Media3 for Video Preview
    implementation(libs.androidx.media3.exoplayer)
    implementation(libs.androidx.media3.exoplayer.hls)
    implementation(libs.androidx.media3.ui)
    implementation(libs.androidx.media3.common)

    testImplementation(libs.junit)
    testImplementation(libs.mockk)
    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.ui.test.junit4)
    debugImplementation(libs.androidx.ui.tooling)
    debugImplementation(libs.androidx.ui.test.manifest)

    detektPlugins("io.gitlab.arturbosch.detekt:detekt-formatting:${libs.versions.detekt.get()}")
}

tasks.register("qualityGate") {
    group = "verification"
    description = "Runs core compile+tests+style checks for both flavors and prints manual QA gate reminders."
    dependsOn(
        "compilePlayDebugKotlin",
        "compileGithubDebugKotlin",
        "testPlayDebugUnitTest",
        "compilePlayDebugAndroidTestKotlin",
        "ktlintCheck",
        "detekt"
    )
    doLast {
        println("Quality gate completed.")
        println("Manual gates: QA_SMOKE.md + QA_CHECKLIST.md")
    }
}

detekt {
    buildUponDefaultConfig = true
    allRules = false
    config.setFrom("$rootDir/config/detekt/detekt.yml")
    baseline = file("$rootDir/config/detekt/baseline.xml")
}

ktlint {
    version.set("0.49.1")
    android.set(true)
    outputToConsole.set(true)
    ignoreFailures.set(true)
    filter {
        include("**/ui/screens/SettingsScreen.kt")
        include("**/ui/screens/settings/**")
        include("**/ui/viewmodels/SettingsViewModel.kt")
    }
}
