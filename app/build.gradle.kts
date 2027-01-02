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
val requestsProductionReleaseBundle = gradle.startParameter.taskNames.any {
    it.endsWith("bundleProductionRelease", ignoreCase = true)
}

if ((requestsInternalTestReleaseBundle || requestsProductionReleaseBundle) &&
    (internalTestStorePassword.isNullOrBlank() || internalTestKeyPassword.isNullOrBlank())
) {
    throw GradleException(
        "Set BARO_UPLOAD_STORE_PASSWORD and BARO_UPLOAD_KEY_PASSWORD in the build process environment to sign release bundles (internalTestRelease / productionRelease)."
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
        versionCode = 225
        versionName = "1.2.25"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    signingConfigs {
        // 디버그 빌드는 저장소에 커밋한 고정 키(app/debug.keystore)로 서명한다.
        // 빌드 머신마다 키가 새로 생겨 APK 서명이 바뀌는 일을 막기 위한 것으로,
        // Play 업로드용 서명(internalTestRelease)과는 무관하다.
        getByName("debug") {
            storeFile = file("debug.keystore")
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
        create("internalTestUpload") {
            storeFile = file("baro-upload-key.jks")
            storePassword = internalTestStorePassword
            keyAlias = "key0baro-upload"
            keyPassword = internalTestKeyPassword
        }    }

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
            signingConfig = signingConfigs.getByName("debug")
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
    testOptions {
        // 단위 테스트에서 ContextWrapper 테스트 더미를 만들 수 있도록 Android 스텁이 기본값을 돌려주게 한다.
        unitTests.isReturnDefaultValues = true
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
    // 실제 광고(production) 릴리스 AAB 도 같은 Play 업로드 키로 서명한다.
    onVariants(
        selector()
            .withFlavor("adEnvironment" to "production")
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
    implementation(libs.play.review.ktx)
    testImplementation(libs.junit)
    // JVM 단위 테스트에서는 android.jar의 org.json이 스텁이므로 실제 구현을 쓴다(백업/복원 테스트용).
    testImplementation(libs.org.json)
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(libs.androidx.junit)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
    debugImplementation(libs.androidx.compose.ui.tooling)
    implementation(libs.play.services.ads)
    implementation(libs.user.messaging.platform)
    implementation(libs.androidx.appcompat)
}