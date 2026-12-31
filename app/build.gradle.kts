import java.time.Duration
import org.gradle.api.tasks.testing.logging.TestExceptionFormat
import org.gradle.api.tasks.testing.logging.TestLogEvent
import org.gradle.api.tasks.testing.logging.TestLogging

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
    alias(libs.plugins.hilt)
    alias(libs.plugins.room)
    alias(libs.plugins.baselineprofile)
}

android {
    namespace = "io.github.handsomevictor.weather"
    compileSdk {
        version = release(37) { minorApiLevel = 2 }
    }
    buildToolsVersion = "37.0.0"

    defaultConfig {
        applicationId = "io.github.handsomevictor.weather"
        minSdk = 34
        targetSdk = 37
        versionCode = 5
        versionName = "0.1.4"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        // The pictures of the globe, see docs/globe-setup.md. A fork puts its own address here. It ends with a slash.
        buildConfigField("String", "GLOBE_BASE_URL", "\"https://handsomevictor.github.io/victor-android-weather-app/globe/\"")
        // Where the app looks for new versions of itself.
        buildConfigField("String", "UPDATE_REPOSITORY", "\"handsomevictor/victor-android-weather-app\"")
    }

    buildTypes {
        debug {
            applicationIdSuffix = ".debug"
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
        // As fast as a release, and it can be installed without the release key. For scripts/measure-scrolling.sh.
        create("benchmark") {
            initWith(getByName("release"))
            applicationIdSuffix = ".benchmark"
            signingConfig = signingConfigs.getByName("debug")
        }
    }

    // The profiles of the release, see scripts/make-profiles.sh. The plugin does not give them to this build type.
    sourceSets.named("benchmark") { baselineProfiles.directories += "src/release/generated/baselineProfiles" }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    androidResources {
        generateLocaleConfig = true
        // The texts of the libraries are in zh-rCN, those of the app in zh.
        localeFilters += listOf("en", "zh", "zh-rCN")
    }

    // The real bulletins, for the notifications of a real phone.
    sourceSets.named("androidTest") { assets.directories += "src/test/resources/fixtures/vigilance" }

    testOptions {
        unitTests {
            isIncludeAndroidResources = true
        }
    }

    // Checks that run on the computer and on a phone.
    sourceSets {
        for (name in listOf("test", "androidTest")) getByName(name).kotlin.directories += "src/sharedTest/java"
    }

    lint {
        warningsAsErrors = false
        abortOnError = true
    }
}

kotlin {
    jvmToolchain(21)
    compilerOptions {
        optIn.add("kotlinx.coroutines.ExperimentalCoroutinesApi")
    }
}

room3 {
    schemaDirectory("$projectDir/schemas")
}

// Hilt 2.61 ships a metadata reader that stops at Kotlin 2.4. Remove this once Hilt supports 2.5.
configurations.configureEach {
    resolutionStrategy.force(libs.kotlin.metadata)
}

dependencies {
    implementation(platform(libs.compose.bom))
    implementation(libs.androidx.core)
    implementation(libs.androidx.activity.compose)
    implementation(libs.compose.ui)
    implementation(libs.compose.foundation)
    implementation(libs.compose.material3)
    implementation(libs.compose.ui.tooling.preview)
    debugImplementation(libs.compose.ui.tooling)
    // Hands the Baseline Profile to Android. An APK from GitHub gets no other help with that.
    implementation(libs.profileinstaller)
    baselineProfile(project(":baselineprofile"))
    implementation(libs.lifecycle.runtime.compose)
    implementation(libs.lifecycle.viewmodel.compose)
    implementation(libs.lifecycle.viewmodel.navigation3)
    implementation(libs.navigation3.runtime)
    implementation(libs.navigation3.ui)

    implementation(libs.hilt.android)
    ksp(libs.hilt.compiler)
    implementation(libs.androidx.hilt.work)
    implementation(libs.androidx.hilt.lifecycle.viewmodel.compose)
    ksp(libs.androidx.hilt.compiler)

    implementation(libs.room.runtime)
    implementation(libs.sqlite.framework)
    ksp(libs.room.compiler)
    implementation(libs.datastore.preferences)
    implementation(libs.work.runtime)

    implementation(libs.okhttp)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.kotlinx.coroutines.android)

    testImplementation(platform(libs.junit.bom))
    testImplementation(libs.junit.jupiter)
    testImplementation(libs.junit4)
    testRuntimeOnly(libs.junit.vintage)
    testImplementation(libs.junit.launcher)
    testImplementation(libs.kotest.property)
    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.test.core)
    testImplementation(libs.androidx.test.ext.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.okhttp.mockwebserver)
    testImplementation(libs.work.testing)
    testImplementation(libs.room.testing)
    testImplementation(platform(libs.compose.bom))
    testImplementation(libs.compose.ui.test.junit4)
    debugImplementation(libs.compose.ui.test.manifest)

    androidTestImplementation(platform(libs.compose.bom))
    androidTestImplementation(libs.compose.ui.test.junit4)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.core)
    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.apksig)
}

tasks.withType<Test>().configureEach {
    useJUnitPlatform()
    // scripts/test-quick.sh uses few iterations, scripts/test-extensive.sh many.
    val iterations = providers.environmentVariable("VAW_PROPERTY_ITERATIONS").getOrElse("50")
    systemProperty("kotest.proptest.default.iteration.count", iterations)
    // Some tests read these files directly. Without this line Gradle would reuse old results.
    inputs.dir("src/main/res").withPathSensitivity(PathSensitivity.RELATIVE)
    // "localhost" has a second address, ::1, and OkHttp asks that one first. A test server listens on 127.0.0.1 only. When another
    // program of the computer had the same port on ::1, it got the request and never answered: the test waited for 10 seconds.
    systemProperty("java.net.preferIPv4Stack", "true")
    // Robolectric tests start several Android environments.
    maxHeapSize = "2g"
    maxParallelForks = 2
    // The whole exception of a failed test, also in the log of CI and with --quiet.
    testLogging {
        fun TestLogging.showFailures() {
            events(TestLogEvent.FAILED)
            exceptionFormat = TestExceptionFormat.FULL
        }
        showFailures()
        quiet { showFailures() }
        error { showFailures() }
    }
    // The class TimeLimit in the tests ends a single test. This is for a process that does not even answer to that.
    timeout = Duration.ofMinutes(35)
}

// For the test that compares the about page with the libraries of the release build.
apply(from = rootProject.file("gradle/release-libraries.gradle.kts"))

// The test runner of the Android plugin ignores ANDROID_ADB_SERVER_PORT. It asked the default adb
// server, ran no test and still reported success. scripts/test-instrumented.sh does it right.
tasks.configureEach {
    if (name.startsWith("connected")) {
        doFirst { throw GradleException("Use scripts/test-instrumented.sh") }
    }
    // These would choose a device by themselves.
    if (name.startsWith("install") || name.startsWith("uninstall")) {
        doFirst { throw GradleException("Use: adb -s <serial> install -r app/build/outputs/apk/debug/app-debug.apk") }
    }
}

// The few tests that run before every commit, whatever has changed. See docs/09-testing.md.
androidComponents {
    onVariants(selector().withName("debug")) {
        afterEvaluate {
            val all = tasks.named<Test>("testDebugUnitTest")
            tasks.register<Test>("coreTest") {
                description = "Runs the tests tagged \"core\"."
                group = "verification"
                testClassesDirs = all.get().testClassesDirs
                classpath = all.get().classpath
                useJUnitPlatform { includeTags("core") }
            }
        }
    }
}
