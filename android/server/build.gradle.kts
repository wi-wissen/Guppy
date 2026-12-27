import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlin.jvm)
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

kotlin {
    explicitApi()
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
        allWarningsAsErrors.set(true)
    }
}

dependencies {
    api(project(":config"))
    implementation(libs.okhttp)
    implementation(libs.kotlinx.serialization.json)
    testImplementation(libs.junit)
    // The certificate of the server has to work there, see TeacherCertificateTest.kt.
    testImplementation(project(":classroom"))
}

tasks.test {
    // The report of a failed run cannot be read from everywhere, the log can.
    testLogging.events("failed", "standardError")
    testLogging { exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL }
    // The real server of goldfish-os, see SchoolServerProcess.kt.
    for (name in listOf("GOLDFISH_OS", "GUPPY_PYTHON", "GUPPY_INTEROP")) {
        inputs.property(name, providers.environmentVariable(name).orElse(""))
    }
    inputs.dir("src/test/python").withPathSensitivity(PathSensitivity.RELATIVE)
    // One server at a time: the port is fixed.
    maxParallelForks = 1
}
