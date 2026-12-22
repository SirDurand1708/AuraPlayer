plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
    alias(libs.plugins.hilt)
    alias(libs.plugins.detekt)
}

import java.util.Properties
import java.io.FileInputStream

val localProperties = Properties()
val localPropertiesFile = rootProject.file("local.properties")
if (localPropertiesFile.exists()) {
    FileInputStream(localPropertiesFile).use { localProperties.load(it) }
}

android {
    namespace = "com.amurayada.music"
    compileSdk {
        version = release(37) {
            minorApiLevel = 1
        }
    }

    defaultConfig {
        applicationId = "com.omnivault.media"
        minSdk = 24
        targetSdk = 36
        versionCode = 502
        versionName = "3.0.2"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        val rawYtInnerTubeKey = System.getenv("YT_INNERTUBE_KEY").takeIf { !it.isNullOrBlank() }
            ?: localProperties.getProperty("YT_INNERTUBE_KEY").takeIf { !it.isNullOrBlank() }
            ?: ""
        val rawYtMusicWebKey = System.getenv("YT_MUSIC_WEB_KEY").takeIf { !it.isNullOrBlank() }
            ?: localProperties.getProperty("YT_MUSIC_WEB_KEY").takeIf { !it.isNullOrBlank() }
            ?: rawYtInnerTubeKey
        val ytInnerTubeKey = rawYtInnerTubeKey.replace("\\", "\\\\").replace("\"", "\\\"")
        val ytMusicWebKey = rawYtMusicWebKey.replace("\\", "\\\\").replace("\"", "\\\"")
        buildConfigField("String", "YT_INNERTUBE_KEY", "\"$ytInnerTubeKey\"")
        buildConfigField("String", "YT_MUSIC_WEB_KEY", "\"$ytMusicWebKey\"")
    }

    flavorDimensions += "distribution"
    productFlavors {
        create("github") {
            dimension = "distribution"
            isDefault = true
            buildConfigField("boolean", "ENABLE_SELF_UPDATER", "true")
        }
        create("playStore") {
            dimension = "distribution"
            buildConfigField("boolean", "ENABLE_SELF_UPDATER", "false")
        }
    }

    splits {
        abi {
            isEnable = !gradle.startParameter.taskNames.any { it.contains("bundle", ignoreCase = true) }
            reset()
            include("armeabi-v7a", "arm64-v8a", "x86", "x86_64")
            isUniversalApk = true
        }
    }

    packaging {
        jniLibs {
            useLegacyPackaging = true
        }
    }

    val officialKeystore = rootProject.file("omnivault-release.keystore")
    val releaseStoreFile = localProperties.getProperty("RELEASE_STORE_FILE")
    val envStorePassword = System.getenv("RELEASE_STORE_PASSWORD") ?: localProperties.getProperty("RELEASE_STORE_PASSWORD")
    val envKeyAlias = System.getenv("RELEASE_KEY_ALIAS") ?: localProperties.getProperty("RELEASE_KEY_ALIAS")
    val envKeyPassword = System.getenv("RELEASE_KEY_PASSWORD") ?: localProperties.getProperty("RELEASE_KEY_PASSWORD")
    signingConfigs {
        if (officialKeystore.exists() && !envStorePassword.isNullOrEmpty() && !envKeyAlias.isNullOrEmpty() && !envKeyPassword.isNullOrEmpty()) {
            create("release") {
                storeFile = officialKeystore
                storePassword = envStorePassword
                keyAlias = envKeyAlias
                keyPassword = envKeyPassword
            }
        } else if (!releaseStoreFile.isNullOrEmpty() && rootProject.file(releaseStoreFile).exists()) {
            create("release") {
                storeFile = rootProject.file(releaseStoreFile)
                storePassword = localProperties.getProperty("RELEASE_STORE_PASSWORD") ?: ""
                keyAlias = localProperties.getProperty("RELEASE_KEY_ALIAS") ?: ""
                keyPassword = localProperties.getProperty("RELEASE_KEY_PASSWORD") ?: ""
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            val releaseConfig = signingConfigs.findByName("release")
            if (releaseConfig != null) {
                signingConfig = releaseConfig
            }
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
        debug {
            isMinifyEnabled = false
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
        isCoreLibraryDesugaringEnabled = true
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
        freeCompilerArgs.addAll(
            "-opt-in=kotlin.RequiresOptIn",
            "-jvm-default=no-compatibility"
        )
    }
}

detekt {
    buildUponDefaultConfig = true
    allRules = false
    config.setFrom(files("$rootDir/config/detekt/detekt.yml"))
    ignoreFailures = true
    parallel = true
}

dependencies {
    // Pure Kotlin Domain Module
    implementation(project(":domain"))

    // Hilt Dependency Injection
    implementation(libs.hilt.android)
    ksp(libs.hilt.compiler)

    // Core Android
    coreLibraryDesugaring("com.android.tools:desugar_jdk_libs_nio:2.1.5")
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.activity.compose)
    
    // Compose
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation("androidx.compose.foundation:foundation")
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.extended)
    
    // Glance for Widgets
    implementation("androidx.glance:glance-appwidget:1.2.0")
    
    // Navigation
    implementation("androidx.navigation:navigation-compose:2.10.2")
    
    // ViewModel
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    
    // Media3 ExoPlayer
    implementation("androidx.media3:media3-exoplayer:1.11.2")
    implementation("androidx.media3:media3-session:1.11.2")
    implementation("androidx.media3:media3-ui:1.11.2")
    
    // Coil 3 for image loading
    implementation("io.coil-kt.coil3:coil-compose:3.7.0")
    implementation("io.coil-kt.coil3:coil-network-okhttp:3.7.0")
    
    // Palette API for color extraction
    implementation("androidx.palette:palette-ktx:1.0.0")
    
    // Accompanist for permissions
    implementation("com.google.accompanist:accompanist-permissions:0.33.2-alpha")
    
    // Security for encrypted storage
    implementation("androidx.security:security-crypto:1.1.0")
    
    // DataStore for preferences
    implementation("androidx.datastore:datastore-preferences:1.3.0")
    
    // JAudioTagger for audio metadata editing
    implementation("net.jthink:jaudiotagger:3.0.1")

    // SimpMusic Architecture & Elite Downloader Stack (yt-dlp + FFmpeg + Aria2c)
    implementation(libs.newpipe.extractor)
    implementation(libs.youtubedl.android)
    implementation(libs.youtubedl.ffmpeg)
    implementation(libs.youtubedl.aria2c)
    
    // JSON & Image/Video decoders
    implementation("com.google.code.gson:gson:2.15.0")
    implementation("io.coil-kt.coil3:coil-video:3.7.0")
    
    // WorkManager for background downloads
    implementation("androidx.work:work-runtime-ktx:2.12.0")
    
    // Room for local database
    implementation("androidx.room:room-runtime:2.8.5")
    implementation("androidx.room:room-ktx:2.8.5")
    ksp("androidx.room:room-compiler:2.8.5")
    
    // Testing
    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    implementation(libs.kotlinx.coroutines.android)
    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    debugImplementation(libs.androidx.compose.ui.tooling)
    androidTestImplementation(libs.androidx.compose.ui.test.manifest)
    
    // OkHttp for HTTP/2 and standard networking
    implementation("com.squareup.okhttp3:okhttp:5.5.1")
    

}