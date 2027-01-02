import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
}

android {
    namespace = "com.piwebmobile"
    // compileSdk 37.2 is required by geckoview-arm64-v8a:162 (minCompileMinorSdk=2)
    // and Compose UI 1.13.1 (minCompileMinorSdk=1);
    // minSdk 28 and targetSdk 35 strictly follow the v2.0 blueprint constraints.
    compileSdk = 37
    compileSdkMinor = 2

    defaultConfig {
        applicationId = "com.piwebmobile"
        minSdk = 28
        targetSdk = 35
        versionCode = 1
        versionName = "0.1.0"

        ndk {
            abiFilters += "arm64-v8a"
        }

        val manifestUrlProp = providers.gradleProperty("PI_MOBILE_MANIFEST_URL")
            .orElse("https://github.com/successor-to-capitalism/pi-web-mobile/releases/download/rootfs-latest/manifest.json")
        buildConfigField("String", "PI_WEB_HOST", "\"127.0.0.1\"")
        buildConfigField("int", "PI_WEB_PORT", "30141")
        buildConfigField(
            "String",
            "DEFAULT_ROOTFS_MANIFEST_URL",
            "\"${manifestUrlProp.get()}\""
        )
    }

    signingConfigs {
        create("release") {
            val keystorePath = providers.environmentVariable("ANDROID_KEYSTORE_PATH").orNull
            if (!keystorePath.isNullOrBlank()) {
                storeFile = file(keystorePath)
                storePassword = providers.environmentVariable("ANDROID_KEYSTORE_PASSWORD").orNull
                keyAlias = providers.environmentVariable("ANDROID_KEY_ALIAS").orNull
                keyPassword = providers.environmentVariable("ANDROID_KEY_PASSWORD").orNull
            }
        }
    }

    buildTypes {
        debug {
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-debug"
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            val keystorePath = providers.environmentVariable("ANDROID_KEYSTORE_PATH").orNull
            if (!keystorePath.isNullOrBlank()) {
                signingConfig = signingConfigs.getByName("release")
            }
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
        jniLibs {
            // Mandatory for pdn-engine (libpdn.so, libproot-loader.so, libptyjni.so)
            // to be extracted into nativeLibraryDir with execute permission.
            useLegacyPackaging = true
        }
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.datastore.preferences)
    implementation(libs.androidx.documentfile)

    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.ui.graphics)
    implementation(libs.compose.ui.tooling.preview)
    implementation(libs.compose.material3)
    implementation(libs.compose.icons.core)
    implementation(libs.compose.icons.extended)
    debugImplementation(libs.compose.ui.tooling)

    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.okhttp)
    implementation(libs.commons.compress)
    implementation(libs.tukaani.xz)

    // Prebuilt engines (zero local compilation, pure PRoot, no chroot)
    implementation(libs.pdn.engine)
    implementation(libs.geckoview.arm64) {
        // Exclude proprietary Google Play Services FIDO/WebAuthn (unused on local 127.0.0.1:30141,
        // keeps APK 100% free/open-source and GPLv3-clean).
        exclude(group = "com.google.android.gms", module = "play-services-fido")
    }
    implementation(libs.termux.terminal.view)
    implementation(libs.termux.terminal.emulator)
}
