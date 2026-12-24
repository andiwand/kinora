plugins {
    alias(libs.plugins.android.application)
}

android {
    namespace = "at.stefl.kinora.watchface"
    compileSdk { version = release(37) { minorApiLevel = 2 } }

    defaultConfig {
        applicationId = "at.stefl.kinora.watchface"
        minSdk = 34
        targetSdk = 37
        versionCode = 1000
        versionName = "0.1.0"
    }

    // The format allows no code at all: no Kotlin library, and R8 drops the generated classes.
    enableKotlin = false
    buildTypes {
        configureEach { isMinifyEnabled = true }
        if (providers.gradleProperty("debugKey").isPresent)
            release { signingConfig = signingConfigs.getByName("debug") }
    }

    lint {
        abortOnError = true
        warningsAsErrors = true
        // A newer dependency or Gradle is not a defect of this code.
        disable += "GradleDependency"
        disable += "NewerVersionAvailable"
        disable += "AndroidGradlePluginVersion"
        // The system finds the resources of a watch face by their names.
        disable += "UnusedResources"
        // The shrinker would not see that either.
        disable += "NotShrinkingResources"
        // A watch face stores nothing, so there is nothing to back up.
        disable += "DataExtractionRules"
    }
}
