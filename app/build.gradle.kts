plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("com.google.devtools.ksp")
}

android {
    namespace = "ps.ame.honeylab"
    compileSdk = 35

    defaultConfig {
        applicationId = "ps.ame.honeylab"
        minSdk = 26
        targetSdk = 35
        versionCode = 3
        versionName = "1.2.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        // Only Arabic and English resources are packaged.
        resourceConfigurations += listOf("en", "ar")
        // Phones only (Redmi and other ARM devices): keeps the APK smaller
        ndk { abiFilters += listOf("arm64-v8a", "armeabi-v7a") }
    }

    // Stable signing key so every new build installs as an UPDATE over the previous one.
    // NOTE: this key is stored in the repository for convenience (sideloading/testing). Replace it with a private
    // key (kept outside the repo) before any public distribution.
    signingConfigs {
        create("ame") {
            storeFile = rootProject.file("keystore/ame-honey-lab.jks")
            storePassword = "amehoneylab"
            keyAlias = "amehoneylab"
            keyPassword = "amehoneylab"
            enableV1Signing = true
            enableV2Signing = true
            enableV3Signing = true
        }
    }

    buildTypes {
        debug {
            signingConfig = signingConfigs.getByName("ame")
        }
        release {
            signingConfig = signingConfigs.getByName("ame")
            isMinifyEnabled = false
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    buildFeatures { compose = true }
    lint { checkReleaseBuilds = false; abortOnError = false }
    packaging {
        resources.excludes += "/META-INF/{AL2.0,LGPL2.1}"
        // Compressed native libs extracted at install time: most compatible with all installers/devices
        jniLibs.useLegacyPackaging = true
    }
}

ksp { arg("room.schemaLocation", "$projectDir/schemas") }

dependencies {
    implementation(project(":core"))

    val composeBom = platform("androidx.compose:compose-bom:2024.12.01")
    implementation(composeBom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    debugImplementation("androidx.compose.ui:ui-tooling")

    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.exifinterface:exifinterface:1.3.7")
    implementation("androidx.appcompat:appcompat:1.7.0") // per-app language (AppCompatDelegate.setApplicationLocales)
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("androidx.navigation:navigation-compose:2.8.5")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")

    val room = "2.6.1"
    implementation("androidx.room:room-runtime:$room")
    implementation("androidx.room:room-ktx:$room")
    ksp("androidx.room:room-compiler:$room")

    val camerax = "1.4.1"
    implementation("androidx.camera:camera-core:$camerax")
    implementation("androidx.camera:camera-camera2:$camerax")
    implementation("androidx.camera:camera-lifecycle:$camerax")
    implementation("androidx.camera:camera-view:$camerax")
    implementation("androidx.camera:camera-video:$camerax")

    implementation("com.google.zxing:core:3.5.3")                    // QR codes (offline)
    implementation("com.google.ai.edge.litert:litert:1.0.1")         // imported on-device models (LiteRT / TFLite)
    implementation("com.google.mlkit:text-recognition:16.0.1")       // bundled OCR model, works offline

    testImplementation("junit:junit:4.13.2")
}
