plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.kotlin.plugin.serialization")
}

// The release key lives outside the repo: CI passes it in from its secrets. Without it, a local
// release build is signed with the debug key and can't update an installed release.
val releaseKeystore: String? = System.getenv("SUKHI_KEYSTORE")
val buildNumber: Int? = System.getenv("SUKHI_BUILD_NUMBER")?.toInt()

android {
    namespace = "social.sukhi.shell"
    compileSdk = 34
    defaultConfig {
        applicationId = "social.sukhi.shell"
        minSdk = 26
        targetSdk = 34
        // Android only updates to a higher versionCode, so every published build counts up.
        versionCode = 100 + (buildNumber ?: 0)
        versionName = "1.0.${buildNumber ?: 0}"
    }
    signingConfigs {
        if (releaseKeystore != null) {
            create("release") {
                storeFile = file(releaseKeystore)
                storePassword = System.getenv("SUKHI_KEYSTORE_PASSWORD")
                keyAlias = "sukhi"
                keyPassword = System.getenv("SUKHI_KEYSTORE_PASSWORD")
            }
        }
    }
    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName(if (releaseKeystore != null) "release" else "debug")
        }
    }
    buildFeatures { compose = true }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2024.09.03")
    implementation(composeBom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-text-google-fonts")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.activity:activity-compose:1.9.2")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.6")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.6")
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.7.3")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
    implementation("io.coil-kt:coil-compose:2.7.0")
    implementation("androidx.media3:media3-exoplayer:1.4.1")
    implementation("androidx.media3:media3-ui:1.4.1")
    implementation("androidx.work:work-runtime-ktx:2.9.1")
    // 3.0.x: built with Kotlin 2.0 like this app (3.1 and later need 2.2). Web Push keys and decryption included.
    implementation("org.unifiedpush.android:connector:3.0.10")
}
