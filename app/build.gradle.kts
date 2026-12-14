plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
}

android {
    namespace = "com.quranalkamil.app"
    compileSdk = 35
    defaultConfig {
        applicationId = "com.quranalkamil.app"
        minSdk = 26
        targetSdk = 35
        versionCode = 14
        versionName = "8.4"
    }
    signingConfigs {
        create("release") {
            val ksPath = System.getenv("QURAN_RELEASE_KEYSTORE")
                ?: "${System.getProperty("user.home")}/.android/release-keys/quran/quran-release.p12"
            if (file(ksPath).exists()) {
                storeFile = file(ksPath)
                storePassword = System.getenv("QURAN_RELEASE_STORE_PASSWORD") ?: ""
                keyAlias = System.getenv("QURAN_RELEASE_KEY_ALIAS") ?: "quran-release"
                keyPassword = System.getenv("QURAN_RELEASE_STORE_PASSWORD") ?: ""
            }
        }
    }
    buildTypes {
        release {
            signingConfig = signingConfigs.getByName("release")
            isMinifyEnabled = false
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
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
    implementation(libs.core.ktx)
    implementation(libs.appcompat)
    implementation(libs.material)
    implementation(libs.viewpager2)
    implementation(libs.recyclerview)
}
