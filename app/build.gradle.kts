plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "com.airgestures.app"
    compileSdk {
        version = release(37) { minorApiLevel = 2 }
    }

    defaultConfig {
        applicationId = "com.airgestures.app"
        minSdk = 28
        targetSdk = 36
        versionCode = 3
        versionName = "1.2"
    }
    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            // Signed with your local debug key so it installs directly. Swap in a real key to publish.
            signingConfig = signingConfigs.getByName("debug")
        }
    }
    // One APK per processor type. Phones use arm64-v8a, very old ones armeabi-v7a, emulators x86_64.
    splits {
        abi {
            isEnable = true
            reset()
            include("arm64-v8a", "armeabi-v7a", "x86_64")
        }
    }
    buildFeatures { compose = true }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    // MediaPipe memory-maps the model, which only works if it is stored uncompressed.
    androidResources { noCompress += "task" }
}

configurations.configureEach {
    // Pulled in by MediaPipe for features this app does not use. It would add start-at-boot,
    // wake-lock and data-sync permissions.
    exclude(group = "androidx.work")
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2026.12.00"))
    implementation("androidx.compose.material3:material3")
    implementation("androidx.activity:activity-compose:1.13.1")
    implementation("androidx.core:core-ktx:1.20.0")
    implementation("androidx.lifecycle:lifecycle-service:2.11.1")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.11.1")
    implementation("androidx.camera:camera-core:1.7.0")
    implementation("androidx.camera:camera-camera2:1.7.0")
    implementation("androidx.camera:camera-lifecycle:1.7.0")
    implementation("com.google.mediapipe:tasks-vision:1.5.0")

    testImplementation("junit:junit:4.13.2")
}
