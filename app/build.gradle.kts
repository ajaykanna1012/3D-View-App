plugins {
    alias(libs.plugins.android.application)
}

android {
    namespace = "com.app.glance"
    compileSdk {
        version = release(37)
    }

    defaultConfig {
        applicationId = "com.app.glance"
        minSdk = 24
        targetSdk = 37
        versionCode = 1
        versionName = "1.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    buildTypes {
        release {
            optimization {
                enable = true
                packageScope = setOf("androidx.**", "kotlin.**", "kotlinx.**")
            }
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
}

dependencies {
    implementation(libs.androidx.activity.ktx)
    implementation(libs.androidx.appcompat)
    implementation(libs.androidx.constraintlayout)
    implementation(libs.androidx.core.ktx)
    implementation(libs.material)
    testImplementation(libs.junit)
    // Google Filament 3D Engine
    implementation("com.google.android.filament:filament-android:1.82.0")

// GLB / glTF Model Loader
    implementation("com.google.android.filament:gltfio-android:1.82.0")

// Filament Android Utilities
    implementation("com.google.android.filament:filament-utils-android:1.82.0")
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(libs.androidx.junit)
}