import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

/**
 * Release signing comes from keystore.properties in the project root (git-ignored), or from
 * environment variables of the same meaning. Nothing secret is written in this file.
 *
 *   storeFile=/absolute/or/project-relative/path/my-release.jks   (or READER_KEYSTORE_FILE)
 *   storePassword=...                                              (or READER_KEYSTORE_PASSWORD)
 *   keyAlias=summarizer                                            (or READER_KEY_ALIAS)
 *   keyPassword=...                                                (or READER_KEY_PASSWORD)
 */
val keystoreProperties = Properties().apply {
    val file = rootProject.file("keystore.properties")
    if (file.exists()) file.inputStream().use(::load)
}

fun signingValue(property: String, env: String): String? =
    keystoreProperties.getProperty(property)?.takeIf { it.isNotBlank() } ?: System.getenv(env)?.takeIf { it.isNotBlank() }

android {
    namespace = "app.openwisprreader"
    compileSdk = 35

    defaultConfig {
        applicationId = "app.openwisprreader"
        minSdk = 33
        targetSdk = 35
        versionCode = 1
        versionName = "0.1.0"
    }

    signingConfigs {
        create("release") {
            signingValue("storeFile", "READER_KEYSTORE_FILE")?.let { storeFile = rootProject.file(it) }
            storePassword = signingValue("storePassword", "READER_KEYSTORE_PASSWORD")
            keyAlias = signingValue("keyAlias", "READER_KEY_ALIAS")
            keyPassword = signingValue("keyPassword", "READER_KEY_PASSWORD")
        }
    }

    buildTypes {
        release {
            isDebuggable = false
            isMinifyEnabled = false
            // Without keystore.properties or the variables, assembleRelease fails at signing
            // validation instead of producing an APK that can not be installed.
            signingConfig = signingConfigs.getByName("release")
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
    implementation("com.squareup.okhttp3:okhttp:4.12.0")

    testImplementation("junit:junit:4.13.2")
    // A real org.json for JVM unit tests; android.jar only has stubs.
    testImplementation("org.json:json:20240303")
}
