plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.shacktar.eraempires"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.shacktar.eraempires"
        minSdk = 24
        targetSdk = 35
        versionCode = 6
        versionName = "1.5.0"

        val competitiveApiBaseUrl = (project.findProperty("competitiveApiBaseUrl") as? String ?: "")
            .replace("\\", "\\\\")
            .replace("\"", "\\\"")
        buildConfigField("String", "COMPETITIVE_API_BASE_URL", "\"$competitiveApiBaseUrl\"")
    }

    buildFeatures {
        buildConfig = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }

    buildTypes {
        getByName("release") {
            isMinifyEnabled = false
            // Produces an installable APK from CI; store publication still needs the owner's signing key.
            signingConfig = signingConfigs.getByName("debug")
        }
    }
}

dependencies {
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
}
