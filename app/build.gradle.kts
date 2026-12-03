import groovy.json.JsonOutput
import groovy.json.JsonSlurper
import java.util.Base64

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
}

android {
    namespace = "com.progeo.luaflasher"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.progeo.luaflasher"
        minSdk = 29
        targetSdk = 36
        // Compared with min_app_version of the channel files; raise it by one for every Play upload.
        versionCode = 2
        versionName = "0.2.0"

        // ProGeo backend for the login (API.md: not hard-coded in the code).
        buildConfigField("String", "BACKEND_URL", "\"https://api.progeo.com/\"")
    }

    // Play upload key. The keystore and its password stay outside the repo, in ~/.gradle/gradle.properties
    // (luaflasher.upload.*) or the matching LUAFLASHER_UPLOAD_* environment variables (CI). Without them
    // release builds are unsigned and Play rejects them.
    fun uploadProperty(name: String) = providers.gradleProperty("luaflasher.upload.$name")
        .orElse(providers.environmentVariable("LUAFLASHER_UPLOAD_" + name.replace(Regex("([A-Z])"), "_$1").uppercase()))
        .orNull
    val uploadStoreFile = uploadProperty("storeFile")

    signingConfigs {
        if (uploadStoreFile != null) {
            create("release") {
                storeFile = file(uploadStoreFile)
                storePassword = uploadProperty("storePassword")
                keyAlias = uploadProperty("keyAlias") ?: "upload"
                // PKCS12 keystores have a single password for store and key.
                keyPassword = uploadProperty("keyPassword") ?: storePassword
            }
        }
    }

    buildTypes {
        release {
            // R8 removes unused code (most of material-icons-extended) and resources. The mapping
            // file goes into the bundle, so Play Console shows readable crash stack traces.
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.findByName("release")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    // The app speaks German and English (Lang.kt, res/xml/locales_config.xml); progeo-core also ships the other
    // languages of manuSensor, which would mix in on such phones.
    androidResources {
        localeFilters += listOf("en", "de")
    }

    // The texts tests compare are the English ones (Lang), whatever the build machine's language.
    testOptions {
        unitTests.all {
            it.systemProperty("user.language", "en")
            it.systemProperty("user.country", "US")
        }
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    packaging {
        resources { excludes += "/META-INF/{AL2.0,LGPL2.1}" }
    }
}

/**
 * Copies keys/firmware-signing.pub.json into the app (PLAN.md section 3) and
 * fails the build if it is missing or malformed. Debug builds may add test keys
 * with -PextraFirmwareKeys=<file>; release builds never do.
 */
abstract class FirmwareKeysTask : DefaultTask() {
    @get:InputFile
    abstract val keysFile: RegularFileProperty

    @get:Optional
    @get:InputFile
    abstract val extraKeysFile: RegularFileProperty

    @get:OutputDirectory
    abstract val outputDir: DirectoryProperty

    @TaskAction
    fun copy() {
        val keys = readKeys(keysFile.get().asFile) + (extraKeysFile.orNull?.asFile?.let(::readKeys) ?: emptyList())
        val ids = keys.map { it["id"] }
        require(ids.size == ids.toSet().size) { "Duplicate key IDs in firmware keys: $ids" }
        val out = outputDir.get().asFile
        out.deleteRecursively()
        out.mkdirs()
        out.resolve("firmware-signing.pub.json")
            .writeText(JsonOutput.prettyPrint(JsonOutput.toJson(mapOf("keys" to keys))))
    }

    private fun readKeys(file: File): List<Map<String, String>> {
        @Suppress("UNCHECKED_CAST")
        val root = JsonSlurper().parse(file) as? Map<String, Any?> ?: error("$file: not a JSON object")
        @Suppress("UNCHECKED_CAST")
        val keys = root["keys"] as? List<Map<String, Any?>> ?: error("$file: no \"keys\" array")
        require(keys.isNotEmpty()) { "$file: no keys" }
        return keys.map { key ->
            val id = key["id"] as? String ?: error("$file: key without id")
            val b64 = key["ed25519"] as? String ?: error("$file: key $id without ed25519")
            require(id.isNotBlank() && ':' !in id) { "$file: invalid key id '$id'" }
            require(Base64.getDecoder().decode(b64).size == 32) { "$file: key $id is not a raw 32-byte Ed25519 key" }
            mapOf("id" to id, "ed25519" to b64)
        }
    }
}

androidComponents {
    onVariants { variant ->
        val taskName = "copy${variant.name.replaceFirstChar { it.uppercase() }}FirmwareKeys"
        val keysTask = tasks.register<FirmwareKeysTask>(taskName) {
            keysFile.set(
                rootProject.layout.projectDirectory.file(
                    providers.gradleProperty("firmwareKeys").orElse("keys/firmware-signing.pub.json")
                )
            )
            if (variant.buildType == "debug") {
                providers.gradleProperty("extraFirmwareKeys").orNull?.let { extraKeysFile.set(file(it)) }
            }
        }
        variant.sources.assets?.addGeneratedSourceDirectory(keysTask, FirmwareKeysTask::outputDir)
    }
}

// :core compiles against the JVM Tink; on Android the tink-android flavour of the same API is used.
configurations.configureEach {
    resolutionStrategy.dependencySubstitution {
        substitute(module("com.google.crypto.tink:tink"))
            .using(module("com.google.crypto.tink:tink-android:${libs.versions.tink.get()}"))
    }
}

dependencies {
    implementation(project(":lang"))
    implementation(project(":core"))
    implementation(libs.progeo.core)
    implementation(project(":teltonika"))

    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.service)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.androidx.work.runtime.ktx)
    implementation(libs.androidx.datastore.preferences)
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.ui.tooling.preview)
    implementation(libs.compose.material3)
    implementation(libs.compose.material.icons)
    implementation(libs.usb.serial)
    implementation(libs.okhttp)
    debugImplementation(libs.compose.ui.tooling)

    testImplementation(libs.junit)
    testImplementation(libs.kotlin.test)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.okhttp.mockwebserver)
    testImplementation(libs.tink)
}
