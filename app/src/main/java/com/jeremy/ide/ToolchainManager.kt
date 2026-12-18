package com.jeremy.ide

import android.content.Context
import android.system.Os
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.zip.ZipInputStream

class ToolchainManager(private val context: Context) {

    val jdkDir = File(context.filesDir, "jdk")
    val sdkDir = File(context.filesDir, "android-sdk")
    val gradleZip = File(context.filesDir, "gradle/gradle-9.4.1-bin.zip")
    val nativeLibDir = File(context.applicationInfo.nativeLibraryDir)

    private val defaultJdkUrl =
        "https://" + "github." + "com/jch0029987-glitch/PocketStudio/releases/download/toolchain-v1/jdk.zip"

    suspend fun bootstrap(
        jdkReleaseUrl: String = defaultJdkUrl,
        onProgress: (String) -> Unit
    ) = withContext(Dispatchers.IO) {
        if (!File(jdkDir, "bin/java").exists()) {
            onProgress("Setting up OpenJDK 21 runtime...")
            val hasAsset = runCatching { context.assets.open("jdk.zip").close(); true }.getOrDefault(false)
            if (hasAsset) {
                context.assets.open("jdk.zip").use { unzipStream(it, jdkDir) }
            } else {
                val tmpJdk = File(context.cacheDir, "jdk.zip")
                downloadFile(jdkReleaseUrl, tmpJdk, "JDK 21 Runtime", onProgress)
                tmpJdk.inputStream().use { unzipStream(it, jdkDir) }
                tmpJdk.delete()
            }

            File(jdkDir, "bin").mkdirs()
            File(jdkDir, "lib/server").mkdirs()
            safeSymlink(File(nativeLibDir, "libjava.so"), File(jdkDir, "bin/java"))
            safeSymlink(File(nativeLibDir, "libjavac.so"), File(jdkDir, "bin/javac"))
            safeSymlink(File(nativeLibDir, "libjvm.so"), File(jdkDir, "lib/server/libjvm.so"))
            safeSymlink(File(nativeLibDir, "libjdk_java.so"), File(jdkDir, "lib/libjava.so"))
            listOf("libjli.so", "libverify.so", "libnio.so", "libnet.so", "libzip.so", "libjimage.so")
                .forEach { lib -> safeSymlink(File(nativeLibDir, lib), File(jdkDir, "lib/$lib")) }
        }

        if (!gradleZip.exists()) {
            gradleZip.parentFile?.mkdirs()
            val gradleUrl = "https://" + "services.gradle." + "org/distributions/gradle-9.4.1-bin.zip"
            downloadFile(gradleUrl, gradleZip, "Gradle 9.4.1", onProgress)
        }

        val platformDir = File(sdkDir, "platforms/android-37")
        if (!File(platformDir, "android.jar").exists()) {
            val tmpSdk = File(context.cacheDir, "platform-37.zip")
            val sdkUrl = "https://" + "dl.google." + "com/android/repository/platform-37.0_r02.zip"
            downloadFile(sdkUrl, tmpSdk, "Android 17 SDK", onProgress)
            onProgress("Extracting Android 17 SDK...")
            val platformsRoot = File(sdkDir, "platforms").apply { mkdirs() }
            tmpSdk.inputStream().use { unzipStream(it, platformsRoot) }
            tmpSdk.delete()

            val extracted = File(platformsRoot, "android-37.0")
            if (extracted.exists() && !platformDir.exists()) {
                extracted.renameTo(platformDir)
            }

            val nsCommon = "http://" + "schemas.android." + "com/repository/android/common/02"
            val nsRepo = "http://" + "schemas.android." + "com/sdk/android/repo/repository2/03"
            val nsXsi = "http://" + "www.w3." + "org/2001/XMLSchema-instance"
            File(platformDir, "package.xml").writeText(
                """
                <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
                <ns2:repository xmlns:ns2="$nsCommon"
                                xmlns:ns5="$nsRepo"
                                xmlns:xsi="$nsXsi">
                    <localPackage path="platforms;android-37" obsolete="false">
                        <type-details xsi:type="ns5:platformDetailsType">
                            <api-level>37</api-level>
                            <codename></codename>
                            <layoutlib api="15"/>
                        </type-details>
                        <revision><major>2</major></revision>
                        <display-name>Android SDK Platform 37</display-name>
                    </localPackage>
                </ns2:repository>
                """.trimIndent()
            )
        }

        val licenseDir = File(sdkDir, "licenses").apply { mkdirs() }
        File(licenseDir, "android-sdk-license").writeText(
            "\n24333f8a63b6825ea9c5514f83c2829b004d1fee\nd56f5187479451eabf01fb78af6dfcb131a6481e\n84831b9409646a918e30573bab4c9c91346d8abd"
        )
        onProgress("Toolchain ready!")
    }

    private fun safeSymlink(target: File, link: File) {
        if (target.exists() && !link.exists()) {
            runCatching { Os.symlink(target.absolutePath, link.absolutePath) }
        }
    }

    private fun downloadFile(urlStr: String, dest: File, label: String, onProgress: (String) -> Unit) {
        val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
            instanceFollowRedirects = true
            connectTimeout = 15_000
            readTimeout = 30_000
        }
        val total = conn.contentLengthLong
        var downloaded = 0L
        var lastPct = -1

        conn.inputStream.use { input ->
            dest.outputStream().use { output ->
                val buf = ByteArray(16 * 1024)
                while (true) {
                    val read = input.read(buf)
                    if (read == -1) break
                    output.write(buf, 0, read)
                    downloaded += read
                    if (total > 0) {
                        val pct = ((downloaded * 100) / total).toInt()
                        if (pct != lastPct && pct % 10 == 0) {
                            lastPct = pct
                            onProgress("Downloading $label: $pct%")
                        }
                    }
                }
            }
        }
    }

    private fun unzipStream(stream: InputStream, destDir: File) {
        destDir.mkdirs()
        val canonicalDest = destDir.canonicalPath
        ZipInputStream(stream.buffered()).use { zis ->
            var entry = zis.nextEntry
            while (entry != null) {
                val outFile = File(destDir, entry.name)
                if (!outFile.canonicalPath.startsWith(canonicalDest)) {
                    throw SecurityException("Zip slip blocked: ${entry.name}")
                }
                if (entry.isDirectory) {
                    outFile.mkdirs()
                } else {
                    outFile.parentFile?.mkdirs()
                    outFile.outputStream().use { zis.copyTo(it) }
                }
                zis.closeEntry()
                entry = zis.nextEntry
            }
        }
    }
}
