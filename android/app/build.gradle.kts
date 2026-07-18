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
        versionCode = 1
        versionName = "1.0"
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
    implementation("androidx.webkit:webkit:1.11.0")
    implementation("androidx.core:core-ktx:1.13.1")
}
