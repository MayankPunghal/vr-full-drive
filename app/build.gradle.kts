import java.util.Properties

plugins {
    id("com.android.application")
}

// Release signing: CI passes SIGNING_* env vars (from GitHub secrets); this PC uses the
// git-ignored keystore.properties. Same key everywhere, so updates install over each other.
val localSigning = rootProject.file("keystore.properties").takeIf { it.exists() }
    ?.let { f -> Properties().apply { f.inputStream().use { load(it) } } }
fun signing(env: String, key: String): String? = System.getenv(env) ?: localSigning?.getProperty(key)

// CI sets VERSION_CODE to the workflow run number.
val buildNumber = System.getenv("VERSION_CODE")?.toIntOrNull() ?: 1

android {
    namespace = "dev.jiodive.vr"
    compileSdk = 37
    ndkVersion = "29.0.14206865"

    defaultConfig {
        applicationId = "dev.jiodive.vr"
        minSdk = 29
        targetSdk = 37
        versionCode = buildNumber
        versionName = "0.1.$buildNumber"
        ndk { abiFilters += listOf("arm64-v8a", "x86_64") }
    }

    signingConfigs {
        val store = signing("SIGNING_STORE_FILE", "storeFile")
        if (store != null) create("release") {
            storeFile = file(store)
            storePassword = signing("SIGNING_STORE_PASSWORD", "storePassword")
            keyAlias = signing("SIGNING_KEY_ALIAS", "keyAlias")
            keyPassword = signing("SIGNING_KEY_PASSWORD", "keyPassword")
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.findByName("release") ?: signingConfigs.getByName("debug")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    implementation(project(":cardboard"))
    implementation("androidx.appcompat:appcompat:1.7.1")
    implementation("androidx.webkit:webkit:1.14.0")
    implementation("androidx.media3:media3-exoplayer:1.11.1")
    implementation("androidx.media3:media3-ui:1.11.1")
    implementation("com.google.protobuf:protobuf-javalite:3.19.4")
    testImplementation("junit:junit:4.13.2")
}
