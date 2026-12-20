import java.io.FileInputStream
import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

val releaseKeystoreProps = Properties().apply {
    val candidates = listOf(
        rootProject.file("keystore.properties"),
        file("/workspace/sidekick2-keys/keystore.properties"),
    )
    candidates.firstOrNull { it.exists() }?.let { f ->
        FileInputStream(f).use { load(it) }
    }
}

fun releaseSigningProp(propKey: String, envKey: String): String? =
    System.getenv(envKey)?.takeIf { it.isNotBlank() }
        ?: releaseKeystoreProps.getProperty(propKey)?.takeIf { it.isNotBlank() }

android {
    namespace = "com.sudocodyk.buddylist"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.sudocodyk.buddylist"
        minSdk = 26
        targetSdk = 35
        versionCode = 4
        versionName = "2.0.1"
        vectorDrawables { useSupportLibrary = true }
    }

    signingConfigs {
        // A fixed, public, throwaway debug key checked into the repo so debug CI builds share a cert.
        getByName("debug") {
            storeFile = file("debug.keystore")
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
        create("release") {
            val ksPath = releaseSigningProp("storeFile", "KEYSTORE_FILE")
            if (ksPath != null) {
                storeFile = if (ksPath.startsWith("/")) file(ksPath) else rootProject.file(ksPath)
            }
            storePassword = releaseSigningProp("storePassword", "KEYSTORE_PASSWORD")
            keyAlias = releaseSigningProp("keyAlias", "KEY_ALIAS")
            keyPassword = releaseSigningProp("keyPassword", "KEY_PASSWORD")
        }
    }

    buildTypes {
        debug {
            signingConfig = signingConfigs.getByName("debug")
        }
        release {
            val rel = signingConfigs.getByName("release")
            if (rel.storeFile?.exists() == true) {
                signingConfig = rel
            }
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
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
    packaging {
        resources { excludes += "/META-INF/{AL2.0,LGPL2.1}" }
    }
    testOptions {
        unitTests.isReturnDefaultValues = true
    }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2024.10.01")
    implementation(composeBom)

    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
    implementation("androidx.exifinterface:exifinterface:1.3.7")

    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.ui:ui-tooling-preview")
    debugImplementation("androidx.compose.ui:ui-tooling")

    // Networking: REST + Socket.IO (BlueBubbles server speaks Socket.IO v4, allowEIO3)
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("io.socket:socket.io-client:2.1.1") {
        exclude(group = "org.json", module = "json") // Android ships org.json
    }
    // Encrypted storage for the server password
    implementation("androidx.security:security-crypto:1.1.0-alpha06")
    // Inline image attachments
    implementation("io.coil-kt:coil-compose:2.7.0")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
}
