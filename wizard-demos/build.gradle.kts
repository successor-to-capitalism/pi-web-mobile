import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "com.piwebmobile.wizarddemo"
    compileSdk = 37
    compileSdkMinor = 2

    defaultConfig {
        applicationId = "com.piwebmobile.wizarddemo"
        minSdk = 28
        targetSdk = 35
        versionCode = 1
        versionName = "1.0.0"

        ndk {
            abiFilters += "arm64-v8a"
        }
    }

    flavorDimensions += "demo"
    productFlavors {
        create("demo1") {
            dimension = "demo"
            applicationIdSuffix = ".demo1"
            versionNameSuffix = "-demo1-kernel-tty"
            buildConfigField("int", "DEMO_ID", "1")
        }
        create("demo2") {
            dimension = "demo"
            applicationIdSuffix = ".demo2"
            versionNameSuffix = "-demo2-blueprint-cad"
            buildConfigField("int", "DEMO_ID", "2")
        }
        create("demo3") {
            dimension = "demo"
            applicationIdSuffix = ".demo3"
            versionNameSuffix = "-demo3-hardware-synth"
            buildConfigField("int", "DEMO_ID", "3")
        }
        create("demo4") {
            dimension = "demo"
            applicationIdSuffix = ".demo4"
            versionNameSuffix = "-demo4-amber-hud"
            buildConfigField("int", "DEMO_ID", "4")
        }
        create("demo5") {
            dimension = "demo"
            applicationIdSuffix = ".demo5"
            versionNameSuffix = "-demo5-brutalist-circuit"
            buildConfigField("int", "DEMO_ID", "5")
        }
    }

    buildTypes {
        debug {
            isMinifyEnabled = false
        }
        release {
            isMinifyEnabled = false
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlin {
        compilerOptions {
            jvmTarget.set(JvmTarget.JVM_17)
        }
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.ui.graphics)
    implementation(libs.compose.material3)
    implementation(libs.kotlinx.coroutines.android)
}
