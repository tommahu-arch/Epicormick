// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

import java.util.Properties
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

// Signing: keystore.properties (gitignored, project root or local/) with storeFile, storePassword,
// keyAlias and keyPassword. Debug and release use this one key, so either installs over the other
// and keeps its data. Without the file, release is unsigned and debug uses the default debug key.
val keystoreProperties = Properties().apply {
    listOf("local/keystore.properties", "keystore.properties")
        .map(rootProject::file)
        .firstOrNull { it.exists() }
        ?.inputStream()?.use(::load)
}

android {
    namespace = "org.epicormick.browser"
    // GeckoView 161 requires 37.2
    compileSdk {
        version = release(37) { minorApiLevel = 2 }
    }

    defaultConfig {
        applicationId = "org.epicormick.browser"
        minSdk = 29
        targetSdk = 36
        versionCode = 25
        versionName = "0.0.25"
        // Tablet only (CLAUDE.md); GeckoView is the arm64-v8a artifact.
        ndk { abiFilters += "arm64-v8a" }
    }

    signingConfigs {
        if (!keystoreProperties.isEmpty) {
            create("epicormick") {
                storeFile = rootProject.file(keystoreProperties.getProperty("storeFile"))
                storePassword = keystoreProperties.getProperty("storePassword")
                keyAlias = keystoreProperties.getProperty("keyAlias")
                keyPassword = keystoreProperties.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        debug {
            signingConfigs.findByName("epicormick")?.let { signingConfig = it }
        }
        release {
            signingConfig = signingConfigs.findByName("epicormick")
            // GeckoView ships its own consumer rules; shrinking is enabled once tested on the tablet.
            isMinifyEnabled = false
        }
    }

    buildFeatures {
        compose = true
    }

    // No Google-encrypted dependency report in the APK signing block.
    dependenciesInfo {
        includeInApk = false
        includeInBundle = false
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlin {
        compilerOptions {
            jvmTarget.set(JvmTarget.JVM_17)
        }
    }
}

dependencies {
    implementation(project(":engine"))
    implementation(project(":core-tree"))
    implementation(libs.coroutines.android)
    implementation(libs.play.services.auth) // Google Drive sign-in
    implementation(libs.androidsvg) // imported SVG folder icons
    implementation(libs.zxing.core) // QR code of the address (encoder only, no camera)

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.foundation)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.icons.core)

    testImplementation(libs.junit)
}
