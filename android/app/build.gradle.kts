plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.roborazzi)
}

val signingNames = listOf("GUPPY_KEYSTORE", "GUPPY_KEYSTORE_PASSWORD", "GUPPY_KEY_ALIAS", "GUPPY_KEY_PASSWORD")
val signingValues = signingNames.associateWith { providers.environmentVariable(it).orNull?.takeIf(String::isNotEmpty) }
val signingMissing = signingValues.filterValues { it == null }.keys
if (signingMissing.isNotEmpty() && signingMissing.size < signingNames.size) {
    throw GradleException("The release signature is incomplete, missing: ${signingMissing.joinToString()}")
}

android {
    namespace = "io.github.wi_wissen.goldfish"
    compileSdk {
        version = release(37) { minorApiLevel = 1 }
    }

    defaultConfig {
        applicationId = "io.github.wi_wissen.goldfish"
        minSdk = 30
        targetSdk = 36
        versionCode = providers.gradleProperty("guppyVersionCode").get().toInt()
        versionName = providers.gradleProperty("guppyVersionName").get()


        // <base>/stable.json and <base>/testing.json name the newest APK of each channel.
        val updateBase = providers.gradleProperty("guppyUpdateBase").get()
        buildConfigField("String", "UPDATE_BASE", "\"$updateBase\"")
    }

    androidResources {
        localeFilters += listOf("en", "de")
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    signingConfigs {
        if (signingMissing.isEmpty()) {
            create("release") {
                storeFile = file(signingValues.getValue("GUPPY_KEYSTORE")!!)
                storePassword = signingValues.getValue("GUPPY_KEYSTORE_PASSWORD")
                keyAlias = signingValues.getValue("GUPPY_KEY_ALIAS")
                keyPassword = signingValues.getValue("GUPPY_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            // Without the environment variables the result is app-release-unsigned.apk, which no
            // device installs. A debug signature would be a trap: it can never be updated.
            signingConfig = signingConfigs.findByName("release")
        }
        // For android/e2e/run.sh: shrunk like the release, with the receiver of the debug build.
        create("e2e") {
            initWith(getByName("release"))
            signingConfig = signingConfigs.getByName("debug")
        }
    }

    sourceSets {
        getByName("main") { assets.directories += "../../shared/support" }
        getByName("e2e") {
            kotlin.directories += "src/debug/java"
            res.directories += "src/debug/res"
            manifest.srcFile("src/debug/AndroidManifest.xml")
        }
    }

    packaging {
        resources {
            // The same names in several libraries. Nobody reads them on a tablet; licences: see README.
            excludes += setOf("META-INF/DEPENDENCIES", "META-INF/INDEX.LIST", "META-INF/*.kotlin_module", "META-INF/versions/9/OSGI-INF/**")
            pickFirsts += setOf("META-INF/LICENSE*", "META-INF/NOTICE*")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    lint {
        abortOnError = true
        warningsAsErrors = false
        checkDependencies = true
    }

    testOptions {
        unitTests {
            isIncludeAndroidResources = true
            all {
                it.maxHeapSize = "2g"
                // The log of CI says what a failed test was waiting for, not only the line.
                it.testLogging.exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
                it.systemProperty("robolectric.graphicsMode", "NATIVE")
                it.systemProperty("robolectric.pixelCopyRenderMode", "hardware")
            }
        }
    }
}

roborazzi {
    outputDir = layout.buildDirectory.dir("outputs/screenshots")
}

dependencies {
    implementation(project(":classroom"))
    // Its messages go to the log of Android through java.util.logging.
    runtimeOnly(libs.slf4j.jdk14)
    implementation(project(":config"))
    implementation(project(":drives"))
    implementation(project(":server"))
    implementation(libs.okhttp)
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.material3)
    implementation(libs.compose.material.icons.core)
    implementation(libs.material.color.utilities)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.kotlinx.coroutines.android)

    testImplementation(platform(libs.compose.bom))
    testImplementation(libs.junit)
    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.test.core)
    testImplementation(libs.androidx.test.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.compose.ui.test.junit4)
    testImplementation(libs.roborazzi)
    testImplementation(libs.roborazzi.compose)
    debugImplementation(libs.compose.ui.test.manifest)
}
