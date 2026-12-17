plugins {
    alias(libs.plugins.android.app)
    alias(libs.plugins.compose)
    alias(libs.plugins.baselineprofile)
}
android {
    namespace = "ua.olex.battery"
    // Android 18 Beta 1 exposes MemoryBudgetManager through the stable 37.2 SDK.
    compileSdk { version = release(37) { minorApiLevel = 2 } }
    defaultConfig {
        applicationId = "ua.olex.battery"
        minSdk = 35
        targetSdk = 37
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        ndk { abiFilters += "arm64-v8a" }
        val code = (System.getenv("GITHUB_RUN_NUMBER") ?: "1").toLong()
        require(code in 1..2100000000)
        versionCode = code.toInt()
        versionName = code.toString()
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    testOptions { unitTests.isIncludeAndroidResources = true }
    buildFeatures { compose = true }
    // The UI is English: library strings in the other 80-odd languages only filled resources.arsc, which ships uncompressed.
    androidResources { localeFilters += "en" }
    packaging {
        // Compress DEX in the standalone download. Keep native libraries directly mapped and aligned.
        dex.useLegacyPackaging = true
        // Licence texts, Kotlin's reflection tables and library version stamps: nothing in the app reads them at run time.
        resources.excludes += listOf("META-INF/androidx/**/LICENSE.txt", "META-INF/*.version", "kotlin/**/*.kotlin_builtins", "kotlin/*.kotlin_builtins")
    }
    buildTypes {
        release {
            isShrinkResources = true
            isMinifyEnabled = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
        }
    }
    lint {
        warningsAsErrors = true
        // Use the owner's pinned versions and arm64-only device configuration.
        disable += setOf("GradleDependency", "AndroidGradlePluginVersion", "NewerVersionAvailable", "ChromeOsAbiSupport")
    }
}
dependencies {
    implementation(project(":family"))
    implementation(project(":core:data"))
    implementation(project(":core:model"))
    implementation(platform(libs.compose.bom))
    implementation(libs.material3)
    implementation(libs.activity.compose)
    implementation(libs.profileinstaller)
    baselineProfile(project(":benchmark"))
    implementation(libs.lifecycle.viewmodel.compose)
    implementation(libs.lifecycle.runtime.compose)
    implementation(libs.work.runtime)
    implementation(libs.room.runtime)
    implementation("com.google.mlkit:genai-prompt:1.0.0")
    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.test.runner)
    androidTestImplementation(platform(libs.compose.bom))
    androidTestImplementation(libs.compose.ui.test.junit4)
    androidTestImplementation(libs.compose.ui.test.accessibility)
    implementation(libs.core.ktx)
    testImplementation(libs.robolectric)
    testImplementation(libs.compose.ui.test.junit4)
    debugImplementation(libs.compose.ui.test.manifest)
    testImplementation(libs.junit)
}

baselineProfile {
    automaticGenerationDuringBuild = false
    saveInSrc = true
    filter { include("ua.olex.battery.**") }
}
