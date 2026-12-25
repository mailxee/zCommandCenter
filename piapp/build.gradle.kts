// Manage Everything Pi: a companion app, not on Google Play, that sends the main app's data to a
// Raspberry Pi and sets the Pi up (§2.94). It has internet access, so the Play app needs none.
plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

// The APK is named with the version ("MEPi-1.7-debug.apk").
base {
    archivesName = "MEPi-1.7"
}

android {
    namespace = "com.example.xcommandcenter.pi"
    compileSdk {
        version = release(37)
    }

    defaultConfig {
        applicationId = "com.xeeshan.manage_everything.pi"
        minSdk = 26
        // Android 15, as zCamera: newer targets need a "local network" permission before the Pi can connect to the phone.
        targetSdk = 35
        versionCode = 8
        versionName = "1.7"
    }

    signingConfigs {
        getByName("debug") {
            storeFile = rootProject.file("app/signing/debug.keystore")
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
        // The same private key as the main app's uploads, from the environment, so the main app's
        // Data sharing approval (by certificate) survives every update.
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
        debug {
            applicationIdSuffix = ".debug"
        }
        release {
            signingConfigs.getByName("release").takeIf { it.storeFile != null }?.let { signingConfig = it }
            // Not shrunk: a sideloaded helper, where a few MB don't matter and every library works as built.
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
    }
}

kotlin {
    compilerOptions {
        allWarningsAsErrors = true
        optIn.add("androidx.compose.material3.ExperimentalMaterial3Api")
    }
}

// What the phone hands the Pi: the Pi service, its installer and the web app, in one archive.
val piBundleDir = layout.buildDirectory.dir("pi-bundle")
val piBundle = tasks.register<Tar>("piBundle") {
    compression = Compression.GZIP
    archiveFileName.set("manage-everything-pi.tgz") // not .gz: the asset packager would unpack it
    destinationDirectory.set(piBundleDir)
    from(rootProject.file("pi")) {
        into("pi")
        include("manage_everything_pi.py", "install-pi.sh", "manage-everything.service")
        filePermissions { unix("rwxr-xr-x") }
    }
    from(project(":web").tasks.named("webDist")) { into("pi/web") }
}
val piBootstrap = tasks.register<Copy>("piBootstrap") {
    from(rootProject.file("pi/bootstrap.sh"))
    into(piBundleDir)
}
android.sourceSets["main"].assets.srcDir(piBundleDir.get().asFile)
tasks.named("preBuild") { dependsOn(piBundle, piBootstrap) }

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.work.runtime.ktx)
    testImplementation(libs.junit)
    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.test.core)
    testImplementation(platform(libs.androidx.compose.bom))
    testImplementation(libs.androidx.compose.ui.test.junit4)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
}
