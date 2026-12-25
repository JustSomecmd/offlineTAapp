plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
}

java { toolchain { languageVersion = JavaLanguageVersion.of(17) } }

android {
    namespace = "io.github.justsomecmd.savedvideos"
    compileSdk = 37
    buildToolsVersion = "37.0.0"

    defaultConfig {
        applicationId = "io.github.justsomecmd.savedvideos"
        minSdk = 26
        targetSdk = 36
        // Set by the release workflow, so every release is newer than the one before
        val build = providers.gradleProperty("buildNumber").orNull?.toInt() ?: 1
        versionCode = build
        versionName = "1.$build"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    signingConfigs {
        val store = System.getenv("KEYSTORE_FILE")
        if (!store.isNullOrEmpty()) {
            create("release") {
                storeFile = file(store)
                storePassword = System.getenv("KEYSTORE_PASSWORD")
                keyAlias = System.getenv("KEY_ALIAS")
                keyPassword = System.getenv("KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
            signingConfig = signingConfigs.findByName("release") ?: signingConfigs["debug"]
        }
    }

    buildFeatures { compose = true }
}

dependencies {
    implementation(libs.activity.compose)
    implementation(libs.cast)
    implementation(libs.coil.compose)
    implementation(libs.compose.foundation)
    implementation(libs.compose.material3)
    implementation(libs.compose.ui)
    implementation(libs.core)
    implementation(libs.coroutines.android)
    implementation(libs.lifecycle.runtime.compose)
    implementation(libs.media3.exoplayer)
    implementation(libs.media3.ui)
    implementation(libs.serialization.json)
    testImplementation(kotlin("test-junit"))
    androidTestImplementation(libs.test.runner)
}
