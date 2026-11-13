import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.hilt)
    alias(libs.plugins.ksp)
}

val signingProperties = Properties().apply {
    val propertiesFile = rootProject.file("key.properties")
    if (propertiesFile.isFile) {
        propertiesFile.inputStream().use { load(it) }
    }
}

fun signingValue(propertyName: String, environmentName: String): String? =
    signingProperties.getProperty(propertyName)?.takeIf { it.isNotBlank() }
        ?: System.getenv(environmentName)?.takeIf { it.isNotBlank() }

val releaseStoreFile = signingValue("storeFile", "TIMELEAF_KEYSTORE_FILE")
val releaseStorePassword = signingValue("storePassword", "TIMELEAF_KEYSTORE_PASSWORD")
val releaseKeyAlias = signingValue("keyAlias", "TIMELEAF_KEY_ALIAS")
val releaseKeyPassword = signingValue("keyPassword", "TIMELEAF_KEY_PASSWORD")
val releaseSigningValues = listOf(
    releaseStoreFile,
    releaseStorePassword,
    releaseKeyAlias,
    releaseKeyPassword,
)
val releaseTaskRequested = gradle.startParameter.taskNames.any {
    it.contains("release", ignoreCase = true)
}

val DEBUG_API_BASE_URL = "http://10.0.2.2:3000/"
val RELEASE_API_BASE_URL = ""

if (releaseTaskRequested && releaseSigningValues.any { it == null }) {
    throw GradleException(
        "Release signing is required. Configure android/key.properties or the TIMELEAF_KEYSTORE_* environment variables.",
    )
}

android {
    namespace = "com.timeleaf"
    compileSdk = 37

    defaultConfig {
        applicationId = "com.timeleaf"
        minSdk = 26
        targetSdk = 37
        versionCode = 1
        versionName = "1.0.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        buildConfigField("String", "API_BASE_URL", "\"$RELEASE_API_BASE_URL\"")
    }

    signingConfigs {
        if (releaseSigningValues.all { it != null }) {
            create("release") {
                storeFile = rootProject.file(requireNotNull(releaseStoreFile))
                storePassword = requireNotNull(releaseStorePassword)
                keyAlias = requireNotNull(releaseKeyAlias)
                keyPassword = requireNotNull(releaseKeyPassword)
            }
        }
    }

    buildTypes {
        debug {
            buildConfigField("String", "API_BASE_URL", "\"$DEBUG_API_BASE_URL\"")
        }
        release {
            buildConfigField("String", "API_BASE_URL", "\"$RELEASE_API_BASE_URL\"")
            signingConfig = signingConfigs.findByName("release")
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }

    lint {
        // Workarounds for known lint detector crashes caused by a Kotlin 2.0
        // Analysis API ABI mismatch between AGP-bundled lint and the bundled
        // compose-runtime / lifecycle lint jars in this AGP/Compose pairing.
        disable += "NullSafeMutableLiveData"
        disable += "FlowOperatorInvokedInComposition"
        disable += "FrequentlyChangingValue"
        disable += "RememberInComposition"
        disable += "UnrememberedMutableState"
        disable += "AutoboxingStateCreation"
        disable += "ProduceStateDoesNotAssignValue"
        disable += "OpaqueUnitKey"
        disable += "MutableCollectionMutableState"
        disable += "StateFlowValueCalledInComposition"
        disable += "ComposableNaming"
        disable += "RememberReturnType"
        disable += "UnrememberedAnimatable"
        disable += "ComposeUnstableReceiver"
        disable += "FrequentlyChangedStateReadInComposition"
        disable += "AutoboxingStateValueProperty"
        disable += "CoroutineCreationDuringComposition"
        disable += "RememberSaveableSavedState"
        disable += "ReturnFromAwaitPointerEventScope"
        disable += "UnrememberedMutableInteractionSource"
        checkTestSources = false
        ignoreTestSources = true
        abortOnError = true
        warningsAsErrors = false
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    testOptions {
        unitTests {
            isIncludeAndroidResources = true
            isReturnDefaultValues = true
        }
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
    implementation(libs.material.icons.extended)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.hilt.android)
    ksp(libs.hilt.compiler)
    ksp(libs.hilt.work.compiler)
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
    implementation(libs.glance.appwidget)
    implementation(libs.glance.material3)
    implementation(libs.accompanist.pager)
    implementation(libs.accompanist.pager.indicators)
    implementation(libs.coil.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.datastore.preferences)
    implementation(libs.androidx.security.crypto)
    implementation(libs.unifiedpush.connector) {
        exclude(group = "com.google.crypto.tink", module = "tink")
    }
    implementation(libs.androidx.biometric)
    implementation(libs.androidx.lifecycle.process)
    debugImplementation(libs.androidx.compose.ui.tooling)
    debugImplementation("androidx.compose.ui:ui-test-manifest")

    testImplementation(libs.junit)
    testImplementation("androidx.compose.ui:ui-test-junit4")
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.test.core)
    testImplementation(libs.androidx.test.runner)
    testImplementation(libs.androidx.test.ext.junit)
    testImplementation(libs.truth)
    testImplementation(libs.mockk)
    testImplementation(libs.turbine)
    testImplementation(libs.room.testing)
    testImplementation(libs.mockwebserver)
    testImplementation(libs.retrofit)
    testImplementation(libs.retrofit.gson)
    testImplementation("org.mockito:mockito-core:5.11.0")
    testImplementation("org.mockito.kotlin:mockito-kotlin:5.4.0")
}
