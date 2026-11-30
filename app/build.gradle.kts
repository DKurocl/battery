plugins {
    alias(libs.plugins.android.app)
    alias(libs.plugins.compose)
}
android {
    namespace = "ua.olex.battery"
    compileSdk { version = release(37) { minorApiLevel = 1 } }
    defaultConfig {
        applicationId = "ua.olex.battery"
        minSdk = 35
        targetSdk = 37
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
    implementation(project(":core:data"))
    implementation(project(":core:model"))
    implementation(platform(libs.compose.bom))
    implementation(libs.material3)
    implementation("androidx.activity:activity-compose:1.13.0")
    testImplementation("org.robolectric:robolectric:4.17")
    testImplementation("androidx.compose.ui:ui-test-junit4")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
    testImplementation("junit:junit:4.13.2")
}
