plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "com.aicleaner"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.aicleaner"
        minSdk = 26
        targetSdk = 35
        versionCode = 1
        versionName = "1.0.0"

        // Alamat server proxy AI; ganti lewat gradle.properties atau -Pberesin.serverUrl=...
        val serverUrl = (project.findProperty("beresin.serverUrl") as String?) ?: "http://10.0.2.2:3000"
        buildConfigField("String", "SERVER_BASE_URL", "\"$serverUrl\"")

        // Client ID OAuth tipe Web untuk login Google (sama dengan GOOGLE_CLIENT_ID di server).
        // Kosong = tombol login Google mati. Isi lewat gradle.properties atau -Pberesin.googleClientId=...
        val googleClientId = (project.findProperty("beresin.googleClientId") as String?) ?: ""
        buildConfigField("String", "GOOGLE_CLIENT_ID", "\"$googleClientId\"")

        ndk {
            abiFilters += listOf("arm64-v8a", "armeabi-v7a")
        }

        externalNativeBuild {
            cmake {
                // Only C code, no C++ STL needed
            }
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
        // Sama seperti release (R8, tidak debuggable) tapi pakai kunci debug dan config jaringan debug,
        // supaya bisa dipasang langsung ke HP buat ukur performa. Bukan untuk dirilis.
        create("benchmark") {
            initWith(getByName("release"))
            signingConfig = signingConfigs.getByName("debug")
            matchingFallbacks += "release"
        }
    }

    sourceSets {
        getByName("benchmark").res.srcDir("src/debug/res")
    }

    externalNativeBuild {
        cmake {
            path = file("src/main/jni/CMakeLists.txt")
            // "+" = minimal 3.22.1, supaya CMake bawaan Termux (lebih baru) ikut diterima
            version = "3.22.1+"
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

    testOptions {
        unitTests.isReturnDefaultValues = true
    }
}

dependencies {
    // Core
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
    implementation("androidx.activity:activity-compose:1.9.3")
    // Play Services (lewat Billing) menarik Fragment lama; Activity Result API butuh >= 1.3.0
    implementation("androidx.fragment:fragment:1.8.5")

    // Compose
    implementation(platform("androidx.compose:compose-bom:2024.12.01"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.compose.foundation:foundation")
    // Blur latar untuk tema Dark Glass
    implementation("dev.chrisbanes.haze:haze:1.3.1")

    // Network (untuk AI API calls)
    implementation("com.squareup.okhttp3:okhttp:4.12.0")

    // Google Play Billing (Premium subscription)
    implementation("com.android.billingclient:billing:9.0.0")

    // Login Google (Credential Manager)
    implementation("androidx.credentials:credentials:1.3.0")
    implementation("androidx.credentials:credentials-play-services-auth:1.3.0")
    implementation("com.google.android.libraries.identity.googleid:googleid:1.1.1")

    // Pemeriksaan terjadwal untuk pengingat Dora
    implementation("androidx.work:work-runtime-ktx:2.9.1")

    // Coroutines
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")

    // Debug
    debugImplementation("androidx.compose.ui:ui-tooling")

    // Testing
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.mockito:mockito-core:5.14.2")
    testImplementation("org.mockito.kotlin:mockito-kotlin:5.4.0")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.9.0")
    testImplementation("androidx.arch.core:core-testing:2.2.0")
    testImplementation("org.json:json:20240303")
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
    androidTestImplementation("androidx.test.espresso:espresso-core:3.6.1")
}
