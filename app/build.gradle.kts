import com.android.build.api.variant.HasHostTestsBuilder
import com.android.build.api.variant.HostTestBuilder
import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
    alias(libs.plugins.hilt)
    alias(libs.plugins.roborazzi)
    alias(libs.plugins.room)
}

// Release signing (SPEC §9). The keystore and its passwords live outside the repo, in ~/.remember-keys/
// (or ~/.yaad-keys/, the folder used before the app was renamed).
// Another location can be given with -Premember.keystoreProperties=/path/to/keystore.properties.
val keystorePropertiesFile: File =
    providers.gradleProperty("remember.keystoreProperties").orNull?.let(::File)
        ?: listOf(".remember-keys", ".yaad-keys").map { File(System.getProperty("user.home"), "$it/keystore.properties") }
            .firstOrNull { it.isFile }
        ?: File(System.getProperty("user.home"), ".remember-keys/keystore.properties")
val keystoreProperties = Properties().apply {
    if (keystorePropertiesFile.isFile) keystorePropertiesFile.inputStream().use(::load)
}

android {
    namespace = "io.github.hamidbahreini.remember"
    // Compose needs API 37.1 or newer to compile against. targetSdk stays a whole number.
    compileSdk {
        version = release(37) { minorApiLevel = 2 }
    }

    defaultConfig {
        applicationId = "io.github.hamidbahreini.remember"
        minSdk = 33
        targetSdk = 37
        versionCode = 1
        versionName = "0.1.0"
        // The folder in the owner's Google Drive that holds the backups (SPEC §9.1). Each app has its own, so the
        // dev and UI test apps never touch the real app's backups (they share one Google Cloud project).
        buildConfigField("String", "DRIVE_FOLDER", "\"Remember backups\"")
    }

    signingConfigs {
        create("release") {
            if (!keystoreProperties.isEmpty) {
                storeFile = File(keystoreProperties.getProperty("storeFile"))
                storePassword = keystoreProperties.getProperty("storePassword")
                keyAlias = keystoreProperties.getProperty("keyAlias")
                keyPassword = keystoreProperties.getProperty("keyPassword")
            }
        }
    }

    // Migration tests run on the computer and read the schema files from the app's assets.
    // Only the dev app carries them; the real app does not.
    sourceSets.getByName("debug").assets.directories.add("$projectDir/schemas")

    buildTypes {
        // The dev app: installs next to the real app, so experiments never touch real data.
        debug {
            applicationIdSuffix = ".dev"
            versionNameSuffix = "-dev"
            buildConfigField("String", "DRIVE_FOLDER", "\"Remember Dev backups\"")
        }
        // The UI test app: the dev app under a third name, for automated tests on the emulator and on my
        // phone. Its data can be created and cleared freely; my study data in the dev app is never touched.
        create("uitest") {
            initWith(getByName("debug"))
            applicationIdSuffix = ".uitest"
            versionNameSuffix = "-uitest"
            buildConfigField("String", "DRIVE_FOLDER", "\"Remember UI Test backups\"")
            matchingFallbacks += "debug"
        }
        // The real app I use every day.
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("release")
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

    // The app switches language at runtime and is installed from a plain APK.
    // If an app bundle is ever built, it must keep every language in the base APK.
    bundle {
        language {
            enableSplit = false
        }
    }

    testOptions {
        unitTests {
            isIncludeAndroidResources = true
            all {
                // Render screenshots the way a real device does (shadows, clipping).
                it.systemProperty("robolectric.pixelCopyRenderMode", "hardware")
            }
        }
    }
}

// The UI test app has the dev tools of the dev app (the sample cards screen), but its own name and icon colour.
android.sourceSets.getByName("uitest") {
    kotlin.directories.add("$projectDir/src/debug/kotlin")
    manifest.srcFile("$projectDir/src/debug/AndroidManifest.xml")
}

// Unit and screenshot tests run once, on the dev app; running them again for the UI test app would only take time.
androidComponents {
    beforeVariants(selector().withBuildType("uitest")) { variant ->
        (variant as HasHostTestsBuilder).hostTests[HostTestBuilder.UNIT_TEST_TYPE]?.enable = false
    }
}

// Every version of the database schema is written to app/schemas and committed (CLAUDE.md rule 1).
// Migration tests read these files.
room {
    schemaDirectory("$projectDir/schemas")
}

// The dev app's assets include the schema files (see sourceSets above), so they must be merged
// only after Room has written them. Without this, a test could read last build's schema.
tasks.matching { it.name == "mergeDebugAssets" }.configureEach { dependsOn("copyRoomSchemas") }

// Reference screenshots are committed (CLAUDE.md, Definition of done).
roborazzi {
    outputDir.set(layout.projectDirectory.dir("src/test/screenshots"))
}

// A release build without the signing key must fail with a clear message, never produce an unsigned APK.
val checkReleaseSigning = tasks.register("checkReleaseSigning") {
    val configured = !keystoreProperties.isEmpty
    val path = keystorePropertiesFile.path
    doLast {
        if (!configured) {
            throw GradleException(
                "Release signing is not set up: $path was not found.\n" +
                    "Restore your backup of the ~/.remember-keys folder, or create your own key if you have never " +
                    "released this app (README, \"Signing\")."
            )
        }
    }
}
tasks.matching { it.name == "validateSigningRelease" }.configureEach { dependsOn(checkReleaseSigning) }

dependencies {
    implementation(project(":srs"))

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.kotlinx.coroutines.android)

    implementation(libs.androidx.webkit)
    implementation(libs.androidx.datastore.preferences)
    implementation(libs.androidx.work.runtime)
    implementation(libs.play.services.auth)
    implementation(libs.okhttp)
    implementation(libs.commonmark)

    implementation(libs.androidx.room.runtime)
    ksp(libs.androidx.room.compiler)

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.core)
    implementation(libs.androidx.hilt.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    debugImplementation(libs.androidx.compose.ui.tooling)

    implementation(libs.hilt.android)
    ksp(libs.hilt.compiler)

    testImplementation(libs.junit4)
    testImplementation(libs.robolectric)
    testImplementation(libs.roborazzi)
    testImplementation(libs.roborazzi.compose)
    testImplementation(libs.androidx.compose.ui.test)
    testImplementation(libs.androidx.test.core)
    testImplementation(libs.androidx.test.espresso.core)
    testImplementation(libs.androidx.room.testing)
    testImplementation(libs.androidx.work.testing)
    testImplementation(libs.okhttp.mockwebserver)
    testImplementation(libs.kotlinx.coroutines.test)
}
