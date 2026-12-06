plugins {
    alias(libs.plugins.android.application)
}

// Release builds pass -PmoguriVersion=X.Y.Z (from the vX.Y.Z tag); local and CI builds use the default.
val moguriVersion = providers.gradleProperty("moguriVersion").getOrElse("0.1.0")
val versionParts = Regex("""^(\d+)\.(\d+)\.(\d+)$""").matchEntire(moguriVersion)?.destructured?.toList()?.map(String::toInt)
    ?: throw GradleException("moguriVersion must look like 1.2.3, got \"$moguriVersion\".")

// Signing comes from the environment so no key material ever lives in the repository. See docs/releasing.md.
val signingEnv = listOf(
    "MOGURI_ANDROID_KEYSTORE",
    "MOGURI_ANDROID_KEYSTORE_PASSWORD",
    "MOGURI_ANDROID_KEY_ALIAS",
    "MOGURI_ANDROID_KEY_PASSWORD",
).associateWith { providers.environmentVariable(it).orNull }
val hasReleaseSigning = signingEnv.values.all { !it.isNullOrBlank() }

android {
    namespace = "dev.moguri.android"
    compileSdk = 37

    defaultConfig {
        applicationId = "dev.moguri.android"
        minSdk = 30
        targetSdk = 37
        versionName = moguriVersion
        versionCode = versionParts[0] * 1_000_000 + versionParts[1] * 1_000 + versionParts[2]
    }

    signingConfigs {
        if (hasReleaseSigning) {
            create("release") {
                storeFile = file(signingEnv.getValue("MOGURI_ANDROID_KEYSTORE")!!)
                storePassword = signingEnv.getValue("MOGURI_ANDROID_KEYSTORE_PASSWORD")
                keyAlias = signingEnv.getValue("MOGURI_ANDROID_KEY_ALIAS")
                keyPassword = signingEnv.getValue("MOGURI_ANDROID_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            if (hasReleaseSigning) signingConfig = signingConfigs.getByName("release")
        }
    }

    buildFeatures {
        buildConfig = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    lint {
        warningsAsErrors = false
        abortOnError = true
    }
}

dependencies {
    implementation(libs.androidx.activity)
    testImplementation(libs.junit)
}
