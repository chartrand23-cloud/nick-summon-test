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
        versionCode = 5
        versionName = "1.3.1"
    }
    // Fixed test signing key (committed on purpose, test app only —
    // never a Play/store key) so every build has the same signature
    // and installs over the previous one. Without this, each GitHub
    // Actions runner invents a new debug key and Android forces an
    // uninstall before every install.
    signingConfigs {
        create("nickTest") {
            storeFile = file("../nick-test.keystore")
            storePassword = "nicktest"
            keyAlias = "nick"
            keyPassword = "nicktest"
            storeType = "PKCS12"
        }
    }
    buildTypes {
        debug {
            signingConfig = signingConfigs.getByName("nickTest")
        }
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("nickTest")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

// No dependencies on purpose: plain Android framework only,
// so the GitHub Actions build has nothing extra to download.
