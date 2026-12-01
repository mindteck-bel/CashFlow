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
val resolvedVersionCode = resolveConfigValue("CASHFLOW_VERSION_CODE").toIntOrNull() ?: 100
val resolvedVersionName = resolveConfigValue("CASHFLOW_VERSION_NAME").ifEmpty { "1.0.0" }
val hasReleaseSigningConfig = releaseKeystorePath.isNotEmpty() &&
    releaseKeystorePassword.isNotEmpty() &&
    releaseKeyAlias.isNotEmpty() &&
    releaseKeyPassword.isNotEmpty()

android {
    namespace = "com.cashflow.app"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.cashflow.app"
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
