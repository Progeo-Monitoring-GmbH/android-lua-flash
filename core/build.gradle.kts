// Flashing protocols (ESP8266 ROM loader, NodeMCU, MicroPython), bundles and their signatures,
// device configs. Plain Kotlin for Android and iOS: the serial line is an interface (SerialPort).
plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.kotlin.serialization)
}

kotlin {
    // The JVM flavour serves Android (and the JVM tests); iOS gets klibs.
    jvm()
    iosArm64()
    iosSimulatorArm64()

    compilerOptions {
        optIn.add("kotlinx.coroutines.ExperimentalCoroutinesApi")
        optIn.add("kotlin.io.encoding.ExperimentalEncodingApi")
        optIn.add("kotlinx.cinterop.ExperimentalForeignApi")
    }

    sourceSets {
        commonMain.dependencies {
            api(libs.kotlinx.coroutines.core)
            api(libs.kotlinx.serialization.json)
            api(libs.okio)
            api(project(":lang"))
        }
        jvmMain.dependencies {
            // Ed25519 signatures; Android swaps in tink-android (app/build.gradle.kts).
            implementation(libs.tink)
        }
        jvmTest.dependencies {
            implementation(libs.junit)
            implementation(libs.kotlin.test.junit)
            implementation(libs.kotlinx.coroutines.test)
        }
    }
}

tasks.named<Test>("jvmTest") {
    // The real public keys, so tests can check the published channel signature.
    systemProperty("firmwareKeys", rootProject.file("keys/firmware-signing.pub.json").absolutePath)
    // Optional: a downloaded bundle zip (+ .sig next to it) for an end-to-end check.
    providers.gradleProperty("bundleZip").orNull?.let { systemProperty("bundleZip", it) }
    providers.gradleProperty("luaInterpreter").orNull?.let { systemProperty("luaInterpreter", it) }
    // The texts tests compare are the English ones (Lang), whatever the build machine's language.
    systemProperty("user.language", "en")
    systemProperty("user.country", "US")
    testLogging { events("failed"); exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL }
}
