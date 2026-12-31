plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.hilt)
    alias(libs.plugins.ksp)
}

ksp {
    // Room writes the schema of every database version here, so migrations can be verified.
    arg("room.schemaLocation", "$projectDir/schemas")
}

android {
    namespace = "net.reticulum.wardrive"
    compileSdk = 35

    defaultConfig {
        applicationId = "io.github.wolfosea.wardrivereticulum"
        minSdk = 29
        targetSdk = 35
        versionCode = 2
        versionName = "0.2"
        manifestPlaceholders["appLabel"] = "@string/app_name"
        // A test build installs beside the released app, so trying a branch never touches its data.
        if (System.getenv("TEST_BUILD") == "true") {
            applicationIdSuffix = ".test"
            versionNameSuffix = "-test"
            manifestPlaceholders["appLabel"] = "Wardrive TEST"
        }
        // The team's map address, filled in by the GitHub build when the map is deployed.
        val mapUrl = System.getenv("MAP_URL").orEmpty()
            .ifEmpty { providers.gradleProperty("wardriveMapUrl").orNull.orEmpty() }
            .takeIf { it.matches(Regex("https://[A-Za-z0-9.-]+")) }.orEmpty()
        buildConfigField("String", "DEFAULT_MAP_URL", "\"$mapUrl\"")
    }

    // A private signing key from the build's secrets, so updates install over the top. Without
    // it the build still works, using the throwaway debug key.
    val teamKeystore = System.getenv("SIGNING_KEYSTORE")?.takeIf { it.isNotBlank() && file(it).exists() }
    if (teamKeystore != null) {
        signingConfigs.getByName("debug") {
            storeFile = file(teamKeystore)
            storePassword = System.getenv("SIGNING_PASSWORD")
            keyAlias = "wardrive"
            keyPassword = System.getenv("SIGNING_PASSWORD")
        }
    }

    buildTypes {
        release {
            // Signed with the debug key on purpose, for personal builds: it installs over the debug-signed
            // app without losing data. That key is public knowledge, so before the app goes to anyone
            // else, switch to a dedicated release keystore (changing the key later forces an uninstall).
            signingConfig = signingConfigs.getByName("debug")
            isMinifyEnabled = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
        isCoreLibraryDesugaringEnabled = true
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
}

dependencies {
    coreLibraryDesugaring(libs.desugar.jdk.libs)
    implementation(libs.core.splashscreen)

    val composeBom = platform(libs.compose.bom)
    implementation(composeBom)
    implementation(libs.compose.ui)
    implementation(libs.compose.ui.graphics)
    implementation(libs.compose.ui.tooling.preview)
    implementation(libs.compose.material3)
    implementation(libs.compose.material.icons)
    implementation(libs.compose.activity)
    implementation(libs.navigation.compose)
    debugImplementation(libs.compose.ui.tooling)

    implementation(libs.lifecycle.runtime.ktx)
    implementation(libs.lifecycle.viewmodel.compose)

    implementation(libs.hilt.android)
    ksp(libs.hilt.compiler)
    implementation(libs.hilt.navigation.compose)

    implementation(libs.coroutines.android)
    implementation(libs.datastore.preferences)
    implementation(libs.room.runtime)
    implementation(libs.room.ktx)
    ksp(libs.room.compiler)
    implementation(libs.play.services.location)
    implementation(libs.maplibre.android)

    implementation(libs.reticulum.core)
    implementation(libs.reticulum.interfaces)
    implementation(libs.lxmf.kt)

    testImplementation(libs.junit)
}
