// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

import java.util.Properties
import org.gradle.api.artifacts.component.ProjectComponentIdentifier
import org.gradle.api.artifacts.result.ResolvedComponentResult
import org.gradle.api.artifacts.result.ResolvedDependencyResult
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

/**
 * Writes assets/dependencies.json: the libraries compiled into the app (from the variant's runtime classpath), for
 * Settings > Software dependencies. GeckoView is left out (the engine has its own check), and so are BOMs and
 * Guava's empty placeholder.
 */
abstract class GenerateDependencyList : DefaultTask() {
    /** `group|name|version|direct`, one per library. */
    @get:Input abstract val entries: ListProperty<String>
    /** `group:name` to text. */
    @get:Input abstract val notes: MapProperty<String, String>
    /** `group:name` to why the version is held back on purpose. */
    @get:Input abstract val pins: MapProperty<String, String>
    /** `group:name` to why a library nobody has published for years is complete, not abandoned. */
    @get:Input abstract val finals: MapProperty<String, String>
    @get:OutputDirectory abstract val outputDir: DirectoryProperty

    @TaskAction
    fun write() {
        fun q(s: String) = "\"" + s.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n") + "\""
        val json = entries.get().sorted().joinToString(",\n", "[\n", "\n]\n") { line ->
            val (group, name, version, direct) = line.split('|')
            val key = "$group:$name"
            buildString {
                append("{\"group\":").append(q(group)).append(",\"name\":").append(q(name))
                append(",\"version\":").append(q(version)).append(",\"direct\":").append(direct)
                pins.get()[key]?.let { append(",\"pin\":").append(q(it)) }
                notes.get()[key]?.let { append(",\"note\":").append(q(it)) }
                finals.get()[key]?.let { append(",\"final\":").append(q(it)) }
                append('}')
            }
        }
        val dir = outputDir.get().asFile
        dir.mkdirs()
        File(dir, "dependencies.json").writeText(json)
    }
}

/** What the libraries are for, or worth knowing. Shown in the details of Software dependencies. */
val dependencyNotes = mapOf(
    "org.bouncycastle:bcprov-jdk18on" to "Argon2id for the sync password, and signature checks on CAs. Adds about 6 MB while shrinking is off.",
    "com.google.zxing:core" to "Draws the QR code of an address. Encoder only, no camera.",
    "com.caverock:androidsvg-aar" to "Draws SVG pictures chosen as folder icons or backdrops.",
    "com.google.android.gms:play-services-auth" to "Google Drive sign-in for sync, and nothing else. Its licence is not on the list in CLAUDE.md: allowed by an exception (Thomas, 2026-12-09).",
    "com.google.android.gms:play-services-fido" to "Pulled in by GeckoView's POM, for passkeys. Its licence is not on the list in CLAUDE.md: keep or exclude is undecided.",
)

/** Versions held back on purpose, with the reason. None yet. */
val dependencyPins = emptyMap<String, String>()

/** Libraries nobody has published for three years that are complete rather than abandoned. */
val dependencyFinals = mapOf(
    "androidx.arch.core:core-common" to "Complete: nothing published for three years; a small library with nothing left to add.",
    "androidx.arch.core:core-runtime" to "Complete: nothing published for three years; a small library with nothing left to add.",
    "androidx.interpolator:interpolator" to "Complete: nothing published for three years; a small library with nothing left to add.",
    "com.caverock:androidsvg-aar" to "Complete: the last release was in 2019, and it only draws the SVG files the user picks.",
)

