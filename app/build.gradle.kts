plugins {
    id("com.android.application")
}

android {
    namespace = "com.orbit.menu"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.orbit.menu"
        minSdk = 26
        targetSdk = 34
        versionCode = 7
        versionName = "1.3.0"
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
    }

    packaging {
        resources {
            merges += "META-INF/xposed/*"
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    // Java / ART method hooking inside this process.
    implementation("top.canyie.pine:core:0.3.0")
    // Bypass Android hidden-API restrictions.
    implementation("org.lsposed.hiddenapibypass:hiddenapibypass:6.1")
    // Modern Android inline hook library (native .so for arm64-v8a / armeabi-v7a).
    implementation("com.bytedance.android:shadowhook:1.1.1")
    // Modern Xposed API (compileOnly: provided by LSPosed at runtime when the
    // module entry class is loaded inside a scoped app process).
    compileOnly("io.github.libxposed:api:102.0.0")
}
