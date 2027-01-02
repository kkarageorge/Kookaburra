plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "app.duetwatch.mobile"
    compileSdk { version = release(37) { minorApiLevel = 2 } }
    defaultConfig {
        applicationId = "io.github.kkarageorge.duetwatch"
        minSdk = 31
        targetSdk = 36
        // One version for both apps: the release workflow counts up, and installed apps compare it.
        versionCode = (System.getenv("VERSION_CODE") ?: "1").toInt()
        versionName = "1.0.$versionCode"
    }
    // KK's key, the same one that signs his other apps. Without it (pull requests) the debug key is used.
    val key = System.getenv("KEYSTORE_PATH")
    if (key != null) signingConfigs.create("release") {
        storeFile = file(key)
        storePassword = System.getenv("KEYSTORE_PASSWORD")
        keyAlias = "kookaburra"
        keyPassword = System.getenv("KEYSTORE_PASSWORD")
    }
    buildTypes {
        release {
            signingConfig = signingConfigs.getByName(if (key != null) "release" else "debug")
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), rootProject.file("proguard-rules.pro"))
        }
    }
    buildFeatures.compose = true
    testOptions.unitTests.isIncludeAndroidResources = true
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    implementation(project(":shared"))
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.material3)
    implementation(libs.activity.compose)
    implementation(libs.coroutines.play.services)
    testImplementation(libs.junit)
    testImplementation(libs.robolectric)
}
