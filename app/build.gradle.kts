import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
}

// CI passes the GitHub run number, so every build has a higher versionCode than the last.
val ciVersionCode = System.getenv("CI_VERSION_CODE")?.toIntOrNull() ?: 1

// Release signing comes from CI secrets. Without them, builds fall back to the debug key
// (fine for a first install, but then updates won't install over each other).
val keystorePath: String? = System.getenv("SIGNING_KEYSTORE_PATH")
val hasReleaseKey = !keystorePath.isNullOrBlank() && file(keystorePath).exists()

android {
    namespace = "dev.landen.env"
    compileSdk = 36

    defaultConfig {
        applicationId = "dev.landen.env"
        minSdk = 34
        targetSdk = 36
        versionCode = ciVersionCode
        versionName = "0.1.$ciVersionCode"
        buildConfigField("String", "UPDATE_REPO", "\"LandenHeine17/phone-environment\"")
        // The S24 is arm64; leaving out other CPUs keeps the model runtime's native code small.
        ndk { abiFilters += "arm64-v8a" }
    }

    signingConfigs {
        if (hasReleaseKey) {
            create("release") {
                storeFile = file(keystorePath!!)
                storePassword = System.getenv("SIGNING_STORE_PASSWORD")
                keyAlias = System.getenv("SIGNING_KEY_ALIAS")
                keyPassword = System.getenv("SIGNING_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.getByName(if (hasReleaseKey) "release" else "debug")
            buildConfigField("String", "UPDATE_ASSET_PREFIX", "\"phone-env-\"")
        }
        debug {
            // The .dev build installs next to the stable one, so you can break things safely.
            applicationIdSuffix = ".dev"
            versionNameSuffix = "-dev"
            if (hasReleaseKey) signingConfig = signingConfigs.getByName("release")
            buildConfigField("String", "UPDATE_ASSET_PREFIX", "\"phone-env-dev-\"")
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

    testOptions {
        unitTests.isReturnDefaultValues = true
        // Compose UI tests need the merged manifest.
        unitTests.isIncludeAndroidResources = true
        // Print why a test failed in the CI log (the report files can't always be downloaded).
        unitTests.all { test ->
            // The pretend phone is in Lincoln, unless a test moves it.
            test.systemProperty("user.timezone", "America/Chicago")
            test.testLogging {
                events("failed")
                exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
                showStackTraces = false
            }
        }
    }

    lint {
        checkReleaseBuilds = false
    }

    packaging {
        resources.excludes += "/META-INF/{AL2.0,LGPL2.1}"
    }
}

ksp {
    // Room writes its schema here. MigrationTest checks every upgrade against the real generated schema.
    arg("room.schemaLocation", "$projectDir/schemas")
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.foundation)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.datastore.preferences)
    implementation(libs.androidx.profileinstaller)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.androidx.compose.material.icons.core)
    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    ksp(libs.androidx.room.compiler)
    implementation(libs.androidx.work.runtime.ktx)
    implementation(libs.ktor.client.core)
    implementation(libs.ktor.client.android)
    // Google sign-in for the Gmail inbox and Google Tasks, both optional.
    implementation(libs.play.services.auth)
    // M13: the on-phone model (Gemma 3 1B, imported in Setup). Runs only in the :extract process.
    implementation(libs.litertlm.android)
    // Finds faces in background photos, on the phone, with its model in the APK (about 7 MB).
    implementation(libs.mlkit.face.detection)
    // Alarm challenges: the camera, reading codes, and seeing how your arms bend. Models inside the APK.
    implementation(libs.androidx.camera.camera2)
    implementation(libs.androidx.camera.lifecycle)
    implementation(libs.androidx.camera.view)
    implementation(libs.mlkit.barcode.scanning)
    implementation(libs.mlkit.pose.detection)

    debugImplementation(libs.androidx.compose.ui.tooling)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.turbine)
    testImplementation(libs.org.json)
    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.test.core)
    testImplementation(platform(libs.androidx.compose.bom))
    testImplementation(libs.androidx.compose.ui.test.junit4)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
}
