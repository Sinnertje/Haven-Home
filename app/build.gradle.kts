plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "nl.ourhaven.home"
    compileSdk = 35

    defaultConfig {
        applicationId = "nl.ourhaven.home"
        minSdk = 26
        targetSdk = 34
        // Op GitHub is het versienummer gelijk aan het buildnummer, zodat de app zelf kan vergelijken.
        versionCode = (project.findProperty("buildNumber") as String?)?.toIntOrNull() ?: 1
        versionName = "0.24.0"
    }

    // Vaste (openbare) sleutel, zodat nieuwe builds over de oude heen te installeren zijn.
    signingConfigs {
        create("fixed") {
            storeFile = file("haven-home.keystore")
            storePassword = "android"
            keyAlias = "havenhome"
            keyPassword = "android"
        }
    }

    buildTypes {
        release {
            signingConfig = signingConfigs.getByName("fixed")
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
}

dependencies {
    // Videospeler van Google, voor de opnames van de deurbel.
    implementation("androidx.media3:media3-exoplayer:1.5.1")
    implementation("androidx.media3:media3-ui:1.5.1")
    // Maakt van de tekening een plaatje voor de widget.
    implementation("com.caverock:androidsvg-aar:1.4")
}
