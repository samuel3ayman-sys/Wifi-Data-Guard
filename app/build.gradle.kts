plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

// change the version here only: it is used for the app, the About page and the APK file name
val appVersionName = "1.5.0"
val appVersionCode = 9

base.archivesName.set("WifiDataGuard-$appVersionName")

android {
    namespace = "com.samuel.wifidataguard"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.samuel.wifidataguard"
        minSdk = 26
        versionCode = appVersionCode
        versionName = appVersionName
    }

    // Two builds of the same app (same name, same key, they replace each other):
    //  modern  = built for Android 16 (API 36)
    //  classic = built for Android 9 (API 28): Android lets such apps switch Wi-Fi off by themselves
    flavorDimensions += "target"
    productFlavors {
        create("modern") {
            dimension = "target"
            targetSdk = 36
        }
        create("classic") {
            dimension = "target"
            targetSdk = 28
        }
    }

    // Release signing key comes from environment variables (GitHub Secrets in the workflow).
    // On GitHub the build FAILS if the key is missing, so a throwaway key can never be used by mistake.
    // On your own PC, without the variables, it is signed with the default debug key.
    val keystorePath: String? = System.getenv("KEYSTORE_PATH")
    val onCi = System.getenv("GITHUB_ACTIONS") == "true"
    signingConfigs {
        if (keystorePath != null && file(keystorePath).exists()) {
            create("release") {
                storeFile = file(keystorePath)
                storePassword = System.getenv("KEYSTORE_PASSWORD")
                    ?: throw GradleException("KEYSTORE_PASSWORD is missing")
                keyAlias = System.getenv("KEY_ALIAS")
                    ?: throw GradleException("KEY_ALIAS is missing")
                keyPassword = System.getenv("KEY_PASSWORD")
                    ?: throw GradleException("KEY_PASSWORD is missing")
            }
        } else if (onCi) {
            throw GradleException(
                "Release signing key not found. Add the four GitHub secrets: " +
                    "KEYSTORE_BASE64, KEYSTORE_PASSWORD, KEY_ALIAS, KEY_PASSWORD."
            )
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.findByName("release") ?: signingConfigs.getByName("debug")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
    lint {
        checkReleaseBuilds = false
        abortOnError = false
    }
    buildFeatures {
        compose = true
    }
    composeOptions {
        kotlinCompilerExtensionVersion = "1.5.14"
    }
    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2024.06.00"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-core")
    implementation("androidx.activity:activity-compose:1.9.0")
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.2")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.8.1")
    implementation("com.google.android.gms:play-services-ads:23.2.0")
}
