import com.android.build.api.dsl.ApplicationExtension
import com.diffplug.gradle.spotless.SpotlessExtension

// AGP compiles Kotlin itself, with the newest version it finds here. core/ uses the same one.
buildscript { dependencies { classpath(libs.kotlin.gradle) } }

plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.android.library) apply false
    alias(libs.plugins.ksp) apply false
    alias(libs.plugins.kotlin.compose) apply false
    alias(libs.plugins.spotless) apply false
    alias(libs.plugins.about.libraries) apply false
}

val ktfmtVersion = libs.versions.ktfmt.get()

allprojects {
    apply(plugin = "com.diffplug.spotless")
    configure<SpotlessExtension> {
        kotlin {
            target("src/*/kotlin/**/*.kt")
            ktfmt(ktfmtVersion).kotlinlangStyle()
        }
        kotlinGradle {
            target("*.gradle.kts")
            ktfmt(ktfmtVersion).kotlinlangStyle()
        }
    }
}

// The version comes from the release tag (android-vX.Y.Z, through KINORA_VERSION).
val appVersion =
    providers
        .environmentVariable("KINORA_VERSION")
        .filter { it.isNotEmpty() }
        .map { it.removePrefix("android-v").removePrefix("v") }
        .getOrElse("0.1.0")
val versionBase =
    appVersion
        .split(".")
        .map { it.toInt() }
        .let { (major, minor, patch) ->
            require(minor < 100 && patch < 100) { "minor and patch must be below 100" }
            (major * 10_000 + minor * 100 + patch) * 10
        }

// The upload key of Google Play, from the environment (android-release.yml). Without it, a release
// build is unsigned. With -PdebugKey it has the debug key: for one's own devices, as fast as a real
// release.
val keystoreFile = providers.environmentVariable("KINORA_KEYSTORE_FILE").orNull
val debugKey = providers.gradleProperty("debugKey").isPresent

subprojects {
    plugins.withId("com.android.application") {
        configure<ApplicationExtension> {
            defaultConfig {
                // The phone and the watch app have the same application ID, so their codes differ.
                versionCode = versionBase + if (project.name == "wear") 1 else 0
                versionName = appVersion
            }
            if (keystoreFile != null)
                signingConfigs.create("release") {
                    storeFile = file(keystoreFile)
                    storePassword = providers.environmentVariable("KINORA_KEYSTORE_PASSWORD").get()
                    keyAlias = providers.environmentVariable("KINORA_KEY_ALIAS").get()
                    keyPassword = providers.environmentVariable("KINORA_KEY_PASSWORD").get()
                }
            buildTypes.named("release") {
                if (debugKey) signingConfig = signingConfigs.getByName("debug")
                else if (keystoreFile != null) signingConfig = signingConfigs.getByName("release")
            }
        }
    }
}
