import org.jetbrains.kotlin.gradle.dsl.JvmTarget

// Teltonika RutOS routers (RUT241, RUT986, RUT901): label codes, the RutOS web API, firmware
// checks and configuration templates. Plain Kotlin, no Android: the app supplies the
// OkHttpClient (bound to the router's network). See DRAFT.md.
plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.serialization)
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}

dependencies {
    api(libs.kotlinx.coroutines.core)
    api(libs.kotlinx.serialization.json)
    api(libs.okhttp)
    api(project(":lang"))

    testImplementation(libs.junit)
    testImplementation(libs.kotlin.test)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.okhttp.mockwebserver)
    testImplementation(libs.okhttp.tls)
}

tasks.test {
    // The texts tests compare are the English ones (Lang), whatever the build machine's language.
    systemProperty("user.language", "en")
    systemProperty("user.country", "US")
    testLogging { events("failed"); exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL }
}
