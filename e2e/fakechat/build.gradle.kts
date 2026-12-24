plugins { alias(libs.plugins.android.application) }
android {
    namespace = "fake"
    compileSdk = 37
    compileSdkMinor = 1
    defaultConfig { minSdk = 26; targetSdk = 28; versionCode = 1; versionName = "1" }
    flavorDimensions += "app"
    productFlavors {
        create("wa") { dimension = "app"; applicationId = "com.whatsapp" }
        create("ig") { dimension = "app"; applicationId = "com.instagram.android" }
        create("dc") { dimension = "app"; applicationId = "com.discord" }
    }
}
