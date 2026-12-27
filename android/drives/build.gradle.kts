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
    implementation(libs.smbj)
    testImplementation(libs.junit)
    testImplementation(libs.okhttp.mockwebserver)
}

tasks.test {
    // The report of a failed run cannot be read from everywhere, the log can.
    testLogging { exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL }
    // The servers of drives/test-servers.sh. Without them only the tests that need none run.
    val servers = providers.environmentVariable("GUPPY_DRIVE_SERVERS").orElse("")
    inputs.property("servers", servers)
    systemProperty("guppy.drive.servers", servers.get())
}