// kotlin-stdlib-jdk7 and -jdk8 have been empty since Kotlin 1.8 (their classes live in kotlin-stdlib); an old library
// still asks for them, at versions that no longer exist for the current compiler. Left out of every configuration.
configurations.configureEach {
    exclude(group = "org.jetbrains.kotlin", module = "kotlin-stdlib-jdk7")
    exclude(group = "org.jetbrains.kotlin", module = "kotlin-stdlib-jdk8")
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
        versionCode = 37
        versionName = "0.0.37"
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
    // Gradle picks the lowest version a library asks for, which leaves these years behind. Raised to the newest
    // stable release (checked 2026-12-21, see Software dependencies). Compose follows its BOM, the Kotlin standard
    // library follows the compiler (libs.versions.toml).
    constraints {
        implementation("androidx.autofill:autofill:1.3.0")
        implementation("androidx.concurrent:concurrent-futures:1.3.0")
        implementation("androidx.customview:customview:1.2.0")
        implementation("androidx.customview:customview-poolingcontainer:1.1.0")
        implementation("androidx.exifinterface:exifinterface:1.4.2")
        implementation("androidx.fragment:fragment:1.9.2")
        implementation("androidx.graphics:graphics-shapes:1.1.0")
        implementation("androidx.graphics:graphics-shapes-android:1.1.0")
        implementation("androidx.loader:loader:1.2.0")
        implementation("androidx.media3:media3-common:1.11.2")
        implementation("androidx.media3:media3-container:1.11.2")
        implementation("androidx.media3:media3-database:1.11.2")
        implementation("androidx.media3:media3-datasource:1.11.2")
        implementation("androidx.media3:media3-decoder:1.11.2")
        implementation("androidx.media3:media3-exoplayer:1.11.2")
        implementation("androidx.media3:media3-exoplayer-hls:1.11.2")
        implementation("androidx.media3:media3-extractor:1.11.2")
        implementation("androidx.navigationevent:navigationevent:1.2.0")
        implementation("androidx.navigationevent:navigationevent-android:1.2.0")
        implementation("androidx.navigationevent:navigationevent-compose:1.2.0")
        implementation("androidx.navigationevent:navigationevent-compose-android:1.2.0")
        implementation("androidx.profileinstaller:profileinstaller:1.4.1")
        implementation("androidx.startup:startup-runtime:1.2.0")
        implementation("androidx.tracing:tracing:2.0.5")
        implementation("androidx.versionedparcelable:versionedparcelable:1.2.1")
        implementation("androidx.viewpager:viewpager:1.1.0")
        implementation("androidx.window:window:1.5.1")
        implementation("androidx.window:window-core:1.5.1")
        implementation("androidx.window:window-core-android:1.5.1")
        implementation("com.google.android.gms:play-services-auth-api-phone:18.3.1")
        implementation("com.google.android.gms:play-services-auth-base:18.3.4")
        implementation("com.google.android.gms:play-services-base:18.11.1")
        implementation("com.google.android.gms:play-services-basement:18.12.1")
        implementation("com.google.android.gms:play-services-tasks:18.4.1")
        implementation("com.google.guava:failureaccess:1.0.3")
        implementation("com.google.guava:guava:33.8.0-android")
        implementation("org.jetbrains:annotations:26.1.0")
        implementation("org.jetbrains.kotlinx:kotlinx-serialization-core:1.13.0")
        implementation("org.jetbrains.kotlinx:kotlinx-serialization-core-jvm:1.13.0")
        implementation("org.jspecify:jspecify:1.0.1")
        implementation("org.yaml:snakeyaml:2.7")
    }
    implementation(project(":engine"))
    implementation(project(":core-tree"))
    // Checks CA signatures Android cannot (SHA-3).
    implementation(libs.bouncycastle)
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

androidComponents {
    onVariants { variant ->
        val classpath = configurations.named(variant.name + "RuntimeClasspath")
        val generate = tasks.register<GenerateDependencyList>("generate" + variant.name.replaceFirstChar { it.uppercase() } + "DependencyList") {
            entries.set(
                classpath.flatMap { it.incoming.resolutionResult.rootComponent }.map { root ->
                    val found = LinkedHashMap<String, String>()
                    fun add(component: ResolvedComponentResult, direct: Boolean) {
                        if (component.id is ProjectComponentIdentifier) return
                        val m = component.moduleVersion ?: return
                        if (m.name.endsWith("-bom") || m.name.startsWith("geckoview") || m.version.startsWith("9999.0-empty")) return
                        val key = m.group + ":" + m.name
                        val old = found[key]
                        if (old == null || direct) found[key] = m.group + "|" + m.name + "|" + m.version + "|" + (direct || old?.endsWith("|true") == true)
                    }
                    val seen = HashSet<ResolvedComponentResult>()
                    // The project's own modules (:engine, :core-tree) count as the project: what they declare is direct.
                    fun walk(component: ResolvedComponentResult, directLevel: Boolean) {
                        if (!seen.add(component) && !directLevel) return
                        for (d in component.dependencies.filterIsInstance<ResolvedDependencyResult>()) {
                            val selected = d.selected
                            val projectLevel = directLevel && (component.id is ProjectComponentIdentifier)
                            add(selected, projectLevel)
                            if (selected.id is ProjectComponentIdentifier) walk(selected, true) else walk(selected, false)
                        }
                    }
                    walk(root, true)
                    found.values.toList()
                },
            )
            notes.set(dependencyNotes)
            pins.set(dependencyPins)
            finals.set(dependencyFinals)
        }
        variant.sources.assets?.addGeneratedSourceDirectory(generate, GenerateDependencyList::outputDir)
    }
}
