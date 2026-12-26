plugins {
    id("com.android.application")
}

android {
    namespace = "com.louchart.nicksummon"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.louchart.nicksummon"
        minSdk = 26
        targetSdk = 36
        versionCode = 3
        versionName = "1.2"
    }
    buildTypes {
        release {
            isMinifyEnabled = false
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

// No dependencies on purpose: plain Android framework only,
// so the GitHub Actions build has nothing extra to download.
