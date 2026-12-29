package com.formom.app.asr

/**
 * Raw JNI bindings to the tinyasr C library (libtinyasr_jni.so).
 *
 * On Android the library is packaged in jniLibs and loaded with
 * System.loadLibrary. For host unit tests, pass -Dtinyasr.lib=/path/to/libtinyasr_jni.so
 * (or set TINYASR_LIB) to load a build for the build machine instead.
 */
internal object TinyAsrNative {
    init {
        val explicit = System.getProperty("tinyasr.lib") ?: System.getenv("TINYASR_LIB")
        if (!explicit.isNullOrBlank()) {
            System.load(explicit)
        } else {
            System.loadLibrary("tinyasr_jni")
        }
    }

    external fun nativeVersion(): Int

    external fun nativeLoad(asrPath: String, vadPath: String, paraPath: String?, threads: Int): Long
    external fun nativeModelsFree(models: Long)
    external fun nativeLangCount(models: Long): Int
    external fun nativeLang(models: Long, index: Int): String

    external fun nativeLidLoad(lidPath: String, vadPath: String, threads: Int): Long
    external fun nativeLidFree(lid: Long)

    /** Returns "code\tprobability" or null when there is no speech. */
    external fun nativeLidDetect(lid: Long, pcm: FloatArray, len: Int, candidates: String): String?

    external fun nativeSessionNew(models: Long, lang: String, beam: Int, lowCpu: Boolean): Long
    external fun nativeSessionPush(session: Long, pcm: FloatArray, offset: Int, len: Int): String?
    external fun nativeSessionFinish(session: Long): String?
    external fun nativeSessionFree(session: Long)

    external fun nativeFileNew(models: Long, lang: String, beam: Int): Long
    external fun nativeFilePush(file: Long, pcm: FloatArray, offset: Int, len: Int)
    external fun nativeFileFinish(file: Long)
    external fun nativeFileNext(file: Long): String?
    external fun nativeFilePosition(file: Long): Float
    external fun nativeFileFree(file: Long)

    external fun nativeLastError(): String
}
