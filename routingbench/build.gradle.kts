// R1 benchmark module: a separate debug-only app (NOT the product app) that measures routing engines on Android.
// Flavors: baseline (no engine, for APK/RAM deltas), mapmap (ai.mapmap:valhalla-engine) and rallista (io.github.rallista:valhalla-mobile).
// The manifest declares no INTERNET permission, so no flavor can reach the network.
plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "ir.bushehrnavigator.routingbench"
    compileSdk = 36   // ai.mapmap:valhalla-engine:3.9.1-1 declares minCompileSdk 36 (AAR metadata check failed at 35)
    defaultConfig {
        applicationId = "ir.bushehrnavigator.routingbench"
        minSdk = 26
        targetSdk = 35
        versionCode = 1
        versionName = "r1"
        // -PabiOnly=arm64-v8a builds a single-ABI APK (what a 64-bit phone actually needs).
        providers.gradleProperty("abiOnly").orNull?.let { only -> ndk { abiFilters.add(only) } }
    }
    buildFeatures { buildConfig = true }
    flavorDimensions += "engine"
    productFlavors {
        create("baseline") { dimension = "engine"; applicationIdSuffix = ".baseline" }
        create("mapmap") { dimension = "engine"; applicationIdSuffix = ".mapmap" }
        create("rallista") { dimension = "engine"; applicationIdSuffix = ".rallista" }
    }
    sourceSets {
        getByName("mapmap").java.srcDir("src/engine/kotlin")
        getByName("rallista").java.srcDir("src/engine/kotlin")
    }
    androidResources { noCompress += listOf("tar", "json") }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    kotlinOptions { jvmTarget = "17" }
}

// The same companion libraries both distributions declare as runtime dependencies (see their POMs);
// they are also put on the compile classpath because the engine's public constructors mention Moshi and ValhallaConfig.
val companions = listOf(
    "com.squareup.moshi:moshi-kotlin:1.15.1",
    "io.github.rallista:valhalla-models:0.6.0",
    "io.github.rallista:valhalla-models-config:0.6.0",
    "com.stadiamaps:osrm-openapi:0.0.10",
)
dependencies {
    "mapmapImplementation"("ai.mapmap:valhalla-engine:3.9.1-1")
    "rallistaImplementation"("io.github.rallista:valhalla-mobile:0.6.6")
    companions.forEach { "mapmapImplementation"(it); "rallistaImplementation"(it) }
}
