plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "app.duetwatch.wear"
    compileSdk { version = release(37) { minorApiLevel = 2 } }
    defaultConfig {
        applicationId = "io.github.kkarageorge.duetwatch"
        minSdk = 30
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
    // An old androidx.fragment comes in through a library. The check is about FragmentActivity,
    // which this app does not use (MainActivity is a ComponentActivity), so it must not stop the release build.
    lint.disable += "InvalidFragmentVersionForActivityResult"
    buildFeatures.compose = true
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    implementation(project(":shared"))
    implementation(libs.wear.compose.material3)
    implementation(libs.wear.compose.foundation)
    implementation(libs.wear.compose.navigation)
    implementation(libs.wear.input)
    implementation(libs.wear.remote.interactions)
    implementation(libs.wear.tiles)
    implementation(libs.protolayout)
    implementation(libs.protolayout.material3)
    implementation(libs.complications.data.source.ktx)
    implementation(libs.activity.compose)
    implementation(libs.lifecycle.runtime.compose)
    implementation(libs.coroutines.play.services)
    testImplementation(libs.junit)
    testImplementation(libs.coroutines.test)
}
