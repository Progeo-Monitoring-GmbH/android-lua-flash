// Teltonika RutOS routers (RUT241, RUT986, RUT901): label codes, the RutOS web API, firmware
// checks and configuration templates. Plain Kotlin for Android and iOS: the app supplies the
// Ktor HttpClient (bound to the router's network, the router's certificate pinned). See DRAFT.md.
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
        optIn.add("kotlinx.cinterop.ExperimentalForeignApi")
    }

    sourceSets {
        commonMain.dependencies {
            api(libs.kotlinx.coroutines.core)
            api(libs.kotlinx.serialization.json)
            api(libs.ktor.client.core)
            api(libs.okio)
            api(project(":lang"))
        }
        jvmMain.dependencies {
            // Android: the router client is OkHttp bound to the router's Wi-Fi or cable.
            api(libs.ktor.client.okhttp)
            api(libs.okhttp)
        }
        iosMain.dependencies {
            api(libs.ktor.client.darwin)
        }
        jvmTest.dependencies {
            implementation(libs.junit)
            implementation(libs.kotlin.test.junit)
            implementation(libs.kotlinx.coroutines.test)
            implementation(libs.okhttp.mockwebserver)
            implementation(libs.okhttp.tls)
        }
    }
}

tasks.named<Test>("jvmTest") {
    // The texts tests compare are the English ones (Lang), whatever the build machine's language.
    systemProperty("user.language", "en")
    systemProperty("user.country", "US")
    testLogging { events("failed"); exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL }
}
