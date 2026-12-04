// The app's two languages (German, English) for every module and both platforms. See Lang.kt.
plugins {
    alias(libs.plugins.kotlin.multiplatform)
}

kotlin {
    // The JVM flavour serves Android (and the JVM tests); iOS gets klibs.
    jvm()
    iosArm64()
    iosSimulatorArm64()

    sourceSets {
        jvmTest.dependencies {
            implementation(libs.junit)
            implementation(libs.kotlin.test.junit)
        }
    }
}

tasks.named<Test>("jvmTest") {
    testLogging { events("failed"); exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL }
}
