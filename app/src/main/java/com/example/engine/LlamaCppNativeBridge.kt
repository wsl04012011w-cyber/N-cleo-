package com.example.engine

import android.os.Build
import com.example.util.NucleoLogger
import java.io.File
import java.util.Locale

/**
 * Ponte JNI para a biblioteca nativa `libnucleo_llama.so` compilada com llama.cpp.
 * Em builds sem NDK/llama.cpp (ex.: preview rápido), `isNativeLoaded` permanece false
 * e o app utiliza automaticamente o [StructuralPreviewEngine].
 */
object LlamaCppNativeBridge {

    var loadErrorMessage: String? = null
        private set

    val isNativeLoaded: Boolean = run {
        val compatError = verifyArm64CpuFeatures()
        if (compatError != null) {
            loadErrorMessage = compatError
            false
        } else {
            try {
                System.loadLibrary("nucleo_llama")
                true
            } catch (t: UnsatisfiedLinkError) {
                loadErrorMessage = t.message ?: "UnsatisfiedLinkError"
                false
            }
        }
    }

    internal fun verifyArm64CpuFeatures(): String? {
        val isArm64Host = Build.SUPPORTED_ABIS.any { it == "arm64-v8a" } ||
            (System.getProperty("os.arch")?.contains("aarch64", ignoreCase = true) == true)
        if (!isArm64Host) return null

        val cpuInfoFile = File("/proc/cpuinfo")
        if (!cpuInfoFile.exists() || !cpuInfoFile.canRead()) return null

        return runCatching {
            val featuresLine = cpuInfoFile.useLines { lines ->
                lines.firstOrNull { line ->
                    line.trimStart().startsWith("Features", ignoreCase = true)
                }
            } ?: return@runCatching null

            val tokens = featuresLine.substringAfter(':', "")
                .lowercase(Locale.US)
                .split(Regex("\\s+"))
                .filter { it.isNotBlank() }
                .toSet()

            if (tokens.isEmpty()) return@runCatching null

            val hasDotProd = "asimddp" in tokens
            val hasFp16 = ("asimdhp" in tokens) || ("fphp" in tokens)
            if (!hasDotProd || !hasFp16) {
                val missing = buildList {
                    if (!hasDotProd) add("DOTPROD (asimddp)")
                    if (!hasFp16) add("FP16 (asimdhp/fphp)")
                }.joinToString(" + ")
                "CPU arm64 incompatível com binário ARMv8.2 otimizado: ausente $missing. Features=${tokens.sorted().joinToString(" ")}"
            } else {
                null
            }
        }.getOrNull()
    }

    interface TokenCallback {
        fun onPrefillProgress(processedTokens: Int, totalTokens: Int)
        fun onTokenBytes(bytes: ByteArray)
    }

    external fun nativeSystemInfo(): String

    external fun nativeDrainLogs(): Array<String>

    external fun nativeGetThinkingModes(): Array<String>

    external fun nativeLoadModel(
        modelPath: String,
        mmprojPath: String,
        nCtxRequested: Int,
        kvTypeK: String,
        kvTypeV: String,
        flashAttnMode: String,
        backendMode: String,
        useMmap: Boolean
    ): Boolean

    external fun nativeIsVisionReady(): Boolean

    external fun nativeGetContextSize(): Int

    external fun nativeUnloadModel()

    external fun nativeCancel()

    external fun nativeGenerateStream(
        roles: Array<String>,
        contents: Array<String>,
        temperature: Float,
        topP: Float,
        topK: Int,
        repeatPenalty: Float,
        maxTokens: Int,
        thinkingMode: String,
        useJinja: Boolean,
        imageRgbs: Array<ByteArray>,
        imageWidths: IntArray,
        imageHeights: IntArray,
        callback: TokenCallback
    ): Int

    fun drainLogsToLogger() {
        if (!isNativeLoaded) return
        val lines = runCatching { nativeDrainLogs() }.getOrNull() ?: return
        for (line in lines) {
            NucleoLogger.native(line)
        }
    }
}
