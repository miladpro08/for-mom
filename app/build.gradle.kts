import java.util.zip.ZipFile

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.formom.app"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.formom.app"
        minSdk = 29
        targetSdk = 34
        versionCode = 8
        versionName = "1.2.2"

        ndk {
            // Phones with Android 10+ are almost all arm64. Keep 32-bit ARM for older budget phones.
            abiFilters += listOf("arm64-v8a", "armeabi-v7a")
        }
    }

    signingConfigs {
        create("release") {
            // A stable key that is kept in the repository so every preview build has the same
            // signature. This lets an updated APK install over a previous one instead of failing
            // with "App not installed" because of a changed (ephemeral) debug certificate.
            storeFile = file("../keystore/for-mom.jks")
            storePassword = System.getenv("FORMOM_STORE_PASSWORD") ?: "formom-store"
            keyAlias = "formom"
            keyPassword = System.getenv("FORMOM_STORE_PASSWORD") ?: "formom-store"
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("release")
        }
    }

    androidResources {
        // The bundled Persian voice is a bzip2 archive (.tar.bz2); it is already compressed,
        // so store it as-is in the APK instead of deflating it again.
        noCompress += listOf("bz2")
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    packaging {
        jniLibs {
            // Duplicate native runtimes are resolved here; the merge task below
            // explicitly installs the Microsoft runtime matching the Java JNI.
            pickFirsts += setOf("**/libonnxruntime.so")
        }
        resources {
            excludes += setOf(
                "META-INF/DEPENDENCIES",
                "META-INF/LICENSE*",
                "META-INF/NOTICE*",
                "META-INF/AL2.0",
                "META-INF/LGPL2.1"
            )
        }
    }

    lint {
        // Release builds are verified by unit tests, native tests and APK checks in CI.
        checkReleaseBuilds = false
        abortOnError = false
    }

    testOptions {
        unitTests.isReturnDefaultValues = true
        unitTests.all { test ->
            // Lets the offline tests install a SecurityManager that blocks network sockets.
            test.jvmArgs("-Djava.security.manager=allow")
            test.systemProperty(
                "bundled.models.dir",
                System.getProperty("bundled.models.dir") ?: System.getenv("BUNDLED_MODELS_DIR") ?: ""
            )
            test.systemProperty("marian.dir", System.getProperty("marian.dir") ?: "")
            // Host TinyASR library and real model folder for integration tests (skipped when empty).
            test.systemProperty("tinyasr.lib", System.getProperty("tinyasr.lib") ?: System.getenv("TINYASR_LIB") ?: "")
            test.systemProperty("tinyasr.models.dir", System.getProperty("tinyasr.models.dir") ?: System.getenv("TINYASR_MODELS_DIR") ?: "")
            test.systemProperty("tinyasr.fa.wav", System.getProperty("tinyasr.fa.wav") ?: System.getenv("TINYASR_FA_WAV") ?: "")
            test.systemProperty("tinyasr.en.wav", System.getProperty("tinyasr.en.wav") ?: System.getenv("TINYASR_EN_WAV") ?: "")
        }
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("androidx.activity:activity-ktx:1.9.2")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.4")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.8.1")

    // Voice activity detection (file mode segmenter) and Persian TTS (prebuilt native libraries via JitPack).
    implementation("com.github.k2-fsa.sherpa-onnx:sherpa-onnx:v1.13.5")
    // ONNX Runtime for the English -> Persian translation model.
    implementation("com.microsoft.onnxruntime:onnxruntime-android:1.27.0")
    // Extract .tar.bz2 model archives on the phone.
    implementation("org.apache.commons:commons-compress:1.26.2")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
}

/*
 * Keep Sherpa's private ONNX runtime separate from Microsoft's Java runtime.
 * Both AARs use the same filename but require different exported symbols.
 */
val ortNativeRuntime by configurations.creating {
    isTransitive = false
}
val sherpaNativeRuntime by configurations.creating
dependencies {
    add(ortNativeRuntime.name, "com.microsoft.onnxruntime:onnxruntime-android:1.27.0@aar")
    add(sherpaNativeRuntime.name, "com.github.k2-fsa.sherpa-onnx:sherpa-onnx:v1.13.5")
}

// Equal-length ELF string replacement preserves offsets in the dynamic string table.
fun renameSherpaRuntime(bytes: ByteArray): ByteArray {
    val old = "libonnxruntime.so".toByteArray()
    val replacement = "libonnxsherpaX.so".toByteArray()
    check(old.size == replacement.size)
    for (i in 0..(bytes.size - old.size)) {
        if (old.indices.all { bytes[i + it] == old[it] }) {
            replacement.copyInto(bytes, i)
        }
    }
    return bytes
}

tasks.matching { it.name.startsWith("merge") && it.name.endsWith("NativeLibs") }.configureEach {
    doLast {
        val aar = ortNativeRuntime.singleFile
        val merged = outputs.files.asFileTree.matching { include("**/libonnxruntime.so") }.files
        check(merged.isNotEmpty()) { "No merged ONNX Runtime libraries found" }
        val sherpaAars = sherpaNativeRuntime.resolve().filter { it.extension == "aar" }
        ZipFile(aar).use { microsoft ->
            merged.forEach { target ->
                val abi = target.parentFile.name
                val runtimePath = "jni/$abi/libonnxruntime.so"
                val sherpaAar = sherpaAars.firstOrNull { file ->
                    ZipFile(file).use { zip ->
                        zip.getEntry("jni/$abi/libsherpa-onnx-jni.so") != null &&
                            zip.getEntry(runtimePath) != null
                    }
                } ?: error("Sherpa runtime not found in AAR for $abi")
                ZipFile(sherpaAar).use { sherpa ->
                    val entry = sherpa.getEntry(runtimePath)
                    val bytes = sherpa.getInputStream(entry).use { it.readBytes() }
                    target.resolveSibling("libonnxsherpaX.so").writeBytes(renameSherpaRuntime(bytes))
                }
                val sherpaJni = target.resolveSibling("libsherpa-onnx-jni.so")
                check(sherpaJni.exists()) { "Sherpa JNI missing for $abi" }
                sherpaJni.writeBytes(renameSherpaRuntime(sherpaJni.readBytes()))
                val entry = microsoft.getEntry(runtimePath)
                    ?: error("Microsoft ONNX Runtime missing for $abi")
                microsoft.getInputStream(entry).use { input ->
                    target.outputStream().use { output -> input.copyTo(output) }
                }
            }
        }
    }
}
