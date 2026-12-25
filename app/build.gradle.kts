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
        versionCode = 3
        versionName = "1.0.2-diagnostic"

        ndk {
            // Phones with Android 10+ are almost all arm64. Keep 32-bit ARM for older budget phones.
            abiFilters += listOf("arm64-v8a", "armeabi-v7a")
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
        }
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

    testOptions {
        unitTests.isReturnDefaultValues = true
        unitTests.all { test ->
            test.systemProperty("marian.dir", System.getProperty("marian.dir") ?: "")
        }
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("androidx.activity:activity-ktx:1.9.2")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.4")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.8.1")

    // Speech recognition, VAD and Persian TTS (prebuilt native libraries via JitPack).
    implementation("com.github.k2-fsa.sherpa-onnx:sherpa-onnx:v1.13.5")
    // ONNX Runtime for the English -> Persian translation model.
    implementation("com.microsoft.onnxruntime:onnxruntime-android:1.27.0")
    // Extract .tar.bz2 model archives on the phone.
    implementation("org.apache.commons:commons-compress:1.26.2")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
}

/*
 * Sherpa and ONNX Runtime both bundle libonnxruntime.so. pickFirst alone
 * may select Sherpa's private build, which does not export OrtGetApiBase.
 * Always use the Microsoft AAR's runtime with its own Java JNI library.
 */
val ortNativeRuntime by configurations.creating {
    isTransitive = false
}
dependencies {
    add(ortNativeRuntime.name, "com.microsoft.onnxruntime:onnxruntime-android:1.27.0@aar")
}

tasks.matching { it.name.startsWith("merge") && it.name.endsWith("NativeLibs") }.configureEach {
    doLast {
        val aar = ortNativeRuntime.singleFile
        val merged = outputs.files.asFileTree.matching { include("**/libonnxruntime.so") }.files
        check(merged.isNotEmpty()) { "No merged ONNX Runtime libraries found" }
        ZipFile(aar).use { zip ->
            merged.forEach { target ->
                val abi = target.parentFile.name
                val entry = zip.getEntry("jni/$abi/libonnxruntime.so")
                    ?: error("Microsoft ONNX Runtime missing for $abi")
                zip.getInputStream(entry).use { input ->
                    target.outputStream().use { output -> input.copyTo(output) }
                }
            }
        }
    }
}
