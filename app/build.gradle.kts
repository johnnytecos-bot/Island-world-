plugins {
    id("com.android.application")
}

kotlin {
    jvmToolchain(21)
}

android {
    namespace = "com.islandworld"
    compileSdk = 37

    defaultConfig {
        applicationId = "com.islandworld"
        minSdk = 24
        targetSdk = 37
        versionCode = 1
        versionName = "1.0.0-stage1"

        ndk {
            abiFilters += listOf("arm64-v8a", "armeabi-v7a", "x86_64")
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
        debug {
            applicationIdSuffix = ".debug"
            isDebuggable = true
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }

    buildFeatures {
        viewBinding = false
    }

    androidResources {
        noCompress += listOf("filamat", "ktx", "mat", "glsl")
    }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
}

dependencies {
    val filamentVersion = "1.81.2"

    implementation("com.google.android.filament:filament-android:$filamentVersion")
    implementation("com.google.android.filament:filament-utils-android:$filamentVersion")
    implementation("com.google.android.filament:filamat-android:$filamentVersion")

    implementation("org.jetbrains.kotlin:kotlin-stdlib:2.4.10")
    implementation("androidx.core:core-ktx:1.19.0")
    implementation("androidx.annotation:annotation:1.10.0")
}
