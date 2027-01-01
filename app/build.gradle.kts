import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

// An optional keystore.properties (gitignored) signs local release builds. CI doesn't write one: it
// builds with the debug key and re-signs the APK with the release key (v3 only, signing/README.md).
// Builds without it fall back to the debug key.
val keystoreProps = Properties().apply {
    val f = rootProject.file("keystore.properties")
    if (f.exists()) f.inputStream().use { load(it) }
}

android {
    namespace = "dev.dawnofwar911.enhancedglance"
    compileSdk {
        version = release(37) {
            minorApiLevel = 2
        }
    }
    buildToolsVersion = "37.0.0"

    defaultConfig {
        applicationId = "dev.dawnofwar911.enhancedglance"
        minSdk = 31
        targetSdk = 37
        // Build number: CI run number plus BUILD_NUMBER_OFFSET (build.yml: the repo was recreated, run numbers
        // restarted), or BUILD_NUMBER, which release.yml sets for a stable release.
        versionCode = System.getenv("BUILD_NUMBER")?.toIntOrNull()
            ?: ((System.getenv("GITHUB_RUN_NUMBER") ?: "1").toInt() + (System.getenv("BUILD_NUMBER_OFFSET") ?: "0").toInt())
        // A stable release (release.yml, built on its v1.2.3 tag) is exactly "1.2.3" (RELEASE_VERSION);
        // nightly, pull request and local builds are "<appVersion>-<short sha>", where appVersion
        // (gradle.properties) is the latest stable release; the updater reads only the sha after the last '-'.
        val appVersion = (project.findProperty("appVersion") as String?)?.takeIf { it.isNotBlank() } ?: "1.0.0"
        versionName = System.getenv("RELEASE_VERSION")?.takeIf { it.isNotBlank() }
            ?: ("$appVersion-" + (System.getenv("GITHUB_SHA")?.take(7) ?: "local"))
    }

    signingConfigs {
        create("ci") {
            if (keystoreProps.isNotEmpty()) {
                storeFile = file(keystoreProps.getProperty("storeFile"))
                storePassword = keystoreProps.getProperty("storePassword")
                keyAlias = keystoreProps.getProperty("keyAlias")
                keyPassword = keystoreProps.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = if (keystoreProps.isNotEmpty()) signingConfigs.getByName("ci") else signingConfigs.getByName("debug")
        }
    }

    buildFeatures {
        compose = true
        buildConfig = true
        aidl = true // IGlanceProvider/IGlanceListener now come from :core-protocol (origami-core); harmless with no local AIDL
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }

    lint {
        checkReleaseBuilds = false
        // CI runs lintDebug and publishes the report; existing findings don't fail the build.
        abortOnError = false
        // Translations are machine-made and may lag behind English; an untranslated string falls
        // back to English, so it is a warning, not an error.
        warning += "MissingTranslation"
    }

    testOptions {
        // JVM unit tests (app/src/test) cover pure logic; Android stubs answer with defaults.
        unitTests.isReturnDefaultValues = true
    }
}

dependencies {
    implementation(project(":core-protocol"))
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.datastore.preferences)
    implementation(libs.androidx.profileinstaller)
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.material3)
    implementation(libs.compose.material.icons)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.smartspacer.sdk.plugin)
    implementation(libs.okhttp)
    // F1 live tracker core (f1/core): the JSON element API only, no serialization plugin
    implementation(libs.kotlinx.serialization.json)

    testImplementation(libs.junit)
    testImplementation(libs.mockito.core)
    testImplementation(libs.org.json)
}
