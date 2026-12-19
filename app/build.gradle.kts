plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "ir.bushehrnavigator"
    // 36: required by the AAR metadata of ai.mapmap:valhalla-engine (R1 evidence). targetSdk and minSdk are unchanged.
    compileSdk = 36

    defaultConfig {
        applicationId = "ir.bushehrnavigator"
        minSdk = 26
        targetSdk = 35
        versionCode = 2
        versionName = "0.1.1"
        // Optional: -PabiFilters=arm64-v8a,x86_64 builds a smaller test APK. Without it every ABI is packaged as before.
        providers.gradleProperty("abiFilters").orNull?.split(',')?.map { it.trim() }?.filter { it.isNotEmpty() }
            ?.let { list -> ndk { abiFilters.addAll(list) } }
    }

    buildFeatures {
        compose = true
    }

    // Map archives and glyph ranges are already compressed/binary; storing them uncompressed makes
    // the first-run copy faster and keeps the APK from re-deflating ~100 MB of tiles.
    androidResources {
        noCompress += listOf("pmtiles", "pbf")
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2024.12.01"))
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")

    // Native vector/raster map renderer. Pin an exact stable release.
    implementation("org.maplibre.gl:android-sdk:13.8.0")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")

    // Offline routing engine (R1 evidence: MIT, runs with no network; graph tiles must be built with Valhalla 3.9.1).
    // The companion libraries are the ones both distributions declare as runtime dependencies; the engine's public
    // constructors mention Moshi and ValhallaConfig, so they are on the compile classpath too.
    implementation("ai.mapmap:valhalla-engine:3.9.1-1")
    implementation("com.squareup.moshi:moshi-kotlin:1.15.1")
    implementation("io.github.rallista:valhalla-models:0.6.0")
    implementation("io.github.rallista:valhalla-models-config:0.6.0")
    implementation("com.stadiamaps:osrm-openapi:0.0.10")

    testImplementation("junit:junit:4.13.2")
    // Android's org.json is a stub on the JVM; tests of manifest parsing need the real implementation.
    testImplementation("org.json:json:20240303")

    debugImplementation("androidx.compose.ui:ui-tooling")
}
