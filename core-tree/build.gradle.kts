// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

plugins {
    alias(libs.plugins.kotlin.jvm)
}

// Pure Kotlin/JVM: no Android or Gecko imports in this module.
kotlin {
    jvmToolchain(17)
}

dependencies {
    implementation(libs.bouncycastle)
    testImplementation(libs.junit)
}
