plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.example.whereami"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.example.whereami"
        minSdk = 30 // Wear OS 3.0+ (Xiaomi Watch 2 ใช้ Wear OS 3.5/4)
        targetSdk = 34
        buildConfigField("String", "LONGDO_API_KEY", "\"${System.getenv("LONGDO_API_KEY") ?: ""}\"")
        versionCode = 8
        versionName = "1.7"

        // สร้าง Universal APK รองรับทั้ง 32-bit (Watch 2) และ 64-bit (Android Mobile)
        ndk {
            abiFilters += listOf("armeabi-v7a", "arm64-v8a")
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            // ใช้ debug signing เพื่อให้ sideload ติดตั้งได้ทันทีโดยไม่ต้องสร้าง keystore ใหม่
            signingConfig = signingConfigs.getByName("debug")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    composeOptions {
        kotlinCompilerExtensionVersion = "1.5.8"
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.12.0")
    implementation("androidx.activity:activity-compose:1.8.2")
    
    // Wear OS Compose
    implementation("androidx.wear.compose:compose-material:1.3.0")
    implementation("androidx.wear.compose:compose-foundation:1.3.0")
    
    // Google Play Services Location
    implementation("com.google.android.gms:play-services-location:21.1.0")

    // Wear OS Complication (สำหรับวางปุ่มลัดบนหน้าปัดนาฬิกา)
    implementation("androidx.wear.watchface:watchface-complications-data-source-ktx:1.2.1")
}
