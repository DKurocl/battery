plugins { alias(libs.plugins.android.library) }

android {
    namespace = "ua.olex.battery.data"
    compileSdk { version = release(37) { minorApiLevel = 1 } }
    defaultConfig { minSdk = 35 }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies { implementation(project(":core:model")) }
