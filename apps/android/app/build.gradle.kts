plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.kotlin.plugin.serialization")
    id("com.google.devtools.ksp")
}

if (file("google-services.json").exists()) {
    apply(plugin = "com.google.gms.google-services")
}

val appBuildNumber = (project.findProperty("APP_BUILD_NUMBER") as String?)?.toIntOrNull() ?: 1

android {
    namespace = "com.calwidget"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.calwidget"
        minSdk = 26
        targetSdk = 35
        versionCode = appBuildNumber
        versionName = "0.1.$appBuildNumber"

        buildConfigField("int", "APP_BUILD_NUMBER", "$appBuildNumber")
        buildConfigField("String", "UPDATE_MANIFEST_URL", "\"https://github.com/kimver2/cal-widget/releases/download/latest/version.json\"")
        buildConfigField("String", "SUPABASE_URL", "\"${project.findProperty("SUPABASE_URL") ?: ""}\"")
        buildConfigField("String", "SUPABASE_ANON_KEY", "\"${project.findProperty("SUPABASE_ANON_KEY") ?: ""}\"")
    }

    val signingKeystoreFile = file("calwidget-signing.jks")
    val signingKeystorePass = (project.findProperty("ANDROID_KEYSTORE_PASS") as String?)?.takeIf { it.isNotBlank() }
        ?: System.getenv("ANDROID_KEYSTORE_PASS")?.takeIf { it.isNotBlank() }
    val signingKeyAlias = (project.findProperty("ANDROID_KEYSTORE_ALIAS") as String?)?.takeIf { it.isNotBlank() }
        ?: System.getenv("ANDROID_KEYSTORE_ALIAS")?.takeIf { it.isNotBlank() }
        ?: "calwidget"

    signingConfigs {
        if (signingKeystoreFile.exists() && !signingKeystorePass.isNullOrBlank()) {
            getByName("debug") {
                storeFile = signingKeystoreFile
                storePassword = signingKeystorePass
                keyAlias = signingKeyAlias
                keyPassword = signingKeystorePass
            }
        }
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2025.02.00"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.activity:activity-compose:1.10.0")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")

    // Jetpack Glance (Home Screen Widget)
    implementation("androidx.glance:glance-appwidget:1.1.1")
    implementation("androidx.glance:glance-material3:1.1.1")

    // Room (Local Offline Cache)
    implementation("androidx.room:room-runtime:2.6.1")
    implementation("androidx.room:room-ktx:2.6.1")
    ksp("androidx.room:room-compiler:2.6.1")

    // WorkManager & FCM
    implementation("androidx.work:work-runtime-ktx:2.10.0")
    implementation(platform("com.google.firebase:firebase-bom:33.9.0"))
    implementation("com.google.firebase:firebase-messaging-ktx")

    // Supabase Kotlin SDK
    implementation(platform("io.github.jan-tennert.supabase:bom:3.1.1"))
    implementation("io.github.jan-tennert.supabase:auth-kt")
    implementation("io.github.jan-tennert.supabase:postgrest-kt")
    implementation("io.github.jan-tennert.supabase:realtime-kt")
    implementation("io.ktor:ktor-client-okhttp:3.1.0")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.8.0")
}
