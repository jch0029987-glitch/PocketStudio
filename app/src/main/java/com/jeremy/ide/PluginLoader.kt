package com.jeremy.ide

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import com.jeremy.ide.api.IdeContext
import com.jeremy.ide.api.IdePlugin
import dalvik.system.DexClassLoader
import java.io.File

object PluginLoader {
    fun loadApk(context: Context, apkFile: File, ideContext: IdeContext): Result<IdePlugin> {
        return runCatching {
            apkFile.setReadOnly()
            val pm = context.packageManager
            val pkgInfo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getPackageArchiveInfo(
                    apkFile.absolutePath,
                    PackageManager.PackageInfoFlags.of(PackageManager.GET_META_DATA.toLong())
                )
            } else {
                @Suppress("DEPRECATION")
                pm.getPackageArchiveInfo(apkFile.absolutePath, PackageManager.GET_META_DATA)
            }

            val entryClass = pkgInfo?.applicationInfo?.metaData
                ?.getString("com.jeremy.ide.plugin.entry")
                ?: error("Missing com.jeremy.ide.plugin.entry meta-data")

            val loader = DexClassLoader(
                apkFile.absolutePath,
                context.codeCacheDir.absolutePath,
                null,
                context.classLoader
            )
            val plugin = loader.loadClass(entryClass)
                .getDeclaredConstructor()
                .newInstance() as IdePlugin

            plugin.onLoad(ideContext)
            plugin
        }
    }
}
