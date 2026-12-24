plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "at.stefl.kinora.wear"
    compileSdk { version = release(37) { minorApiLevel = 2 } }

    defaultConfig {
        applicationId = "at.stefl.kinora"
        minSdk = 34
        targetSdk = 37
        // The phone app has the same application ID, so this is its code plus one.
        versionCode = 1001
        versionName = "0.1.0"
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
            // For one's own devices: as fast as a real release, without a key for it.
            if (providers.gradleProperty("debugKey").isPresent)
                signingConfig = signingConfigs.getByName("debug")
        }
    }

    buildFeatures { compose = true }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    lint {
        abortOnError = true
        warningsAsErrors = true
        // A newer dependency or Gradle is not a defect of this code.
        disable += "GradleDependency"
        disable += "NewerVersionAvailable"
        disable += "AndroidGradlePluginVersion"
    }
}

dependencies {
    implementation(project(":shared"))
    implementation(libs.play.wearable)
    implementation(libs.health.services)
    implementation(libs.lifecycle.service)
    implementation(libs.complications)
    implementation(libs.tiles)
    implementation(libs.protolayout)
    implementation(libs.protolayout.material3)
    implementation(libs.concurrent.futures)
    implementation(libs.ongoing)
    implementation(libs.work)
    implementation(libs.wear.compose.foundation)
    implementation(libs.wear.compose.material3)
    implementation(libs.activity.compose)
}
