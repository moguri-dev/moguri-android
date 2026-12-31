plugins {
    alias(libs.plugins.android.application)
}

// The version lives in gradle.properties; a merge to main that changes it is tagged and released (docs/releasing.md).
val moguriVersion = providers.gradleProperty("moguriVersion").get()
val versionParts = Regex("""^(\d+)\.(\d+)\.(\d+)$""").matchEntire(moguriVersion)?.destructured?.toList()?.map(String::toInt)
    ?: throw GradleException("moguriVersion must look like 1.2.3, got \"$moguriVersion\".")

// The release key comes from the environment in CI, otherwise from ~/.signing, where scripts/create-signing-key.sh puts it.
// No key material ever lives in the repository. See docs/releasing.md.
val signingFolder = providers.environmentVariable("SIGNING_DIR")
    .orElse(providers.environmentVariable("HOME").map { "$it/.signing" })
    .map { File(it, "moguri-android") }.orNull
val localKeystore = signingFolder?.resolve("moguri-release.jks")?.takeIf { it.exists() }
val localPassword = localKeystore?.resolveSibling("password")?.takeIf { it.exists() }?.readText()?.trim()
if (localKeystore != null && localPassword == null) {
    logger.warn("$localKeystore has no password file next to it, so release builds stay unsigned.")
}
val localSigning = if (localKeystore == null || localPassword == null) emptyMap() else mapOf(
    "MOGURI_ANDROID_KEYSTORE" to localKeystore.path,
    "MOGURI_ANDROID_KEYSTORE_PASSWORD" to localPassword,
    "MOGURI_ANDROID_KEY_ALIAS" to "moguri",
    "MOGURI_ANDROID_KEY_PASSWORD" to localPassword,
)
val signingEnv = listOf(
    "MOGURI_ANDROID_KEYSTORE",
    "MOGURI_ANDROID_KEYSTORE_PASSWORD",
    "MOGURI_ANDROID_KEY_ALIAS",
    "MOGURI_ANDROID_KEY_PASSWORD",
).associateWith { providers.environmentVariable(it).orNull }
val signing = if (signingEnv.values.all { it == null }) localSigning else signingEnv
val hasReleaseSigning = signing.isNotEmpty() && signing.values.all { !it.isNullOrBlank() }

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
                storeFile = file(signing.getValue("MOGURI_ANDROID_KEYSTORE")!!)
                storePassword = signing.getValue("MOGURI_ANDROID_KEYSTORE_PASSWORD")
                keyAlias = signing.getValue("MOGURI_ANDROID_KEY_ALIAS")
                keyPassword = signing.getValue("MOGURI_ANDROID_KEY_PASSWORD")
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
    implementation(libs.androidx.camera.camera2)
    implementation(libs.androidx.camera.lifecycle)
    implementation(libs.androidx.camera.view)
    implementation(libs.okhttp)
    implementation(libs.zxing.core)
    testImplementation(libs.junit)
    // Android's own org.json is a stub on the JVM; unit tests need a real one.
    testImplementation(libs.json)
}
