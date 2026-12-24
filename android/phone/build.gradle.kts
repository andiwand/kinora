import groovy.json.JsonOutput
import groovy.json.JsonSlurper

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.about.libraries)
}

android {
    namespace = "at.stefl.kinora"
    compileSdk { version = release(37) { minorApiLevel = 2 } }

    defaultConfig {
        applicationId = "at.stefl.kinora"
        minSdk = 34
        targetSdk = 37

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

// Makes one list of the libraries in both apps, with their licences, for the page of the phone app.
abstract class Licences : DefaultTask() {
    @get:InputFiles
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val lists: ConfigurableFileCollection

    /** Licences of what is no library. */
    @get:InputFiles
    @get:PathSensitive(PathSensitivity.NAME_ONLY)
    abstract val texts: ConfigurableFileCollection

    @get:OutputDirectory abstract val folder: DirectoryProperty

    @TaskAction
    fun merge() {
        val all = lists.files.map { JsonSlurper().parse(it) as Map<*, *> }
        val licences = sortedMapOf<String, Map<String, Any?>>()
        for (list in all) for ((id, one) in list["licenses"] as Map<*, *>) {
            one as Map<*, *>
            licences[id as String] =
                mapOf("name" to one["name"], "url" to one["url"], "text" to one["content"])
        }
        val libraries =
            all.flatMap { it["libraries"] as List<*> }
                .map { it as Map<*, *> }
                .distinctBy { it["uniqueId"] }
                .sortedBy { it["uniqueId"] as String }
        for (library in libraries) check((library["licenses"] as List<*>).isNotEmpty()) {
            "${library["uniqueId"]} has no licence"
        }
        val result =
            mapOf(
                "libraries" to
                    libraries.map { library ->
                        val by =
                            (library["developers"] as List<*>).mapNotNull {
                                (it as Map<*, *>)["name"]
                            }
                        mapOf(
                            "id" to library["uniqueId"],
                            "by" to by.distinct().joinToString(", "),
                            "licences" to library["licenses"],
                        )
                    },
                "licences" to licences,
            )
        for (text in texts) text.copyTo(folder.file(text.name).get().asFile, overwrite = true)
        folder.file("licences.json").get().asFile.writeText(JsonOutput.toJson(result))
    }
}

val licences =
    tasks.register<Licences>("licences") {
        dependsOn(":phone:exportLibraryDefinitionsRelease", ":wear:exportLibraryDefinitionsRelease")
        for (app in listOf("phone", "wear")) lists.from(
            "../$app/build/generated/aboutLibraries/aboutlibraries.json"
        )
        texts.from("../../assets/font/OFL.txt")
    }

androidComponents {
    onVariants { it.sources.assets?.addGeneratedSourceDirectory(licences, Licences::folder) }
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
