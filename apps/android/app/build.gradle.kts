plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("com.google.devtools.ksp")
}

android {
    namespace = "al.car.music"
    compileSdk = 35
    defaultConfig {
        applicationId = "al.car.music"
        minSdk = 26
        targetSdk = 35
        versionCode = 20
        versionName = "0.16.0"
    }
    bundle { language { enableSplit = false } }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    signingConfigs {
        // Always the same key: with another one the APK cannot be installed over older versions.
        getByName("debug") {
            storeFile = file(System.getProperty("user.home") + "/.android/debug.keystore")
        }
        if (System.getenv("CAR_MUSIC_KEYSTORE") != null)
            create("release") {
                storeFile = file(System.getenv("CAR_MUSIC_KEYSTORE"))
                storePassword = System.getenv("CAR_MUSIC_STORE_PASSWORD")
                keyAlias = System.getenv("CAR_MUSIC_KEY_ALIAS")
                keyPassword = System.getenv("CAR_MUSIC_KEY_PASSWORD")
            }
    }
    buildTypes {
        debug { buildConfigField("boolean", "ALLOW_HTTP", "true") }
        release {
            buildConfigField("boolean", "ALLOW_HTTP", "false")
            isMinifyEnabled = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
            if (signingConfigs.findByName("release") != null)
                signingConfig = signingConfigs.getByName("release")
        }
        // Personal head-unit build: fast like release, but keeps the existing signature (installs
        // over older versions without losing music) and may use HTTP on the local hotspot.
        create("car") {
            initWith(getByName("release"))
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("debug")
            buildConfigField("boolean", "ALLOW_HTTP", "true")
        }
    }
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2025.04.01"))
    implementation("androidx.activity:activity-compose:1.10.1")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.9.0")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.9.0")
    implementation("androidx.room:room-runtime:2.7.1")
    implementation("androidx.room:room-ktx:2.7.1")
    ksp("androidx.room:room-compiler:2.7.1")
    implementation("androidx.work:work-runtime-ktx:2.10.1")
    implementation("androidx.media3:media3-exoplayer:1.6.1")
    implementation("androidx.media3:media3-session:1.6.1")
    implementation("com.squareup.retrofit2:retrofit:2.11.0")
    implementation("com.squareup.retrofit2:converter-gson:2.11.0")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")
    implementation("com.google.zxing:core:3.5.3")
    testImplementation("junit:junit:4.13.2")
    testImplementation("com.squareup.okhttp3:mockwebserver:4.12.0")
}

ksp { arg("room.schemaLocation", "$projectDir/schemas") }
