plugins {
    id("com.android.application")
}

val releaseStoreFile = System.getenv("SOLTV_STORE_FILE")
val releaseStorePassword = System.getenv("SOLTV_STORE_PASSWORD")
val releaseKeyAlias = System.getenv("SOLTV_KEY_ALIAS")
val releaseKeyPassword = System.getenv("SOLTV_KEY_PASSWORD")

android {
    namespace = "tv.soloviev.live"
    compileSdk = 37

    defaultConfig {
        applicationId = "tv.soloviev.live"
        minSdk = 26
        targetSdk = 37
        versionCode = 1
        versionName = "1.0.0"
    }

    signingConfigs {
        if (!releaseStoreFile.isNullOrBlank()) {
            create("persistentRelease") {
                storeFile = file(releaseStoreFile)
                storePassword = releaseStorePassword
                keyAlias = releaseKeyAlias
                keyPassword = releaseKeyPassword
            }
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildTypes {
        debug {
            // Standard Android debug key; independent from the release identity.
        }
        release {
            if (!releaseStoreFile.isNullOrBlank()) {
                signingConfig = signingConfigs.getByName("persistentRelease")
            }
            isMinifyEnabled = false
        }
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.media3:media3-exoplayer:1.5.1")
    implementation("androidx.media3:media3-exoplayer-hls:1.5.1")
    implementation("androidx.media3:media3-exoplayer-dash:1.5.1")
    implementation("androidx.media3:media3-ui:1.5.1")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("org.jsoup:jsoup:1.18.3")
}
