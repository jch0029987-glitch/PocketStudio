package com.jeremy.ide

import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import com.jeremy.ide.api.IdeContext
import com.jeremy.ide.api.IdePlugin
import dalvik.system.DexClassLoader
import io.github.rosemoe.sora.widget.CodeEditor
import java.io.File

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val editor = CodeEditor(this).apply {
            setText("package com.jeremy.ide\n\nfun main() {\n    println(\"Hello Android 17!\")\n}\n")
        }

        val ideContext = object : IdeContext {
            override fun appendEditorText(text: String) {
                runOnUiThread { editor.insertText(text, text.length) }
            }
            override fun log(message: String) {
                Log.i("JeremyIDE", message)
            }
        }

        // Load any .apk plugins dropped into filesDir/plugins/
        val pluginDir = File(filesDir, "plugins").apply { mkdirs() }
        pluginDir.listFiles { f -> f.extension == "apk" }?.forEach { apk ->
            runCatching {
                apk.setReadOnly() // Required on Android 14–17
                val loader = DexClassLoader(apk.absolutePath, codeCacheDir.absolutePath, null, classLoader)
                val clazz = loader.loadClass("com.jeremy.sampleplugin.HelloPlugin")
                val plugin = clazz.getDeclaredConstructor().newInstance() as IdePlugin
                plugin.onLoad(ideContext)
            }.onFailure { it.printStackTrace() }
        }

        setContent {
            MaterialTheme {
                Surface(modifier = Modifier.fillMaxSize()) {
                    AndroidView(factory = { editor }, modifier = Modifier.fillMaxSize())
                }
            }
        }
    }
}
