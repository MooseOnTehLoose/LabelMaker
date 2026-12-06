import java.util.Properties

plugins {
    id("com.android.application")
}

// Release signing. The key lives outside the repo: by default in
// ~/Android/keys/labelmaker-release.properties (storeFile, storePassword,
// keyAlias, keyPassword), or wherever -Plabelmaker.signing=<file> points,
// or in the environment: LABELMAKER_STORE_FILE, LABELMAKER_STORE_PASSWORD,
// LABELMAKER_KEY_ALIAS and LABELMAKER_KEY_PASSWORD. Without any of them,
// release builds are unsigned.
val signingFile = file(
    providers.gradleProperty("labelmaker.signing").orNull
        ?: "${System.getProperty("user.home")}/Android/keys/labelmaker-release.properties",
)
val signing = Properties().apply {
    val env = mapOf(
        "storeFile" to "LABELMAKER_STORE_FILE",
        "storePassword" to "LABELMAKER_STORE_PASSWORD",
        "keyAlias" to "LABELMAKER_KEY_ALIAS",
        "keyPassword" to "LABELMAKER_KEY_PASSWORD",
    ).mapValues { providers.environmentVariable(it.value).orNull }
    if (env.values.all { !it.isNullOrEmpty() }) {
        env.forEach { (k, v) -> setProperty(k, v) }
    } else if (signingFile.isFile) {
        signingFile.inputStream().use { load(it) }
    }
}

android {
    namespace = "io.github.mooseontehloose.labelmaker"
    compileSdk = 36

    defaultConfig {
        applicationId = "io.github.mooseontehloose.labelmaker"
        minSdk = 30
        targetSdk = 36
        versionCode = 2
        versionName = "0.1.0-alpha.2"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    signingConfigs {
        if (signing.isNotEmpty()) {
            create("release") {
                storeFile = file(signing.getProperty("storeFile"))
                storePassword = signing.getProperty("storePassword")
                keyAlias = signing.getProperty("keyAlias")
                keyPassword = signing.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.findByName("release")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    // Drawing and reading barcodes (Apache 2.0).
    implementation("com.google.zxing:core:3.5.4")
    testImplementation("junit:junit:4.13.2")
    // Android's org.json is only a stub in JVM unit tests.
    testImplementation("org.json:json:20260814")
    // On-device tests (./gradlew connectedDebugAndroidTest); not part of the app.
    androidTestImplementation("androidx.test:runner:1.7.0")
    androidTestImplementation("androidx.test.ext:junit:1.3.0")
}
