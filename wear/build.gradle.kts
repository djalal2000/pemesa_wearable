plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.jetbrains.kotlin.android)
}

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
        viewBinding = true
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
    implementation("com.squareup.retrofit2:retrofit:2.9.0")

    implementation ("com.squareup.okhttp3:logging-interceptor:4.9.3")
    implementation(libs.androidx.appcompat)
    implementation(libs.jetbrains.kotlinx.couroutine)
    implementation(libs.jetbrains.kotlin.stdlib)
    testImplementation(libs.junit)
    androidTestImplementation(libs.androidx.espresso.core)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.playservices.wearable)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.wear)
    compileOnly(libs.google.android.wearable)
    implementation(libs.google.android.support.wearable)
}
