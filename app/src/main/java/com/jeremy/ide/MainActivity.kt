package com.jeremy.ide

import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.jeremy.ide.api.IdeContext
import io.github.rosemoe.sora.widget.CodeEditor
import kotlinx.coroutines.launch
import java.io.File

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                PocketStudioApp()
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PocketStudioApp() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val drawerState = rememberDrawerState(DrawerValue.Closed)
    val toolchain = remember { ToolchainManager(context) }
    val buildRunner = remember { GradleBuildRunner(context, toolchain) }

    val workspaceDir = remember {
        File(context.filesDir, "workspace").apply {
            mkdirs()
            val sample = File(this, "Main.kt")
            if (!sample.exists()) {
                sample.writeText("package com.jeremy.app\n\nfun main() {\n    println(\"Hello PocketStudio!\")\n}\n")
            }
        }
    }

    var files by remember { mutableStateOf(workspaceDir.listFiles()?.toList().orEmpty()) }
    var activeFile by remember { mutableStateOf(files.firstOrNull()) }
    var consoleOutput by remember { mutableStateOf("PocketStudio ready.\n") }
    var isBusy by remember { mutableStateOf(false) }
    var showNewFile by remember { mutableStateOf(false) }
    val consoleScroll = rememberScrollState()
    val editor = remember { CodeEditor(context).apply { textSizePx = 38f } }

    LaunchedEffect(activeFile) { activeFile?.takeIf { it.exists() }?.let { editor.setText(it.readText()) } }
    LaunchedEffect(consoleOutput) { consoleScroll.animateScrollTo(consoleScroll.maxValue) }

    val ideContext = remember {
        object : IdeContext {
            override fun appendEditorText(text: String) { editor.post { editor.insertText(text, text.length) } }
            override fun log(message: String) { consoleOutput += "[Plugin] $message\n" }
        }
    }

    LaunchedEffect(Unit) {
        File(context.filesDir, "plugins").apply { mkdirs() }
            .listFiles { f -> f.extension == "apk" }
            ?.forEach { apk ->
                PluginLoader.loadApk(context, apk, ideContext)
                    .onSuccess { consoleOutput += "Loaded plugin: ${it.name}\n" }
                    .onFailure { consoleOutput += "Plugin error: ${it.message}\n" }
            }
    }

    val pluginPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        uri?.let {
            val dest = File(File(context.filesDir, "plugins").apply { mkdirs() }, "plugin_${System.currentTimeMillis()}.apk")
            context.contentResolver.openInputStream(it)?.use { i -> dest.outputStream().use { o -> i.copyTo(o) } }
            PluginLoader.loadApk(context, dest, ideContext)
                .onSuccess { p -> consoleOutput += "Loaded plugin: ${p.name}\n" }
                .onFailure { e -> consoleOutput += "Plugin error: ${e.message}\n" }
        }
    }

    ModalNavigationDrawer(
        drawerState = drawerState,
        drawerContent = {
            ModalDrawerSheet(modifier = Modifier.width(260.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(16.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Workspace", style = MaterialTheme.typography.titleMedium)
                    IconButton(onClick = { showNewFile = true }) { Icon(Icons.Default.NoteAdd, "New") }
                }
                HorizontalDivider()
                LazyColumn {
                    items(files) { file ->
                        NavigationDrawerItem(
                            icon = { Icon(Icons.Default.Description, null) },
                            label = { Text(file.name) },
                            selected = file == activeFile,
                            onClick = {
                                activeFile?.writeText(editor.text.toString())
                                activeFile = file
                                scope.launch { drawerState.close() }
                            },
                            modifier = Modifier.padding(NavigationDrawerItemDefaults.ItemPadding)
                        )
                    }
                }
            }
        }
    ) {
        Scaffold(
            modifier = Modifier.fillMaxSize().imePadding(),
            topBar = {
                TopAppBar(
                    title = { Text(activeFile?.name ?: "PocketStudio") },
                    navigationIcon = {
                        IconButton(onClick = { scope.launch { drawerState.open() } }) {
                            Icon(Icons.Default.Menu, "Files")
                        }
                    },
                    actions = {
                        IconButton(enabled = !isBusy, onClick = {
                            scope.launch {
                                isBusy = true
                                runCatching { toolchain.bootstrap { consoleOutput += "$it\n" } }
                                    .onFailure { consoleOutput += "Error: ${it.message}\n" }
                                isBusy = false
                            }
                        }) { Icon(Icons.Default.CloudDownload, "Setup SDK") }

                        IconButton(enabled = !isBusy, onClick = {
                            activeFile?.writeText(editor.text.toString())
                            scope.launch {
                                isBusy = true
                                buildRunner.runBuild(workspaceDir) { consoleOutput += it }
                                isBusy = false
                            }
                        }) { Icon(Icons.Default.PlayArrow, "Build") }

                        IconButton(onClick = {
                            activeFile?.writeText(editor.text.toString())
                            Toast.makeText(context, "Saved", Toast.LENGTH_SHORT).show()
                        }) { Icon(Icons.Default.Save, "Save") }

                        IconButton(onClick = { pluginPicker.launch(arrayOf("application/vnd.android.package-archive")) }) {
                            Icon(Icons.Default.Extension, "Plugins")
                        }
                    }
                )
            },
            bottomBar = {
                Surface(tonalElevation = 3.dp, modifier = Modifier.navigationBarsPadding()) {
                    val symbols = listOf("{", "}", "(", ")", "[", "]", ";", "=", "\"", ".", "->")
                    Row(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(6.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        symbols.forEach { sym ->
                            FilledTonalButton(
                                onClick = { editor.insertText(sym, sym.length) },
                                contentPadding = PaddingValues(horizontal = 10.dp),
                                modifier = Modifier.height(34.dp)
                            ) { Text(sym, fontFamily = FontFamily.Monospace) }
                        }
                    }
                }
            }
        ) { pad ->
            Column(modifier = Modifier.fillMaxSize().padding(pad)) {
                if (isBusy) LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                AndroidView(factory = { editor }, modifier = Modifier.fillMaxWidth().weight(0.7f))
                HorizontalDivider()
                Surface(color = MaterialTheme.colorScheme.surfaceContainerLowest, modifier = Modifier.fillMaxWidth().weight(0.3f)) {
                    Text(
                        text = consoleOutput,
                        fontFamily = FontFamily.Monospace,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.fillMaxSize().verticalScroll(consoleScroll).padding(8.dp)
                    )
                }
            }
        }
    }

    if (showNewFile) {
        var name by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showNewFile = false },
            title = { Text("New File") },
            text = { OutlinedTextField(value = name, onValueChange = { name = it }, singleLine = true) },
            confirmButton = {
                TextButton(onClick = {
                    if (name.isNotBlank()) {
                        val created = File(workspaceDir, name.trim()).apply { writeText("") }
                        files = workspaceDir.listFiles()?.toList().orEmpty()
                        activeFile = created
                    }
                    showNewFile = false
                }) { Text("Create") }
            },
            dismissButton = { TextButton(onClick = { showNewFile = false }) { Text("Cancel") } }
        )
    }
}
