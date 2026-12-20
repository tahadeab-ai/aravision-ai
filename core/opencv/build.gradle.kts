plugins {
    id("com.android.library")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "ai.tahadeab.aravision.core.opencv"
    compileSdk = 35
    defaultConfig {
        minSdk = 26
        if (!providers.gradleProperty("emulatorTest").isPresent) {
            ndk { abiFilters += "arm64-v8a" }
        }
    }
    if (!providers.gradleProperty("emulatorTest").isPresent) {
        externalNativeBuild { cmake { path = file("src/main/cpp/CMakeLists.txt") } }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}
kotlin { jvmToolchain(17) }

dependencies {
    implementation("org.opencv:opencv:4.12.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")
    testImplementation("junit:junit:4.13.2")
    implementation(project(":core:common"))
}
