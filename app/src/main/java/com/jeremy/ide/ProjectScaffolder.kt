package com.jeremy.ide

import android.content.Context
import java.io.File

object ProjectScaffolder {

    fun createComposeProject(
        context: Context,
        workspaceRoot: File,
        appName: String,
        packageName: String
    ): File {
        val safeName = appName.trim().replace(Regex("[^A-Za-z0-9_-]"), "")
        val projectDir = File(workspaceRoot, safeName.ifEmpty { "MyApp" }).apply { mkdirs() }

        // 1. Copy bundled gradle-wrapper.jar & write wrapper properties
        val wrapperDir = File(projectDir, "gradle/wrapper").apply { mkdirs() }
        context.assets.open("gradle-wrapper.jar").use { input ->
            File(wrapperDir, "gradle-wrapper.jar").outputStream().use { input.copyTo(it) }
        }
        File(wrapperDir, "gradle-wrapper.properties").writeText(
            "distributionBase=GRADLE_USER_HOME\ndistributionPath=wrapper/dists\n" +
            "distributionUrl=https\\://services.gradle.org/distributions/gradle-9.4.1-bin.zip\n" +
            "zipStoreBase=GRADLE_USER_HOME\nzipStorePath=wrapper/dists\n"
        )

        // 2. Root settings.gradle.kts, build.gradle.kts & gradle.properties
        File(projectDir, "settings.gradle.kts").writeText(
            """
            pluginManagement { repositories { google(); mavenCentral(); gradlePluginPortal() } }
            dependencyResolutionManagement {
                repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
                repositories { google(); mavenCentral() }
            }
            rootProject.name = "$safeName"
            include(":app")
            """.trimIndent() + "\n"
        )

        File(projectDir, "build.gradle.kts").writeText(
            """
            plugins {
                id("com.android.application") version "9.2.0" apply false
                id("org.jetbrains.kotlin.plugin.compose") version "2.3.10" apply false
            }
            """.trimIndent() + "\n"
        )

        File(projectDir, "gradle.properties").writeText(
            "org.gradle.jvmargs=-Xmx2048m -Dfile.encoding=UTF-8\n" +
            "kotlin.compiler.execution.strategy=in-process\n" +
            "android.useAndroidX=true\n"
        )

        writeAppModule(projectDir, appName, packageName)
        return projectDir
    }

    private fun writeAppModule(projectDir: File, appName: String, packageName: String) {
        val pkgPath = packageName.replace('.', '/')
        val srcDir = File(projectDir, "app/src/main/java/$pkgPath").apply { mkdirs() }

        File(projectDir, "app/build.gradle.kts").writeText(
            """
            plugins {
                id("com.android.application")
                id("org.jetbrains.kotlin.plugin.compose")
            }
            android {
                namespace = "$packageName"
                compileSdk = 37
                defaultConfig {
                    applicationId = "$packageName"
                    minSdk = 24
                    targetSdk = 37
                    versionCode = 1
                    versionName = "1.0"
                }
                buildFeatures { compose = true }
                compileOptions {
                    sourceCompatibility = JavaVersion.VERSION_17
                    targetCompatibility = JavaVersion.VERSION_17
                }
            }
            dependencies {
                implementation(platform("androidx.compose:compose-bom:2025.02.00"))
                implementation("androidx.compose.ui:ui")
                implementation("androidx.compose.material3:material3")
                implementation("androidx.activity:activity-compose:1.10.0")
            }
            """.trimIndent() + "\n"
        )

        val nsAndroid = "http://" + "schemas.android." + "com/apk/res/android"
        File(projectDir, "app/src/main/AndroidManifest.xml").writeText(
            """
            <?xml version="1.0" encoding="utf-8"?>
            <manifest xmlns:android="$nsAndroid">
                <application android:label="$appName" android:theme="@android:style/Theme.Material.NoActionBar">
                    <activity android:name=".MainActivity" android:exported="true">
                        <intent-filter>
                            <action android:name="android.intent.action.MAIN" />
                            <category android:name="android.intent.category.LAUNCHER" />
                        </intent-filter>
                    </activity>
                </application>
            </manifest>
            """.trimIndent() + "\n"
        )

        File(srcDir, "MainActivity.kt").writeText(
            """
            package $packageName

            import android.os.Bundle
            import androidx.activity.ComponentActivity
            import androidx.activity.compose.setContent
            import androidx.activity.enableEdgeToEdge
            import androidx.compose.foundation.layout.*
            import androidx.compose.material3.*
            import androidx.compose.ui.Alignment
            import androidx.compose.ui.Modifier

            class MainActivity : ComponentActivity() {
                override fun onCreate(savedInstanceState: Bundle?) {
                    enableEdgeToEdge()
                    super.onCreate(savedInstanceState)
                    setContent {
                        MaterialTheme(colorScheme = darkColorScheme()) {
                            Surface(modifier = Modifier.fillMaxSize()) {
                                Box(contentAlignment = Alignment.Center) {
                                    Text("Built with PocketStudio on Android 17!")
                                }
                            }
                        }
                    }
                }
            }
            """.trimIndent() + "\n"
        )
    }
}
