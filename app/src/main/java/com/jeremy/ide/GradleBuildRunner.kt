package com.jeremy.ide

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

class GradleBuildRunner(
    private val context: Context,
    private val toolchain: ToolchainManager
) {
    suspend fun runBuild(
        projectDir: File,
        task: String = "assembleDebug",
        onOutput: (String) -> Unit
    ): Int = withContext(Dispatchers.IO) {
        val javaBin = File(toolchain.nativeLibDir, "libjava.so")
        val aapt2Bin = File(toolchain.nativeLibDir, "libaapt2.so")
        val wrapperJar = File(projectDir, "gradle/wrapper/gradle-wrapper.jar")

        if (!javaBin.exists()) {
            onOutput("Error: libjava.so not found in nativeLibraryDir.\n")
            return@withContext -1
        }
        if (!wrapperJar.exists()) {
            onOutput("Error: gradle-wrapper.jar not found in ${projectDir.name}.\n")
            return@withContext -1
        }

        // Point project to local Android 17 SDK & offline Gradle 9.4.1 zip
        File(projectDir, "local.properties").writeText("sdk.dir=${toolchain.sdkDir.absolutePath}\n")
        val wrapperProps = File(projectDir, "gradle/wrapper/gradle-wrapper.properties")
        if (wrapperProps.exists()) {
            val updated = wrapperProps.readText().replace(
                Regex("distributionUrl=.*"),
                "distributionUrl=file\\://${toolchain.gradleZip.absolutePath}"
            )
            wrapperProps.writeText(updated)
        }

        val gradleUserHome = File(context.filesDir, ".gradle").apply { mkdirs() }
        val tmpDir = File(context.cacheDir, "build-tmp").apply { mkdirs() }

        val cmd = listOf(
            javaBin.absolutePath,
            "-Xmx2048m",
            "-Dorg.gradle.appname=gradlew",
            "-Djava.io.tmpdir=${tmpDir.absolutePath}",
            "-classpath", wrapperJar.absolutePath,
            "org.gradle.wrapper.GradleWrapperMain",
            task,
            "--no-daemon",
            "-Pandroid.aapt2FromMavenOverride=${aapt2Bin.absolutePath}"
        )

        val pb = ProcessBuilder(cmd).apply {
            directory(projectDir)
            redirectErrorStream(true)
            environment().apply {
                put("JAVA_HOME", toolchain.jdkDir.absolutePath)
                put("ANDROID_HOME", toolchain.sdkDir.absolutePath)
                put("GRADLE_USER_HOME", gradleUserHome.absolutePath)
                put("TMPDIR", tmpDir.absolutePath)
                put("LD_LIBRARY_PATH", toolchain.nativeLibDir.absolutePath)
                put("PATH", "${toolchain.jdkDir.absolutePath}/bin:${toolchain.nativeLibDir.absolutePath}:/system/bin")
            }
        }

        onOutput("Running: $task in ${projectDir.name}...\n")
        val process = pb.start()
        process.inputStream.bufferedReader().useLines { lines ->
            lines.forEach { line -> onOutput("$line\n") }
        }
        val exitCode = process.waitFor()
        onOutput(if (exitCode == 0) "\nBUILD SUCCESSFUL\n" else "\nBUILD FAILED (exit code $exitCode)\n")
        exitCode
    }
}
