// Uses the app on an emulator and records which code it needs. See scripts/make-profiles.sh.
plugins {
    alias(libs.plugins.android.test)
    alias(libs.plugins.baselineprofile)
}

android {
    namespace = "io.github.handsomevictor.weather.profiles"
    compileSdk {
        version = release(37) { minorApiLevel = 2 }
    }
    buildToolsVersion = "37.0.0"
    targetProjectPath = ":app"

    defaultConfig {
        minSdk = 33
        targetSdk = 37
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }
}

kotlin {
    jvmToolchain(21)
}

dependencies {
    implementation(libs.benchmark.macro.junit4)
    implementation(libs.androidx.test.ext.junit)
    implementation(libs.androidx.test.uiautomator)
}

// They would ask the default adb server, see app/build.gradle.kts.
tasks.configureEach {
    if (listOf("connected", "install", "uninstall").any(name::startsWith)) {
        doFirst { throw GradleException("Use scripts/make-profiles.sh") }
    }
}
