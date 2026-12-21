import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
}

// Release signing is read from a gitignored keystore.properties when present.
// F-Droid builds without that file, producing an unsigned APK it verifies against
// the published (signed) binary for reproducible builds.
val keystorePropertiesFile = rootProject.file("keystore.properties")
val hasReleaseSigning = keystorePropertiesFile.exists()
val keystoreProperties = Properties().apply {
    if (hasReleaseSigning) keystorePropertiesFile.inputStream().use { load(it) }
}

android {
    namespace = "com.xnotes"
    compileSdk = 36
    // Pinned toolchain for the vendored native builds (F-Droid reproducibility).
    ndkVersion = "27.0.12077973"

    defaultConfig {
        applicationId = "com.xnotes"
        minSdk = 26
        targetSdk = 36
        versionCode = 75
        versionName = "0.9.14"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        ndk {
            // -Pxnotes.abi=arm64-v8a builds one ABI, which a 4 GB machine needs.
            abiFilters += (project.findProperty("xnotes.abi") as String?)?.split(",")
                ?: listOf("arm64-v8a", "armeabi-v7a", "x86_64")
        }
        externalNativeBuild {
            cmake {
                arguments += "-DANDROID_STL=c++_static"
            }
        }
    }

    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
            version = "3.22.1"
        }
    }

    packaging {
        jniLibs {
            // The tree-sitter parser tables gzip ~6x: compressed packaging keeps the
            // APK at ~12MB instead of ~30MB, at the cost of extract-on-install.
            useLegacyPackaging = true
        }
    }

    // F-Droid rejects the AGP dependency-metadata block in the APK signing block.
    dependenciesInfo {
        includeInApk = false
        includeInBundle = false
    }

    signingConfigs {
        if (hasReleaseSigning) {
            create("release") {
                storeFile = file(keystoreProperties.getProperty("storeFile"))
                storePassword = keystoreProperties.getProperty("storePassword")
                keyAlias = keystoreProperties.getProperty("keyAlias")
                keyPassword = keystoreProperties.getProperty("keyPassword")
            }
        }
    }

    // `foss` is the offline build the upstream app ships: no network permission, no Google libraries.
    // `full` adds handwriting recognition (ML Kit Digital Ink), which downloads a language model once,
    // and so needs the INTERNET permission; it is declared in src/full only.
    flavorDimensions += "distribution"
    productFlavors {
        create("foss") { dimension = "distribution" }
        create("full") { dimension = "distribution" }
    }

    buildTypes {
        debug {
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-debug"
        }
        release {
            if (hasReleaseSigning) signingConfig = signingConfigs.getByName("release")
            // R8 shrinks/optimises release builds (see proguard-rules.pro for the few keeps). R8
            // output is reproducible (pinned AGP fixes the R8 version + mapping); the one
            // non-reproducible artefact, the baseline profile, is dropped below (see ArtProfile).
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    sourceSets {
        // libxnotes_pdfkit.so, built from rust/ by the buildRustPdfKit task below.
        getByName("main").jniLibs.srcDir(layout.buildDirectory.dir("rustJniLibs"))
    }

    buildFeatures {
        compose = true
    }

    // Lists every values-* translation in the manifest so Android 13+ offers a per-app language.
    androidResources {
        generateLocaleConfig = true
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

// The PDF editing engine (rust/xnotes-pdfkit) is built with cargo-ndk for the ABIs in play. When
// cargo or cargo-ndk is missing the task is skipped and the app builds without PDF text editing
// (PdfKit.available is false), so a plain Android build keeps working.
val rustAbis = (project.findProperty("xnotes.abi") as String?)?.split(",")
    ?: listOf("arm64-v8a", "armeabi-v7a", "x86_64")
val buildRustPdfKit by tasks.registering(Exec::class) {
    val rustDir = rootProject.file("rust")
    val out = layout.buildDirectory.dir("rustJniLibs")
    workingDir = rustDir
    inputs.property("abis", rustAbis)
    inputs.file(rustDir.resolve("Cargo.lock"))
    inputs.dir(rustDir.resolve("xnotes-pdfkit/src"))
    inputs.files(rustDir.resolve("Cargo.toml"), rustDir.resolve("xnotes-pdfkit/Cargo.toml"))
    outputs.dir(out)
    val abiArgs = rustAbis.flatMap { listOf("-t", it) }
    commandLine(listOf("cargo", "ndk") + abiArgs + listOf("-o", out.get().asFile.absolutePath, "build", "--release", "--locked", "-j", "2"))
    isIgnoreExitValue = false
    onlyIf {
        val found = runCatching { ProcessBuilder("cargo", "ndk", "--version").start().waitFor() == 0 }.getOrDefault(false)
        if (!found) {
            check(!out.get().asFile.walkTopDown().any { it.name == "libxnotes_pdfkit.so" }) {
                "Cannot package an old PDF engine. Restore cargo-ndk or clean the generated rustJniLibs directory."
            }
            logger.warn("cargo-ndk not found: PDF editing, forms, compression and OCR will be unavailable")
        }
        found
    }
}
tasks.matching { it.name == "preBuild" }.configureEach { dependsOn(buildRustPdfKit) }

// F-Droid runs verified builds: its from-source APK must byte-match the released one. AGP's
// auto-merged baseline profile (assets/dexopt/baseline.prof, built from the Compose/AndroidX
// library profiles) is not reproducible across build hosts, so omit it from release builds.
// Tradeoff: slightly slower first-run startup (no ART pre-warm profile).
tasks.configureEach {
    if (name.contains("ArtProfile")) enabled = false
}

dependencies {
    "fullImplementation"(libs.mlkit.digital.ink)
    "fullImplementation"(libs.kotlinx.coroutines.play.services)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.ui)
    implementation(libs.androidx.ui.graphics)
    implementation(libs.androidx.ui.tooling.preview)
    implementation(libs.androidx.material3)
    implementation(libs.androidx.material.icons.extended)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.pdfbox.android)
    implementation(libs.androidsvg)
    implementation(libs.latex.base)
    implementation(libs.latex.parser)
    implementation(libs.latex.renderer)
    implementation(libs.bundles.commonmark)
    debugImplementation(libs.androidx.ui.tooling)

    testImplementation(libs.junit)
    testImplementation(libs.json)

    // On-device UI tests (tap paths); they run once, on the phone, at the end of a round.
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.ui.test.junit4)
    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.espresso.core)
    debugImplementation(libs.androidx.ui.test.manifest)
}
