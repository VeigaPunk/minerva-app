plugins {
    id("com.android.application")
}

android {
    namespace = "com.minervaapk"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.minervaapk"
        minSdk = 24
        targetSdk = 36
        versionCode = 1
        versionName = "1.0"
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
    }
}
dependencies {
    testImplementation("org.json:json:20260814")
    testImplementation("junit:junit:4.13.2")
}
