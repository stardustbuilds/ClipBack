plugins { id("com.android.application") }

android {
    namespace = "app.clipback"
    compileSdk = 37
    defaultConfig {
        applicationId = "app.clipback"
        minSdk = 29
        targetSdk = 37
        versionCode = 1
        versionName = "1.0"
        ndk { abiFilters += "arm64-v8a" }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}
