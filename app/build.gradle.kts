import java.security.interfaces.RSAPublicKey
import java.util.Base64
import java.security.spec.X509EncodedKeySpec
import java.security.KeyFactory
plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("com.google.devtools.ksp")
    id("com.google.dagger.hilt.android")
}

val emulatorTest = providers.gradleProperty("emulatorTest").orNull == "true"
androidComponents.beforeVariants(androidComponents.selector().withBuildType("release")) {
    if (emulatorTest) it.enable = false
}

android {
    namespace = "ai.tahadeab.aravision"
    sourceSets.getByName("androidTest").assets.srcDir("../core/database/schemas")
    compileSdk = 35
        sourceSets.getByName("main").java.srcDir(if(providers.gradleProperty("play").isPresent) "src/play/java" else "src/direct/java")
        if(!providers.gradleProperty("play").isPresent) sourceSets.getByName("main").manifest.srcFile("src/direct/AndroidManifest.xml")
    defaultConfig {
        minSdk = 26
        val repo = providers.gradleProperty("binaryRepo").orNull.orEmpty()
        val pin = providers.gradleProperty("metadataPin").orNull.orEmpty()
        require(repo.isEmpty() || repo.matches(Regex("[A-Za-z0-9-]+/[A-Za-z0-9_-]+")))
        require(pin.isEmpty() || repo.isNotEmpty())
        if (pin.isNotEmpty()) {
            val publicKey = KeyFactory.getInstance("RSA").generatePublic(
                X509EncodedKeySpec(Base64.getDecoder().decode(pin)))
            require((publicKey as RSAPublicKey).modulus.bitLength() >= 2048)
        }
        for (key in listOf("binaryRepo","metadataPin")) {
            val value = providers.gradleProperty(key).orNull.orEmpty()
            require(value.matches(Regex("[a-zA-Z0-9_+/=-]*")))
            buildConfigField("String",key,"\"$value\"")
        }

        applicationId = "ai.tahadeab.aravision"
        targetSdk = 35
        versionCode = if (providers.gradleProperty("ciNext").orNull == "true") 19 else 18
        versionName = "1.2.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        ndk { abiFilters += if(emulatorTest) "x86_64" else "arm64-v8a" }
    }
    packaging {
        dex { useLegacyPackaging = true }
        jniLibs {
        useLegacyPackaging = true
        if(!emulatorTest) excludes += setOf("**/armeabi-v7a/**", "**/x86/**", "**/x86_64/**")
    } }
    buildTypes {
        getByName("debug") {
            applicationIdSuffix = if(emulatorTest) ".emulator" else ".preview23"
            if (!emulatorTest) {
                // Enable full R8 optimization only for the distributed CI preview.
                if (providers.gradleProperty("ciPreview").orNull == "true") isDebuggable = false
                isShrinkResources = true
                isMinifyEnabled = true
                proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            }
        }
        getByName("release") {
            if (!providers.gradleProperty("play").isPresent && !providers.gradleProperty("binaryRepo").isPresent) {
                buildConfigField("String","binaryRepo","\"tahadeab-ai/aravision-ai\"")
            }
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }
    testOptions { unitTests.isIncludeAndroidResources = true }
    buildFeatures { compose = true; buildConfig = true }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}
kotlin { jvmToolchain(17) }

dependencies {
    implementation("androidx.work:work-runtime-ktx:2.10.1")
    androidTestImplementation(platform("androidx.compose:compose-bom:2025.05.01"))
    androidTestImplementation("androidx.compose.ui:ui-test-junit4")
    androidTestImplementation("androidx.test:runner:1.6.2")
    androidTestImplementation("androidx.test.espresso:espresso-intents:3.6.1")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.robolectric:robolectric:4.14.1")
    testImplementation("androidx.compose.ui:ui-test-junit4")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
    implementation(project(":core:common"))
    implementation(project(":core:database"))
    implementation(project(":core:opencv"))
    implementation(project(":core:pdf"))
    implementation(project(":core:inference"))
    implementation(project(":feature:scanner"))
    implementation("com.google.zxing:core:3.6.0")
    implementation("com.google.android.gms:play-services-mlkit-document-scanner:16.0.0")
    implementation(project(":feature:library"))
    implementation(project(":feature:sandbox"))
    implementation(platform("androidx.compose:compose-bom:2025.05.01"))
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material:material-icons-core")
    implementation("androidx.biometric:biometric:1.1.0")
    implementation("androidx.activity:activity-compose:1.10.1")
    implementation("androidx.lifecycle:lifecycle-viewmodel-savedstate:2.9.1")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.9.1")
    implementation("com.google.dagger:hilt-android:2.56.2")
    ksp("com.google.dagger:hilt-compiler:2.56.2")
}
