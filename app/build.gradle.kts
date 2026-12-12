plugins {
    id("com.android.application")
}

val engineBuild = rootProject.file("build")

android {
    namespace = "jp.mozkey.fold6"
    compileSdk = 37
    defaultConfig {
        applicationId = "org.mozkey.inputmethod.fold6"
        minSdk = 30
        targetSdk = 37
        versionCode = 22
        versionName = "0.1.0-beta.22-local"
        ndk.abiFilters += setOf("arm64-v8a", "x86_64")
        testInstrumentationRunner = "jp.mozkey.fold6.DeviceChecks"
    }
    sourceSets.named("main") {
        assets.srcDir(engineBuild.resolve("upstreamAssets"))
        jniLibs.srcDir(engineBuild.resolve("upstreamJni"))
        java.srcDir(engineBuild.resolve("upstreamJava"))
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    androidResources.noCompress += listOf("data", "gguf")
    packaging.jniLibs.useLegacyPackaging = false
}

dependencies {
    implementation("com.google.protobuf:protobuf-javalite:4.34.1")
}

val checkEngineFiles by tasks.registering {
    val required = listOf(
        "upstreamAssets/mozc/mozc.data",
        "upstreamAssets/zenz/zenz-v3.2-small-Q5_K_M.gguf",
    ) + listOf("arm64-v8a", "x86_64").flatMap { abi ->
        listOf("mozc", "foldzenz").map { library -> "upstreamJni/$abi/lib$library.so" }
    }
    inputs.files(required.map(engineBuild::resolve))
    doLast {
        check(required.all { engineBuild.resolve(it).length() > 0 }) {
            "Run bash scripts/prepare-engine.sh before packaging the keyboard."
        }
    }
}

tasks.matching { it.name == "packageDebug" || it.name == "packageRelease" }.configureEach {
    dependsOn(checkEngineFiles)
}
