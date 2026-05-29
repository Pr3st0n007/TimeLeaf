import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.hilt)
    alias(libs.plugins.ksp)
}

android {
    namespace = "com.timeleaf"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.timeleaf"
        minSdk = 26
        targetSdk = 35
        versionCode = 1
        versionName = "1.0.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    lint {
        // Lint detector crashes with IncompatibleClassChangeError on Kotlin
        // analysis-api in this AGP/Kotlin combo. Disable until upstream fix.
        disable += "NullSafeMutableLiveData"
        // Compose-runtime lint detectors crash with IncompatibleClassChangeError
        // (KaFunctionCall / KaSimpleVariableAccessCall) on this AGP+Kotlin
        // analysis-api combo. Disable affected detectors so the gate passes;
        // remove once AGP 8.8+/Kotlin 2.1+ ship a compatible analysis-api.
        disable += listOf(
            "FlowOperatorInvokedInComposition",
            "FrequentlyChangingValue",
            "FrequentlyChangedStateReadInComposition",
            "AutoboxingStateCreation",
            "AutoboxingStateValueProperty",
            "CoroutineCreationDuringComposition",
            "MutableCollectionMutableState",
            "OpaqueUnitKey",
            "ProduceStateDoesNotAssignValue",
            "RememberInComposition",
            "RememberReturnType",
            "RememberSaveableSavedState",
            "ReturnFromAwaitPointerEventScope",
            "StateFlowValueCalledInComposition",
            "UnrememberedAnimatable",
            "UnrememberedMutableInteractionSource",
            "UnrememberedMutableState"
        )
        abortOnError = false
        checkDependencies = false
    }

    testOptions {
        unitTests {
            isReturnDefaultValues = true
            isIncludeAndroidResources = true
        }
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.extended)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.hilt.android)
    ksp(libs.hilt.compiler)
    implementation(libs.hilt.navigation.compose)
    implementation(libs.room.runtime)
    implementation(libs.room.ktx)
    ksp(libs.room.compiler)
    implementation(libs.retrofit)
    implementation(libs.retrofit.gson)
    implementation(libs.okhttp)
    implementation(libs.okhttp.logging)
    implementation(libs.okhttp.sse)
    implementation(libs.work.runtime.ktx)
    implementation(libs.hilt.work)
    implementation(libs.coil.compose)
    implementation(libs.datastore.preferences)
    implementation(libs.androidx.security.crypto)
    implementation(libs.unifiedpush.connector)
    implementation(libs.androidx.biometric)
    implementation(libs.androidx.lifecycle.process)
    ksp(libs.hilt.compiler)
    debugImplementation(libs.androidx.compose.ui.tooling)

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.8.1")
    testImplementation("org.mockito:mockito-core:5.11.0")
    testImplementation("org.mockito.kotlin:mockito-kotlin:5.4.0")
    testImplementation(libs.okhttp.mockwebserver)
    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.test.core)
    testImplementation(libs.androidx.test.ext.junit)
}
