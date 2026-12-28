plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
}

android {
    namespace = "at.stefl.kinora.shared"
    compileSdk { version = release(37) { minorApiLevel = 2 } }

    defaultConfig { minSdk = 34 }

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
        disable += "ObsoleteLintCustomCheck"
    }
}

ksp { arg("room.schemaLocation", "$projectDir/schemas") }

dependencies {
    api(project(":core"))
    api(libs.room.runtime)
    ksp(libs.room.compiler)

    api(platform(libs.compose.bom))
    api(libs.compose.ui)
    api(libs.compose.foundation)
    api(libs.lifecycle.compose)
    api(libs.core.ktx)
    api(libs.coroutines)
    implementation(libs.play.wearable)

    constraints {
        // Compose brings an older one. With that a swipe back crashes when it closes a menu or a
        // dialog.
        api(libs.navigationevent)
    }
}
