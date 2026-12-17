plugins {
    id("com.android.application")
}

android {
    namespace = "com.jeremy.sampleplugin"
    compileSdk = 37
    defaultConfig {
        applicationId = "com.jeremy.sampleplugin"
        minSdk = 24
        targetSdk = 37
        versionCode = 1
        versionName = "1.0.0"
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    compileOnly(project(":plugin-api"))
}
