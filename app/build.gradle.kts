import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.secrets)
    alias(libs.plugins.google.services)
}

android {
    namespace = "com.example"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.aistudio.yarkhoon.scbqdm"
        minSdk = 26
        targetSdk = 36
        versionCode = 5
        versionName = "1.1.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    // Signing.
    // Release builds are signed with the real upload key when it is configured, either in
    // keystore.properties / .env (both git-ignored) or as environment variables:
    //   YARKHOON_UPLOAD_STORE_FILE, YARKHOON_UPLOAD_STORE_PASSWORD,
    //   YARKHOON_UPLOAD_KEY_ALIAS, YARKHOON_UPLOAD_KEY_PASSWORD
    // Without it, release falls back to debug.keystore (when present) as before, and Gradle
    // prints a warning, because Google Play rejects bundles signed with a debug key.
    val signingProps = Properties().apply {
        listOf("keystore.properties", ".env").map { rootProject.file(it) }
            .filter { it.isFile }
            .forEach { f -> f.inputStream().use { load(it) } }
    }
    fun signingValue(key: String): String? =
        (System.getenv(key) ?: signingProps.getProperty(key))?.trim()?.trim('"')?.takeIf { it.isNotEmpty() }

    val debugKeystore = rootProject.file("debug.keystore")
    val uploadStoreFile = signingValue("YARKHOON_UPLOAD_STORE_FILE")?.let { rootProject.file(it) }
    val uploadStorePassword = signingValue("YARKHOON_UPLOAD_STORE_PASSWORD")
    val uploadKeyPassword = signingValue("YARKHOON_UPLOAD_KEY_PASSWORD") ?: uploadStorePassword
    val uploadKeyAlias = signingValue("YARKHOON_UPLOAD_KEY_ALIAS") ?: "upload"
    val hasUploadKey = uploadStoreFile?.isFile == true && uploadStorePassword != null

    signingConfigs {
        if (debugKeystore.isFile) {
            create("debugConfig") {
                storeFile = debugKeystore
                storePassword = "android"
                keyAlias = "androiddebugkey"
                keyPassword = "android"
            }
        }
        if (hasUploadKey) {
            create("release") {
                storeFile = uploadStoreFile
                storePassword = uploadStorePassword
                keyAlias = uploadKeyAlias
                keyPassword = uploadKeyPassword
            }
        } else if (debugKeystore.isFile) {
            logger.warn(
                "WARNING: release build is signed with debug.keystore. Google Play will reject it. " +
                    "Set YARKHOON_UPLOAD_STORE_FILE and YARKHOON_UPLOAD_STORE_PASSWORD to sign with the upload key."
            )
            create("release") {
                storeFile = debugKeystore
                storePassword = "android"
                keyAlias = "androiddebugkey"
                keyPassword = "android"
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            signingConfigs.findByName("release")?.let { signingConfig = it }
        }
        debug {
            // Uses debug.keystore when present; otherwise Android's default debug key.
            signingConfigs.findByName("debugConfig")?.let { signingConfig = it }
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    secrets {
        propertiesFileName = ".env"
        defaultPropertiesFileName = ".env.example"
        // Never compile signing passwords or server-side API keys into the app's BuildConfig.
        // Anything read from .env by this plugin ships inside the APK/AAB and can be extracted.
        ignoreList.add("YARKHOON_UPLOAD_.*")
        ignoreList.add("GEMINI_API_KEY")
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.ui)
    implementation(libs.androidx.ui.graphics)
    implementation(libs.androidx.ui.tooling.preview)
    implementation(libs.androidx.material3)
    implementation(libs.androidx.material.icons.extended)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.coil.compose)
    implementation(libs.androidx.media3.exoplayer)
    implementation(libs.androidx.media3.ui)
    implementation(libs.androidx.media3.transformer)
    implementation(libs.androidx.media3.effect)

    // Firebase (Stage 3, 4A, 5, 7 & 8 Integration)
    implementation(platform(libs.firebase.bom))
    implementation(libs.firebase.common)
    implementation(libs.firebase.auth)
    implementation(libs.firebase.firestore)
    implementation(libs.firebase.storage)
    implementation(libs.firebase.messaging)

    debugImplementation(libs.androidx.ui.tooling)
    testImplementation(libs.junit)
}
