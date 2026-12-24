plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "at.stefl.kinora"
    compileSdk { version = release(37) { minorApiLevel = 2 } }

    defaultConfig {
        applicationId = "at.stefl.kinora"
        minSdk = 34
        targetSdk = 37
        // The watch app has the same application ID, so its code is one higher.
        versionCode = 1000
        versionName = "0.1.0"

        // Google Maps is used when there is a key, else OpenFreeMap. See README.md.
        val mapsKey = providers.gradleProperty("MAPS_API_KEY").orElse("").get()
        manifestPlaceholders["mapsKey"] = mapsKey
        buildConfigField("boolean", "GOOGLE_MAPS", "${mapsKey.isNotEmpty()}")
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

    buildFeatures {
        compose = true
        buildConfig = true
    }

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
        // Checks that a library (androidx.lifecycle) brings for another version of lint.
        disable += "ObsoleteLintCustomCheck"
        // This app does not use Timber, only a library brings its checks.
        disable += "LogNotTimber"
    }
}

dependencies {
    implementation(project(":shared"))

    implementation(libs.compose.material3)
    implementation(libs.activity.compose)
    implementation(libs.navigation.compose)
    implementation(libs.lifecycle.service)
    implementation(libs.work)
    implementation(libs.health.connect)
    implementation(libs.glance)
    implementation(libs.play.wearable)
    implementation(libs.play.fitness)
    implementation(libs.play.location)
    implementation(libs.maplibre)
    implementation(libs.maps.compose)
}
