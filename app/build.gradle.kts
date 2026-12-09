plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.google.gms.google.services)
}

val internalTestStorePassword = providers.environmentVariable("BARO_UPLOAD_STORE_PASSWORD").orNull
val internalTestKeyPassword = providers.environmentVariable("BARO_UPLOAD_KEY_PASSWORD").orNull
val requestsInternalTestReleaseBundle = gradle.startParameter.taskNames.any {
    it.endsWith("bundleInternalTestRelease", ignoreCase = true)
}

if (requestsInternalTestReleaseBundle &&
    (internalTestStorePassword.isNullOrBlank() || internalTestKeyPassword.isNullOrBlank())
) {
    throw GradleException(
        "Set BARO_UPLOAD_STORE_PASSWORD and BARO_UPLOAD_KEY_PASSWORD in the build process environment to sign internalTestRelease."
    )
}

android {
    namespace = "com.example.baro"
    compileSdk {
        version = release(37)
    }

    defaultConfig {
        applicationId = "app.baro"
        minSdk = 24
        targetSdk = 37
        versionCode = 213
        versionName = "1.2.13"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    signingConfigs {
        create("internalTestUpload") {
            storeFile = file("baro-upload-key.jks")
            storePassword = internalTestStorePassword
            keyAlias = "key0baro-upload"
            keyPassword = internalTestKeyPassword
        }
    }

    flavorDimensions += "adEnvironment"
    productFlavors {
        create("internalTest") {
            dimension = "adEnvironment"
            buildConfigField("boolean", "USE_TEST_ADS", "true")
        }
        create("production") {
            dimension = "adEnvironment"
            buildConfigField("boolean", "USE_TEST_ADS", "false")
        }
    }


    buildTypes {
        debug {
            buildConfigField("boolean", "USE_TEST_ADS", "true")
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
}

androidComponents {
    onVariants(
        selector()
            .withFlavor("adEnvironment" to "internalTest")
            .withBuildType("release")
    ) { variant ->
        @Suppress("UnstableApiUsage")
        variant.signingConfig.from(android.signingConfigs.getByName("internalTestUpload"))
    }
}

dependencies {
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.firebase.analytics)
    implementation(libs.play.app.update.ktx)
    testImplementation(libs.junit)
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(libs.androidx.junit)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
    debugImplementation(libs.androidx.compose.ui.tooling)
    implementation(libs.play.services.ads)
    implementation(libs.androidx.appcompat)
}