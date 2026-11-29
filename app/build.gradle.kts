import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
    id("com.google.devtools.ksp")
}

// Keys come from local.properties (git-ignored), never from source.
val localProps = Properties().apply {
    rootProject.file("local.properties").takeIf { it.exists() }?.inputStream()?.use { load(it) }
}
fun prop(name: String) = "\"" + (localProps.getProperty(name) ?: "").trim() + "\""

android {
    namespace = "com.asha.voicediary"
    compileSdk = 37

    defaultConfig {
        applicationId = "com.asha.voicediary"
        minSdk = 26
        targetSdk = 36
        versionCode = 1
        versionName = "1.0"
        buildConfigField("String", "SARVAM_API_KEY", prop("SARVAM_API_KEY"))
        buildConfigField("String", "ANTHROPIC_API_KEY", prop("ANTHROPIC_API_KEY"))
        buildConfigField("String", "ANM_PHONE", prop("ANM_PHONE"))
        buildConfigField("String", "AI_PROVIDER", prop("AI_PROVIDER"))   // gemini (default) or claude
        buildConfigField("String", "GEMINI_API_KEY", prop("GEMINI_API_KEY"))
        buildConfigField("String", "GEMINI_MODEL", prop("GEMINI_MODEL"))
    }

    buildTypes {
        // The build to submit: no debug panel (BuildConfig.DEBUG = false). Signed with the local debug key so it
        // installs with adb. ponytail: replace with a real upload keystore before publishing on Play Store.
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("debug")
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
    packaging {
        resources.excludes += setOf(
            "/META-INF/{AL2.0,LGPL2.1}", "META-INF/DEPENDENCIES", "META-INF/LICENSE*",
            "META-INF/NOTICE*", "META-INF/INDEX.LIST",
        )
    }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2026.02.01")
    implementation(composeBom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.activity:activity-compose:1.10.1")
    implementation("androidx.core:core-ktx:1.16.0")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.9.4")

    implementation("androidx.room:room-runtime:2.8.5")
    implementation("androidx.room:room-ktx:2.8.5")
    ksp("androidx.room:room-compiler:2.8.5")
    implementation("androidx.work:work-runtime-ktx:2.12.0")

    implementation("com.anthropic:anthropic-java:3.14.0")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303") // Android's org.json is a stub in JVM unit tests
}
