plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "de.mecrytv.remotetv"
    compileSdk = 37

    defaultConfig {
        applicationId = "de.mecrytv.remotetv"
        minSdk = 26
        // Ab targetSdk 37 braucht jeder Zugriff ins WLAN die Laufzeitberechtigung ACCESS_LOCAL_NETWORK.
        targetSdk = 36
        versionCode = 10
        versionName = "1.9"
    }
    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
            // shortcut: Debug-Schlüssel reicht zum privaten Installieren, für eine Veröffentlichung eigenen Schlüssel anlegen.
            signingConfig = signingConfigs.getByName("debug")
        }
    }
    buildFeatures { compose = true }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    testOptions { unitTests.isIncludeAndroidResources = true }
}

dependencies {
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.foundation)
    implementation(libs.activity.compose)
    implementation(libs.lifecycle.runtime.compose)
    implementation(libs.lifecycle.viewmodel.compose)
    testImplementation(platform(libs.compose.bom))
    testImplementation(libs.compose.ui.test.junit4)
    testImplementation(libs.junit)
    testImplementation(libs.robolectric)
    debugImplementation(libs.compose.ui.test.manifest)
}

tasks.withType<Test>().configureEach {
    maxParallelForks = 2
    testLogging.showStandardStreams = System.getenv("ROKU_IP") != null
}
