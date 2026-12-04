plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

// Tiny helper app: installs an APK through PackageInstaller and shows the EXACT system error message.
android {
    namespace = "ps.ame.installdiag"
    compileSdk = 35
    defaultConfig {
        applicationId = "ps.ame.installdiag"
        minSdk = 21
        targetSdk = 35
        versionCode = 1
        versionName = "1.0"
    }
    signingConfigs {
        create("ame") {
            storeFile = rootProject.file("keystore/ame-honey-lab.jks")
            storePassword = "amehoneylab"; keyAlias = "amehoneylab"; keyPassword = "amehoneylab"
        }
    }
    buildTypes { release { signingConfig = signingConfigs.getByName("ame"); isMinifyEnabled = false } }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    kotlinOptions { jvmTarget = "17" }
    lint { checkReleaseBuilds = false; abortOnError = false }
}
