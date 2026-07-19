plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.emcc.trainer"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.emcc.trainer"
        minSdk = 26
        targetSdk = 34
        versionCode = 2
        versionName = "1.1"
    }

    // Checked-in debug keystore (standard well-known "android" password) so
    // every CI build is signed identically — otherwise each fresh runner
    // invents its own key and updated APKs refuse to install over the old
    // one. Debug/sideload use only; not a secret worth protecting.
    signingConfigs {
        getByName("debug") {
            storeFile = file("../keystore/debug.keystore")
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
        }
        debug {
            signingConfig = signingConfigs.getByName("debug")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }

    sourceSets {
        getByName("main") {
            assets.srcDir(layout.buildDirectory.dir("generated/webAssets"))
        }
    }
}

// The WebView UI is the repo's existing web app, bundled as assets at build
// time — single source of truth, nothing duplicated into android/.
val syncWebAssets = tasks.register<Sync>("syncWebAssets") {
    into(layout.buildDirectory.dir("generated/webAssets"))
    from(rootDir.resolve("../app")) { into("www/app") }
    from(rootDir.resolve("../data")) { into("www/data") }
    from(rootDir.resolve("../nfc-writer")) { into("www/nfc-writer") }
    exclude("**/README.md")
}

tasks.named("preBuild") {
    dependsOn(syncWebAssets)
}

dependencies {
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("androidx.activity:activity-ktx:1.9.1")
    implementation("androidx.core:core-ktx:1.13.1")
}
