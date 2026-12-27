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
    testImplementation(libs.junit)
}

tasks.test {
    // The hashes of Linux, see CryptHashTest.kt.
    for (name in listOf("GUPPY_PYTHON", "GUPPY_INTEROP")) inputs.property(name, providers.environmentVariable(name).orElse(""))
    // The fixtures are shared with the web installer.
    val fixtures = rootProject.layout.projectDirectory.dir("../shared/config-fixtures")
    inputs.dir(fixtures).withPropertyName("fixtures").withPathSensitivity(PathSensitivity.RELATIVE)
    systemProperty("guppy.fixtures", fixtures.asFile.absolutePath)
    val qr = rootProject.layout.projectDirectory.dir("../shared/qr-fixtures")
    inputs.dir(qr).withPropertyName("qrFixtures").withPathSensitivity(PathSensitivity.RELATIVE)
    systemProperty("guppy.qr.fixtures", qr.asFile.absolutePath)
    val looks = rootProject.layout.projectDirectory.dir("../shared/look-fixtures")
    inputs.dir(looks).withPropertyName("lookFixtures").withPathSensitivity(PathSensitivity.RELATIVE)
    systemProperty("guppy.look.fixtures", looks.asFile.absolutePath)
    val homes = rootProject.layout.projectDirectory.dir("../shared/home-fixtures")
    inputs.dir(homes).withPropertyName("homes").withPathSensitivity(PathSensitivity.RELATIVE)
    systemProperty("guppy.home.fixtures", homes.asFile.absolutePath)
}
