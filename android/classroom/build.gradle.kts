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
    api(libs.kotlinx.coroutines.core)
    implementation(libs.sshd.core)
    implementation(libs.bouncycastle.provider)
    implementation(libs.slf4j.api)

    testImplementation(libs.junit)
    testRuntimeOnly(libs.slf4j.simple)
}
