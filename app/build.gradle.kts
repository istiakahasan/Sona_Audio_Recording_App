plugins {
    id("com.android.application")
}

android {
    namespace = "com.sona.audiorecorder"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.sona.audiorecorder"
        minSdk = 26      // Notification channels are guaranteed; no legacy branches needed.
        targetSdk = 35   // Android 15: foreground service type rules apply.
        versionCode = 1
        versionName = "1.0"
    }

    buildTypes {
        release {
            isMinifyEnabled = false
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.15.0")        // ServiceCompat, NotificationCompat
    implementation("androidx.appcompat:appcompat:1.7.0")   // AppCompatActivity + theme
    implementation("androidx.activity:activity-ktx:1.9.3") // Activity Result API, enableEdgeToEdge
    implementation("com.google.android.material:material:1.12.0") // Material 3 theme + components
    implementation("androidx.recyclerview:recyclerview:1.3.2")    // Recordings list
}
