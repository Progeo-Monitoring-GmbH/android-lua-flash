import org.jetbrains.kotlin.gradle.dsl.JvmTarget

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
        optIn.add("kotlinx.coroutines.ExperimentalCoroutinesApi")
    }
}

dependencies {
    api(libs.kotlinx.coroutines.core)
    api(libs.kotlinx.serialization.json)
    api(project(":lang"))
    implementation(libs.tink)

    testImplementation(libs.junit)
    testImplementation(libs.kotlin.test)
    testImplementation(libs.kotlinx.coroutines.test)
}

tasks.test {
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
