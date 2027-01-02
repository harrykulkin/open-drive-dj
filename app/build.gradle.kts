plugins {
    id("com.android.application")
}

android {
    namespace = "dev.opendrivedj"
    compileSdk = 35

    defaultConfig {
        applicationId = "dev.opendrivedj"
        minSdk = 26
        targetSdk = 35
        versionCode = (System.getenv("APP_VERSION_CODE") ?: "1").toInt()
        versionName = System.getenv("APP_VERSION_NAME") ?: "0.1.0"
    }

    flavorDimensions += "mode"
    productFlavors {
        create("core") {
            dimension = "mode"
            isDefault = true
            buildConfigField("boolean", "HAS_BROWSER_UNMUTE_ASSIST", "false")
        }
        create("assist") {
            dimension = "mode"
            applicationIdSuffix = ".assist"
            versionNameSuffix = "-assist"
            buildConfigField("boolean", "HAS_BROWSER_UNMUTE_ASSIST", "true")
        }
    }

    buildFeatures {
        buildConfig = true
    }

    val keystorePath = System.getenv("KEYSTORE_PATH")?.takeIf { it.isNotBlank() }
    val keystorePassword = System.getenv("KEYSTORE_PASSWORD")?.takeIf { it.isNotBlank() }
    val keyAlias = System.getenv("KEY_ALIAS")?.takeIf { it.isNotBlank() }
    val keyPassword = System.getenv("KEY_PASSWORD")?.takeIf { it.isNotBlank() }
    val hasReleaseSigning =
        keystorePath != null &&
            keystorePassword != null &&
            keyAlias != null &&
            keyPassword != null

    if (keystorePath != null && !file(keystorePath).exists()) {
        throw GradleException("KEYSTORE_PATH does not exist: $keystorePath")
    }

    signingConfigs {
        if (hasReleaseSigning) {
            create("release") {
                storeFile = file(keystorePath!!)
                storePassword = keystorePassword
                this.keyAlias = keyAlias
                this.keyPassword = keyPassword
            }
        }
    }

    buildTypes {
        getByName("debug") {
            isMinifyEnabled = false
        }
        getByName("release") {
            isMinifyEnabled = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            if (hasReleaseSigning) {
                signingConfig = signingConfigs.getByName("release")
            }
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    lint {
        abortOnError = false
    }
}

dependencies {
    // Zero external runtime dependencies — pure Android SDK + Java 17.
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
}
