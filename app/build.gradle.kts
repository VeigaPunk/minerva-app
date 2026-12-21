import java.util.Properties

plugins {
    id("com.android.application")
}

val keystoreProperties = Properties().apply {
    val file = rootProject.file("keystore.properties")
    if (file.exists()) file.inputStream().use { load(it) }
}

// The Play upload key lives outside the repository; point -Pminerva.playSigning (or
// MINERVA_PLAY_SIGNING) at a properties file with storeFile/storePassword/keyAlias/keyPassword.
val playSigningProperties = Properties().apply {
    val path = providers.gradleProperty("minerva.playSigning")
        .orElse(providers.environmentVariable("MINERVA_PLAY_SIGNING")).orNull
    if (path != null) file(path).inputStream().use { load(it) }
}

android {
    namespace = "com.minervaapk"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.minervaapk"
        minSdk = 29
        targetSdk = 36
        versionCode = 4
        versionName = "1.2.1"
    }

    signingConfigs {
        if (keystoreProperties.getProperty("keystore") != null) {
            create("release") {
                storeFile = file(keystoreProperties.getProperty("keystore"))
                storePassword = keystoreProperties.getProperty("storePassword")
                keyAlias = keystoreProperties.getProperty("keyAlias")
                keyPassword = keystoreProperties.getProperty("keyPassword")
            }
        }
        if (playSigningProperties.getProperty("storeFile") != null) {
            create("play") {
                storeFile = file(playSigningProperties.getProperty("storeFile"))
                storePassword = playSigningProperties.getProperty("storePassword")
                keyAlias = playSigningProperties.getProperty("keyAlias")
                keyPassword = playSigningProperties.getProperty("keyPassword")
            }
        }
    }

    // full: the GitHub/F-Droid build with every catalog. play: Google Play build limited to
    // public-domain books and open-access papers; LibGen and Sci-Hub code lives only in src/full.
    // Debug builds keep the debug key: a build type's signing config wins over a flavor's.
    flavorDimensions += "distribution"
    productFlavors {
        create("full") {
            dimension = "distribution"
            isDefault = true
            signingConfigs.findByName("release")?.let { signingConfig = it }
        }
        create("play") {
            dimension = "distribution"
            signingConfigs.findByName("play")?.let { signingConfig = it }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    applicationVariants.configureEach {
        val variant = this
        outputs.configureEach {
            if (this is com.android.build.gradle.internal.api.BaseVariantOutputImpl) {
                val flavor = if (variant.flavorName == "play") "-play" else ""
                val type = if (variant.buildType.name == "release") "" else "-debug"
                outputFileName = "minerva$flavor$type.apk"
            }
        }
    }
}
dependencies {
    "fullImplementation"("org.jsoup:jsoup:1.18.3")
    testImplementation("org.json:json:20260814")
    testImplementation("net.sf.kxml:kxml2:2.3.0")
    testImplementation("junit:junit:4.13.2")
}
