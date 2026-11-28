plugins {
    id("com.android.application")
}

android {
    namespace = "com.minervaapk"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.minervaapk"
        minSdk = 29
        targetSdk = 36
        versionCode = 2
        versionName = "1.1"
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    applicationVariants.configureEach {
        val variant = this
        outputs.configureEach {
            if (this is com.android.build.gradle.internal.api.BaseVariantOutputImpl) {
                outputFileName = "Minerva-APK-${variant.name}-${variant.versionName}.apk"
            }
        }
    }
}
dependencies {
    testImplementation("org.json:json:20260814")
    testImplementation("net.sf.kxml:kxml2:2.3.0")
    testImplementation("junit:junit:4.13.2")
}
