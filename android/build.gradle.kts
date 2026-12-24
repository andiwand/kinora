import com.diffplug.gradle.spotless.SpotlessExtension

// AGP compiles Kotlin itself, with the newest version it finds here. core/ uses the same one.
buildscript { dependencies { classpath(libs.kotlin.gradle) } }

plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.android.library) apply false
    alias(libs.plugins.ksp) apply false
    alias(libs.plugins.kotlin.compose) apply false
    alias(libs.plugins.spotless) apply false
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
