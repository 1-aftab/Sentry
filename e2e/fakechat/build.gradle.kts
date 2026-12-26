plugins { id("com.android.application") }

android {
    namespace = "fake"
    compileSdk = 37
    defaultConfig {
        minSdk = 24
        targetSdk = 28
        versionCode = 1
        versionName = "1"
    }
    flavorDimensions += "app"
    productFlavors {
        // Pretends to be WhatsApp, so Sentry sees it as one of its apps.
        create("wa") { applicationId = "com.whatsapp" }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}
