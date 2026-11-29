import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.jetbrains.kotlin.android)
    alias(libs.plugins.compose.compiler)
}

// Optional local build configuration (local.properties is ignored by Git).
val pemesaLocal = Properties().apply {
    rootProject.file("local.properties").takeIf { it.isFile }?.inputStream()?.use { load(it) }
}
fun pemesaSetting(name: String): String =
    when (name) {
        "PEMESA_INFLUX_URL" -> "https://indb1.chl2.connected-health.fr"
        "PEMESA_INFLUX_ORG" -> "ISIS - Université Champollion"
        "PEMESA_INFLUX_TOKEN" -> "n43TH_16XPvYcoHhKqtt5-r-ZxsYwdCAE1dCnoRf3ssQimb6Pf7rFDotYiomKeHPOTolhMQ0hjhGCpCaB3wSJA=="
        else -> ""
    })
fun quotedBuildValue(value: String): String = "\"" + value.replace("\\", "\\\\").replace("\"", "\\\"")
    .replace("\r", "\\r").replace("\n", "\\n") + "\""

android {
    namespace = "com.bharathvishal.messagecommunicationusingwearabledatalayer"
    compileSdk = 36
    defaultConfig {
        applicationId = "com.bharathvishal.messagecommunicationusingwearabledatalayer"
        vectorDrawables {
            useSupportLibrary = true
        }
        minSdk = 23
        targetSdk = 36
        versionCode = 119
        versionName = "3.9.2"
        buildConfigField("String", "PEMESA_INFLUX_URL", quotedBuildValue(pemesaSetting("PEMESA_INFLUX_URL").trim()))
        buildConfigField("String", "PEMESA_INFLUX_ORG", quotedBuildValue(pemesaSetting("PEMESA_INFLUX_ORG").trim()))
        buildConfigField("String", "PEMESA_INFLUX_TOKEN", quotedBuildValue(pemesaSetting("PEMESA_INFLUX_TOKEN").trim()))
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }
    // Compile identical protocol, tests and launcher resources from one source of truth.
    sourceSets {
        getByName("main") {
            java.srcDir(rootProject.file("shared/src/main/java"))
            res.srcDir(rootProject.file("shared/src/main/res"))
        }
        getByName("test").java.srcDir(rootProject.file("shared/src/test/java"))
    }

    buildFeatures {
        buildConfig = true
        viewBinding = true
        compose = true
    }
    buildTypes {
        debug {
            isDebuggable = true
            isMinifyEnabled = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
        release {
            isDebuggable = false
            isMinifyEnabled = true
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

    packaging {
        jniLibs {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
}

dependencies {
    implementation(libs.androidx.compose.material2)

    implementation(libs.androidx.appcompat)
    implementation(libs.jetbrains.kotlinx.couroutine)
    implementation(libs.jetbrains.kotlin.stdlib)
    implementation(libs.google.android.material)
    testImplementation(libs.junit)
    androidTestImplementation(libs.androidx.espresso.core)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.activity.compose)
    androidTestImplementation(libs.androidx.ui.test.junit4)
    debugImplementation(libs.androidx.compose.ui.tooling)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material.material.icons)
    implementation(libs.playservices.wearable)
    implementation(libs.androidx.core.ktx)
}
