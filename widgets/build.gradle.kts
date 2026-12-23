import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

val keystoreProps = Properties().apply {
    val file = rootProject.file("keystore.properties")
    if (file.exists()) file.inputStream().use { load(it) }
}

fun signingProp(envName: String, propName: String): String? =
    System.getenv(envName)?.takeIf { it.isNotBlank() } ?: keystoreProps.getProperty(propName)?.takeIf { it.isNotBlank() }

val storeFilePath = signingProp("NIGHTSHORE_STORE_FILE", "storeFile")
val storeFileObj = storeFilePath?.let { file(it) }?.takeIf { it.exists() }
val storePwd = signingProp("NIGHTSHORE_STORE_PASSWORD", "storePassword")
val keyAliasVal = signingProp("NIGHTSHORE_KEY_ALIAS", "keyAlias")
val keyPwd = signingProp("NIGHTSHORE_KEY_PASSWORD", "keyPassword")
val hasSigning = storeFileObj != null && storePwd != null && keyAliasVal != null && keyPwd != null

android {
    namespace = "io.nightshore.widgets"
    compileSdk { version = release(37) { minorApiLevel = 2 } }
    defaultConfig {
        applicationId = "io.nightshore.widgets"
        minSdk = 31
        targetSdk = 37
        versionCode = 13
        versionName = "0.3.1"
        // Already hidden when a store installed the app; -Pnightshore.updateCheck=false leaves it out altogether.
        buildConfigField("boolean", "UPDATE_CHECK", (providers.gradleProperty("nightshore.updateCheck").orNull != "false").toString())
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    dependenciesInfo {
        // Keep APKs free of Google's encrypted DependencyInfoBlock (required for clean F-Droid builds).
        includeInApk = false
        includeInBundle = false
    }

    signingConfigs {
        if (hasSigning) {
            create("nightshore") {
                storeFile = storeFileObj
                storePassword = storePwd
                keyAlias = keyAliasVal
                keyPassword = keyPwd
            }
        }
    }
    buildTypes {
        getByName("debug") {
            if (hasSigning) signingConfig = signingConfigs.getByName("nightshore")
        }
        getByName("release") {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            if (hasSigning) signingConfig = signingConfigs.getByName("nightshore")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2026.12.00"))
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.activity:activity-compose:1.13.0")
    implementation("androidx.glance:glance-appwidget:1.2.0")
    implementation("androidx.work:work-runtime:2.12.0")
    implementation("androidx.core:core-ktx:1.20.0")
}
