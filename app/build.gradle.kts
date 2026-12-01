plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "at.htlybbs.blegps"
    compileSdk = 35

    defaultConfig {
        applicationId = "at.htlybbs.blegps"
        // Android 10 (API 29) wie im technischen Konzept, damit auch ältere Handys im Team laufen. Für Android 10/11
        // gibt es eigene Wege bei Bluetooth-Berechtigungen (Standort statt „Geräte in der Nähe“) und Test-Provider.
        minSdk = 29
        targetSdk = 35
        versionCode = 4
        versionName = "1.3"
    }

    buildTypes {
        release {
            // Teilen-Build für Handys im Team: mit R8 verkleinert und mit dem Debug-Schlüssel signiert, damit er
            // ohne eigenen Release-Keystore installierbar ist. Nicht für den Play Store gedacht (Nicht-Ziel).
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.getByName("debug")
            ndk { abiFilters += listOf("arm64-v8a", "armeabi-v7a") }   // nur Handy-Prozessoren; Emulatoren nutzen den Debug-Build
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    buildFeatures {
        compose = true
    }
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2024.12.01"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
    implementation("com.google.android.gms:play-services-location:21.3.0")
    // Karte: MapLibre (Open Source, kein API-Key). 13.0.0 bringt das Farbrelief (ColorReliefLayer) und braucht noch
    // kein Kotlin 2.2 (ab 13.1). Echtes 3D-Gelände unterstützt MapLibre Native für Android in keiner Version.
    // OpenGL-Variante: das Standardpaket rendert mit Vulkan und stürzte beim Verlassen der Karte ab (Emulator, 21.10.2026).
    implementation("org.maplibre.gl:android-sdk-opengl:13.0.0")

    testImplementation("junit:junit:4.13.2")
    // Echte org.json-Implementierung für JVM-Tests (in android.jar nur Stubs)
    testImplementation("org.json:json:20240303")
}
