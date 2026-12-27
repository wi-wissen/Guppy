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
    // Only for its ServerFinder; the rest of the school server is none of this module's business.
    api(project(":server"))
    api(libs.kotlinx.coroutines.core)
    implementation(libs.sshd.core)
    implementation(libs.bouncycastle.provider)
    implementation(libs.slf4j.api)

    testImplementation(libs.junit)
    testRuntimeOnly(libs.slf4j.simple)
}

tasks.test {
    // The original in goldfish-os, see Goldfish.kt. Its state is no input Gradle could know.
    for (name in listOf("GOLDFISH_OS", "GUPPY_PYTHON", "GUPPY_INTEROP", "GUPPY_GOLDFISH_KEY", "GUPPY_LOAD")) {
        inputs.property(name, providers.environmentVariable(name).orElse(""))
    }
    outputs.upToDateWhen { false }
    // As on Android: no home, and MINA leaves out what Android does not have.
    systemProperty("org.apache.sshd.androidMode", "android")
    systemProperty("user.home", "")
    maxParallelForks = 4
    // The load test holds the pictures of 32 tablets in one process.
    maxHeapSize = if (providers.environmentVariable("GUPPY_LOAD").orNull == "1") "3g" else "512m"
}
