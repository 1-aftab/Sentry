import groovy.json.JsonSlurper

// Sentry has its own version stream, independent of Aesterisk's root version.json.
val sentryVersionFile = rootProject.file("sentry/version.json")
val parsedSentryVersion = if (sentryVersionFile.exists()) {
    @Suppress("UNCHECKED_CAST")
    JsonSlurper().parseText(sentryVersionFile.readText()) as Map<String, Any>
} else {
    mapOf("version_code" to 1, "version_name" to "1.0.0")
}
val sentryVersionCode = (parsedSentryVersion["version_code"] as? Number)?.toInt() ?: 1
val sentryVersionName = (parsedSentryVersion["version_name"] as? String) ?: "1.0.0"

plugins {
  alias(libs.plugins.android.application)
  // Applying the serialization plugin is what brings Kotlin compilation into this module —
  // the same plugin set :app uses (there is no separate kotlin-android entry in the catalog).
  alias(libs.plugins.kotlin.serialization)
  alias(libs.plugins.compose.compiler)
  alias(libs.plugins.ksp)
}

android {
    namespace = "com.aesterisks.sentry"
    compileSdk = 37
    compileSdkMinor = 1

    defaultConfig {
        applicationId = "com.aesterisks.sentry"
        minSdk = 24
        // Same target as Aesterisk: notification-listener behaviour and the quick-reply
        // RemoteInput flow are proven on 28.
        targetSdk = 28
        versionCode = sentryVersionCode
        versionName = sentryVersionName
    }

    // The release key is never committed: this repository is public, and anyone holding the
    // key could ship a fake update. CI provides it through environment variables that come
    // from GitHub Actions secrets. Without them `assembleRelease` produces an unsigned APK
    // and `assembleDebug` uses the local Android debug key.
    val releaseKeystore = System.getenv("SENTRY_KEYSTORE_FILE")?.takeIf { it.isNotBlank() }
    signingConfigs {
        if (releaseKeystore != null) {
            create("release") {
                storeFile = file(releaseKeystore)
                storeType = "PKCS12"
                storePassword = System.getenv("SENTRY_KEYSTORE_PASSWORD")
                keyAlias = "aura-debug"
                keyPassword = System.getenv("SENTRY_KEYSTORE_PASSWORD")
            }
        }
    }

    buildTypes {
        debug {
            // Installs next to the released app and has the notification check. See src/debug.
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-debug"
        }
        release {
            // Unminified, so no extra proguard rules are needed.
            isMinifyEnabled = false
            signingConfigs.findByName("release")?.let { signingConfig = it }
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    lint {
        checkReleaseBuilds = false
        abortOnError = false
        disable += "ExpiredTargetSdkVersion"
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    base {
        archivesName.set("sentry")
    }
}

kotlin {
    jvmToolchain(21)
}

ksp {
    // Kept in Git so a later version can migrate the database without losing records.
    arg("room.schemaLocation", "$projectDir/schemas")
}

dependencies {
    val composeBom = platform(libs.androidx.compose.bom)
    implementation(composeBom)

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.activity.compose)

    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.extended)
    debugImplementation(libs.androidx.compose.ui.tooling)

    implementation(libs.okhttp)

    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    ksp(libs.androidx.room.compiler)

    testImplementation(libs.junit)
    // Android's own org.json is only a stub in unit tests.
    testImplementation(libs.org.json)
    testImplementation(libs.kotlinx.coroutines.test)
}
