plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
    alias(libs.plugins.room)
}

// The version of the next build handed out; the APK is named with it ("ManageEverything-1.9-debug.apk").
// A release build may set VERSION_CODE instead (see RELEASING.md).
val APP_VERSION = System.getenv("VERSION_CODE")?.toIntOrNull() ?: 9

base {
    archivesName = "ManageEverything-1.$APP_VERSION"
}

android {
    namespace = "com.example.xcommandcenter"
    compileSdk {
        version = release(37)
    }

    defaultConfig {
        // The app's identity on Google Play and on devices; it can never change once published.
        // (The Kotlin package, `namespace` above, is only the code's layout and may differ.)
        applicationId = "com.xeeshan.manage_everything"
        minSdk = 26
        targetSdk = 37
        // Each Play upload needs a higher versionCode than the last. Raised with each build handed
        // out, the name following it ("1.9" for 9).
        versionCode = APP_VERSION
        versionName = "1.$APP_VERSION"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    signingConfigs {
        // A fixed debug key, kept in the repository, so every build (from any machine) installs
        // over the previous one instead of needing an uninstall that wipes the app's data.
        // Standard debug-key passwords; this key is not secret and only signs debug builds.
        getByName("debug") {
            storeFile = file("signing/debug.keystore")
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
        // The Play upload key is never in the repository: release builds read it from the
        // environment (see RELEASING.md).
        // Without RELEASE_KEYSTORE_FILE, release builds come out unsigned.
        create("release") {
            System.getenv("RELEASE_KEYSTORE_FILE")?.takeIf { it.isNotBlank() }?.let { path ->
                val password = System.getenv("RELEASE_KEYSTORE_PASSWORD")
                storeFile = file(path)
                storePassword = password
                keyAlias = System.getenv("RELEASE_KEY_ALIAS")?.takeIf { it.isNotBlank() } ?: "upload"
                keyPassword = System.getenv("RELEASE_KEY_PASSWORD")?.takeIf { it.isNotBlank() } ?: password
            }
        }
    }

    buildTypes {
        // A separate app beside the one from Google Play, with its own data, so test builds never
        // touch the real install (which Play signs with its own key, so nothing could replace it anyway).
        debug {
            applicationIdSuffix = ".debug"
        }
        release {
            signingConfigs.getByName("release").takeIf { it.storeFile != null }?.let { signingConfig = it }
            optimization {
                enable = true
                packageScope = setOf("androidx.**", "kotlin.**", "kotlinx.**")
            }
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
    buildFeatures {
        compose = true
    }
    testOptions {
        unitTests.isIncludeAndroidResources = true
        unitTests.all { test ->
            // MigrationTest reads the schemas from disk; changing one reruns the tests.
            test.inputs.dir("$projectDir/schemas").withPropertyName("roomSchemas")
            // Robolectric downloads its Android jars; -Probolectric.deps=<dir> uses ones already there instead.
            providers.gradleProperty("robolectric.deps").orNull?.let { dir ->
                test.systemProperty("robolectric.offline", "true")
                test.systemProperty("robolectric.dependency.dir", dir)
            }
        }
    }
    packaging {
        jniLibs {
            // Prebuilt libraries from androidx that ship already stripped; skip the strip attempt.
            keepDebugSymbols += setOf("**/libandroidx.graphics.path.so", "**/libdatastore_shared_counter.so")
        }
    }
}

kotlin {
    compilerOptions {
        // The Definition of Done requires a warning-free build; enforce it.
        allWarningsAsErrors = true
        optIn.addAll(
            "androidx.compose.material3.ExperimentalMaterial3Api",
            "androidx.compose.foundation.layout.ExperimentalLayoutApi",
            "kotlinx.coroutines.ExperimentalCoroutinesApi",
        )
    }
}

room {
    schemaDirectory("$projectDir/schemas")
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    ksp(libs.androidx.room.compiler)
    implementation(libs.androidx.datastore.preferences)
    implementation(libs.reorderable)
    implementation(libs.androidx.work.runtime.ktx)
    // JSON for the web app's snapshot (§2.94), shared with the web app.
    implementation(libs.kotlinx.serialization.json)
    debugImplementation(libs.androidx.compose.ui.tooling)
    testImplementation(libs.junit)
    // Database upgrade tests (MigrationTest), run on Robolectric's Android.
    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.test.core)
    testImplementation(platform(libs.androidx.compose.bom))
    testImplementation(libs.androidx.compose.ui.test.junit4)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
}
