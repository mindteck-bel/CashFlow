plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
    alias(libs.plugins.hilt.android)
}

fun resolveConfigValue(name: String): String =
    (providers.gradleProperty(name).orNull ?: providers.environmentVariable(name).orNull).orEmpty().trim()

val releaseKeystorePath = resolveConfigValue("CASHFLOW_KEYSTORE_PATH")
val releaseKeystorePassword = resolveConfigValue("CASHFLOW_KEYSTORE_PASSWORD")
val releaseKeyAlias = resolveConfigValue("CASHFLOW_KEY_ALIAS")
val releaseKeyPassword = resolveConfigValue("CASHFLOW_KEY_PASSWORD")
val expectedCertSha256 = resolveConfigValue("CASHFLOW_EXPECTED_CERT_SHA256")
    .replace("\"", "")
    .replace("\n", "")
    .replace("\r", "")
val versionPropsText = providers.fileContents(
    rootProject.layout.projectDirectory.file("version.properties"),
).asText.orNull.orEmpty()

fun resolveVersionProperty(key: String): String =
    versionPropsText
        .lineSequence()
        .map { it.trim() }
        .filter { it.isNotEmpty() && !it.startsWith("#") }
        .firstOrNull { it.startsWith("$key=") }
        ?.substringAfter('=')
        ?.trim()
        .orEmpty()

val defaultVersionCode = resolveVersionProperty("VERSION_CODE").toIntOrNull()
    ?: error("version.properties must define a valid integer VERSION_CODE")
val defaultVersionName = resolveVersionProperty("VERSION_NAME").ifEmpty {
    error("version.properties must define a non-empty VERSION_NAME")
}
val resolvedVersionCode = resolveConfigValue("CASHFLOW_VERSION_CODE").toIntOrNull() ?: defaultVersionCode
val resolvedVersionName = resolveConfigValue("CASHFLOW_VERSION_NAME").ifEmpty { defaultVersionName }
val hasReleaseSigningConfig = releaseKeystorePath.isNotEmpty() &&
    releaseKeystorePassword.isNotEmpty() &&
    releaseKeyAlias.isNotEmpty() &&
    releaseKeyPassword.isNotEmpty()

android {
    namespace = "com.cashflow.app"
    compileSdk = 37

    defaultConfig {
        applicationId = "app.naveen.cashflow"
        minSdk = 26
        targetSdk = 35
        versionCode = resolvedVersionCode
        versionName = resolvedVersionName

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        buildConfigField("String", "EXPECTED_SIGNING_CERT_SHA256", "\"$expectedCertSha256\"")
    }

    signingConfigs {
        create("release") {
            if (hasReleaseSigningConfig) {
                storeFile = file(releaseKeystorePath)
                storePassword = releaseKeystorePassword
                keyAlias = releaseKeyAlias
                keyPassword = releaseKeyPassword
            }
            enableV1Signing = false
            enableV2Signing = true
            enableV3Signing = true
        }
    }

    buildTypes {
        release {
            isDebuggable = false
            isMinifyEnabled = true
            isShrinkResources = true
            if (hasReleaseSigningConfig) {
                signingConfig = signingConfigs.getByName("release")
            }
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
        }
        debug {
            isMinifyEnabled = false
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    testOptions {
        unitTests.isIncludeAndroidResources = true
    }

    packaging {
        jniLibs {
            useLegacyPackaging = false
        }
        resources {
            excludes += setOf(
                "/META-INF/{AL2.0,LGPL2.1}",
                "META-INF/versions/9/OSGI-INF/MANIFEST.MF",
            )
        }
    }
}

dependencies {
    implementation(project(":core"))
    implementation(project(":core-design-system"))
    implementation(project(":core-ui"))
    implementation(project(":core-security"))
    implementation(project(":core-database"))

    implementation(project(":feature-authentication"))
    implementation(project(":feature-dashboard"))
    implementation(project(":feature-transactions"))
    implementation(project(":feature-sms"))
    implementation(project(":feature-clarification"))
    implementation(project(":feature-subscriptions"))
    implementation(project(":feature-accounts"))
    implementation(project(":feature-insights"))
    implementation(project(":feature-settings"))
    implementation(project(":feature-backup"))

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.fragment.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.process)
    implementation(libs.androidx.work.runtime.ktx)

    implementation(libs.hilt.android)
    ksp(libs.hilt.compiler)
    implementation(libs.androidx.hilt.navigation.compose)
    implementation(libs.androidx.hilt.work)
    ksp(libs.androidx.hilt.compiler)

    testImplementation(libs.junit4)
    testImplementation(libs.truth)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.test.core)
    testImplementation(libs.androidx.room.runtime)
    testImplementation(libs.androidx.room.ktx)
}

tasks.matching { it.name == "testDebugUnitTest" }.configureEach {
    dependsOn("processReleaseMainManifest")
}
