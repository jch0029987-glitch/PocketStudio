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

private fun listEditableFiles(projectDir: File): List<File> {
    return projectDir.walkTopDown()
        .onEnter { it.name !in setOf("build", ".gradle", "wrapper") }
        .filter { it.isFile && it.extension in setOf("kt", "kts", "xml", "properties", "json") }
        .sortedBy { it.relativeTo(projectDir).path }
        .toList()
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PocketStudioApp() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val drawerState = rememberDrawerState(DrawerValue.Closed)
    val toolchain = remember { ToolchainManager(context) }
    val buildRunner = remember { GradleBuildRunner(context, toolchain) }

    val workspaceRoot = remember { File(context.filesDir, "workspace").apply { mkdirs() } }
    var activeProject by remember {
        mutableStateOf(
            workspaceRoot.listFiles()?.firstOrNull { it.isDirectory }
                ?: ProjectScaffolder.createComposeProject(context, workspaceRoot, "MyApp", "com.jeremy.myapp")
        )
    }
    var files by remember(activeProject) { mutableStateOf(listEditableFiles(activeProject)) }
    var activeFile by remember(activeProject) { mutableStateOf(files.firstOrNull { it.name == "MainActivity.kt" } ?: files.firstOrNull()) }
    var consoleOutput by remember { mutableStateOf("Project: ${activeProject.name}\n") }
    var isBusy by remember { mutableStateOf(false) }
    var showNewFile by remember { mutableStateOf(false) }
    var showNewProject by remember { mutableStateOf(false) }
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
            ModalDrawerSheet(modifier = Modifier.width(280.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(activeProject.name, style = MaterialTheme.typography.titleMedium)
                    Row {
                        IconButton(onClick = { showNewProject = true }) { Icon(Icons.Default.CreateNewFolder, "New Project") }
                        IconButton(onClick = { showNewFile = true }) { Icon(Icons.Default.NoteAdd, "New File") }
                    }
                }
                HorizontalDivider()
                LazyColumn {
                    items(files) { file ->
                        NavigationDrawerItem(
                            icon = { Icon(Icons.Default.Description, null) },
                            label = { Text(file.relativeTo(activeProject).path, maxLines = 1) },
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
                    title = { Text(activeFile?.name ?: activeProject.name) },
                    navigationIcon = {
                        IconButton(onClick = { scope.launch { drawerState.open() } }) { Icon(Icons.Default.Menu, "Files") }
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
                                buildRunner.runBuild(activeProject) { consoleOutput += it }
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
                        val created = File(activeFile?.parentFile ?: activeProject, name.trim()).apply { writeText("") }
                        files = listEditableFiles(activeProject)
                        activeFile = created
                    }
                    showNewFile = false
                }) { Text("Create") }
            },
            dismissButton = { TextButton(onClick = { showNewFile = false }) { Text("Cancel") } }
        )
    }

    if (showNewProject) {
        var appName by remember { mutableStateOf("DemoApp") }
        var pkgName by remember { mutableStateOf("com.jeremy.demo") }
        AlertDialog(
            onDismissRequest = { showNewProject = false },
            title = { Text("New Android 17 Project") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = appName, onValueChange = { appName = it }, label = { Text("App Name") }, singleLine = true)
                    OutlinedTextField(value = pkgName, onValueChange = { pkgName = it }, label = { Text("Package Name") }, singleLine = true)
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    if (appName.isNotBlank() && pkgName.isNotBlank()) {
                        activeProject = ProjectScaffolder.createComposeProject(context, workspaceRoot, appName, pkgName)
                        consoleOutput += "Created project: ${activeProject.name}\n"
                    }
                    showNewProject = false
                }) { Text("Create") }
            },
            dismissButton = { TextButton(onClick = { showNewProject = false }) { Text("Cancel") } }
        )
    }
}
