package dev.pystudio

import android.app.Application
import android.content.Context
import android.net.Uri
import androidx.compose.runtime.*
import androidx.documentfile.provider.DocumentFile
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.*
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import java.util.zip.ZipInputStream

val dbExt = setOf("db", "sqlite", "sqlite3", "db3")
fun File.isDb() = extension.lowercase() in dbExt
fun File.entries() = listFiles().orEmpty().filterNot {
    Files.isSymbolicLink(it.toPath()) || it.name in listOf(".packages", "__pycache__", ".git")
}.sortedWith(compareBy({ !it.isDirectory }, { it.name.lowercase() }))
fun File.scan(): Sequence<File> = entries().asSequence().flatMap {
    if (it.isDirectory) it.scan() else sequenceOf(it)
}
fun File.child(relative: String): File {
    require(relative.isNotBlank() && !File(relative).isAbsolute && relative.split('/', '\\').none {
        it in setOf("", ".", "..") || it.contains('\u0000')
    }) { "Enter a relative path inside this folder" }
    val target = resolve(relative)
    require(target.canonicalFile.toPath().startsWith(canonicalFile.toPath())) { "Outside project" }
    return target
}
fun File.fresh(relative: String) = child(relative).also { require(!it.exists()) { "Already exists" } }
fun File.writeSafe(text: String) {
    val staging = File.createTempFile(".save", ".tmp", parentFile)
    try {
        staging.writeText(text)
        Files.move(staging.toPath(), toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
    } finally { staging.delete() }
}

class ProjectStore(val base: File) {
    init { base.mkdirs() }
    fun create(name: String, code: String): File {
        require('/' !in name && '\\' !in name)
        val root = base.fresh(name)
        check(root.mkdir())
        root.resolve("main.py").writeText(code)
        root.resolve("requirements.txt").createNewFile()
        return root
    }
    fun importTree(context: Context, uri: Uri): File {
        val tree = requireNotNull(DocumentFile.fromTreeUri(context, uri))
        val dest = base.fresh(requireNotNull(tree.name))
        fun copy(node: DocumentFile, to: File) {
            if (node.isDirectory) {
                check(to.mkdir())
                node.listFiles().forEach { copy(it, to.fresh(requireNotNull(it.name))) }
            } else requireNotNull(context.contentResolver.openInputStream(node.uri)).use { src ->
                to.outputStream().use { src.copyTo(it) }
            }
        }
        val stage=Files.createTempDirectory(base.parentFile!!.toPath(),"import-").toFile()
        try {
            val content=stage.resolve("content")
            copy(tree,content)
            Files.move(content.toPath(),dest.toPath())
        } finally {
            stage.deleteRecursively()
        }
        return dest
    }
    fun importZip(context:Context, uri:Uri, name:String):File {
        require('/' !in name && '\\' !in name) { "Enter a project name" }
        val dest=base.fresh(name)
        val stage=Files.createTempDirectory(base.parentFile!!.toPath(),"archive-").toFile()
        try {
            ZipInputStream(requireNotNull(context.contentResolver.openInputStream(uri))).use { zip ->
                var count=0
                var total=0L
                val buffer=ByteArray(65536)
                while(true) {
                    val entry=zip.nextEntry ?: break
                    require(++count<=100000) { "Too many files in archive" }
                    val file=stage.child(entry.name.trimEnd('/'))
                    if(entry.isDirectory) { check(file.isDirectory || file.mkdirs()); continue }
                    file.parentFile!!.mkdirs()
                    check(file.createNewFile()) { "Duplicate path in archive" }
                    file.outputStream().use { output ->
                        while(true) {
                            val bytes=zip.read(buffer)
                            if(bytes<0)break
                            total+=bytes
                            require(total<=1024L*1024*1024) { "Project exceeds the 1 GiB ZIP import limit" }
                            output.write(buffer,0,bytes)
                        }
                    }
                }
                require(count>0) { "Empty or invalid ZIP file" }
            }
            Files.move(stage.toPath(),dest.toPath())
            return dest
        } finally {
            if(stage.exists())stage.deleteRecursively()
        }
    }
    fun export(context: Context, uri: Uri, root: File) {
        ZipOutputStream(requireNotNull(context.contentResolver.openOutputStream(uri))).use { zip ->
            root.scan().forEach { file ->
                zip.putNextEntry(ZipEntry(file.relativeTo(root).invariantSeparatorsPath))
                file.inputStream().use { it.copyTo(zip) }
                zip.closeEntry()
            }
        }
    }
}

enum class Page(val label: String) {
    Home("Workspace"), Files("Projects"), Editor("Editor"), Terminal("Terminal"),
    Data("Databases"), Packages("Packages"), Cloud("Cloud connections"), Settings("Settings"), Tools("Developer tools"),
    Tests("Test runner"), History("File history"), Relations("Relationships"), Configs("Run configurations"),
    Preview("Localhost preview"), GitHub("GitHub"), Palette("Command palette"), Problems("Problems"),
    Snapshots("Project snapshots"), Rename("Rename symbol"), Assistant("Local AI")
}
class Document(val file: File, initial: String) {
    var text by mutableStateOf(initial)
    var saved by mutableStateOf(initial)
    var cursor = 0
    val dirty get() = text != saved
    val breaks = mutableStateListOf<Int>()
}
data class Prompt(val title: String, val initial: String?, val action: (String) -> Unit)
class Studio(val app: Application) : AndroidViewModel(app) {
    val prefs = app.getSharedPreferences("studio", Context.MODE_PRIVATE)
    private fun needsWelcome(): Boolean {
        if (!prefs.contains("welcomeComplete")) {
            val existingWorkspace = app.filesDir.resolve("projects").listFiles().orEmpty().any { it.isDirectory }
            prefs.edit().putBoolean("welcomeComplete", existingWorkspace).apply()
        }
        return !prefs.getBoolean("welcomeComplete", false)
    }
    var welcome by mutableStateOf(needsWelcome())
    private val updates = ReleaseUpdates(app)
    var updateTag by mutableStateOf<String?>(null)
        private set
    fun checkForUpdate() = viewModelScope.launch {
        val installed = app.packageManager.getPackageInfo(app.packageName, 0).versionName.orEmpty()
        withContext(Dispatchers.IO) {
            try { updates.refresh() } catch (_: java.io.IOException) { }
            catch (_: org.json.JSONException) { }
        }
        updateTag = updates.available(System.currentTimeMillis(), installed)
    }
    fun deferUpdate() {
        updateTag?.let { updates.remindLater(it, System.currentTimeMillis()) }
        updateTag = null
    }
    val store = ProjectStore(app.filesDir.resolve("projects"))
    var root by mutableStateOf(store.base.entries().firstOrNull { it.name == prefs.getString("project","") }
        ?: store.base.entries().firstOrNull { it.isDirectory }
        ?: store.create("Workspace", "print(\"Hello from PyDa!\")\n"))
    var folder by mutableStateOf(root)
    var page by mutableStateOf(Page.Home)
    var aiContext by mutableStateOf("")
    var revision by mutableIntStateOf(0)
    var prompt by mutableStateOf<Prompt?>(null)
    var message by mutableStateOf("")
    var db by mutableStateOf<File?>(null)
    var runtime by mutableStateOf("Starting Python…")
    val runtimes = RuntimeStore(app)
    var selectedRuntime by mutableStateOf(prefs.getString("runtime:" + root.path,"").orEmpty())
    val projectRuntime get() = runtimes.catalog.find { it.release == selectedRuntime }?.let {
        "Python ${it.version} · ${it.abi}"
    } ?: runtime
    var dark by mutableStateOf(prefs.getBoolean("dark",true))
    var wrap by mutableStateOf(prefs.getBoolean("wrap",false))
    var font by mutableIntStateOf(prefs.getInt("font",15))
    var indent by mutableStateOf(prefs.getString("indent","    ")!!)
    val tabs = mutableStateListOf<Document>()
    var active by mutableStateOf<Document?>(null)
    val sessions = mutableStateListOf(Terminal(app, 0))
    var terminal by mutableStateOf(sessions.first())
    var panel by mutableStateOf(false)
    var panelHeight by mutableFloatStateOf(210f)
    val recent = mutableStateListOf<File>()
    init {
        prefs.getString("recent","").orEmpty().split('\n').filter { it.isNotEmpty() }
            .map(::File).filter { it.isFile }.let { recent.addAll(it) }
        verify()
    }
    fun verify() = work({ python(app).getModule("assist").callAttr("verify").toString() }) { runtime = it }
    fun settings() {
        prefs.edit().putBoolean("wrap",wrap).putBoolean("dark",dark).putInt("font",font)
            .putString("indent",indent).apply()
    }
    fun guard(block: () -> Unit) {
        try { block() } catch (e: Exception) { message = e.message ?: e.toString() }
    }
    fun <T> work(task: () -> T, done: (T) -> Unit) = viewModelScope.launch {
        try { done(withContext(Dispatchers.IO) { task() }) }
        catch (e: CancellationException) { throw e }
        catch (e: Exception) { message = e.message ?: e.toString() }
    }
    fun ask(title: String, initial: String = "", action: (String) -> Unit) {
        prompt = Prompt(title, initial, action)
    }
    fun confirm(title: String, action: () -> Unit) { prompt = Prompt(title, null) { action() } }
    fun save(doc: Document) {
        if (doc.dirty) {
            if(doc.file.isFile) historyStore.checkpoint(doc.file,doc.file.readText())
            doc.file.writeSafe(doc.text)
            doc.saved = doc.text
            revision++
        }
    }
    fun saveAll() = tabs.forEach(::save)
    val historyStore by lazy { FileHistory(app.filesDir.resolve("file-history")) }
    val privateProject get()=app.filesDir.resolve("run-profiles").resolve(pathKey(root)).apply{mkdirs()}
    var githubToken by mutableStateOf("")
    var githubAccount by mutableStateOf("")
    fun select(project: File) {
        if (root != project) {
            aiContext=""
            saveAll()
            sessions.filter { it.busy }.forEach { it.stop("Project changed") }
            tabs.clear()
            active = null
            db = null
            root = project
            selectedRuntime = prefs.getString("runtime:" + project.path,"").orEmpty()
        }
        folder = project
        prefs.edit().putString("project",project.name).apply()
        project.setLastModified(System.currentTimeMillis())
        revision++
        page = Page.Files
    }
    fun open(file: File) = guard {
        if (!file.toPath().startsWith(root.toPath())) select(store.base.child(file.relativeTo(store.base).firstComponent()))
        if (file.isDb()) { db = file; page = Page.Data; return@guard }
        require(file.length() <= 1500000) { "Text editor limit is 1.5 MB" }
        active = tabs.find { it.file == file } ?: Document(file, file.readBytes().decodeToString(throwOnInvalidSequence = true)
            .also { require('\u0000' !in it) { "Binary file" } }).also { tabs.add(it) }
        recent.remove(file)
        recent.add(0,file)
        if (recent.size > 8) recent.removeAt(8)
        prefs.edit().putString("recent", recent.joinToString("\n") { it.path }).apply()
        page = Page.Editor
    }
    fun close(doc: Document) {
        save(doc)
        tabs.remove(doc)
        if (active == doc) active = tabs.lastOrNull()
    }
    fun detach(file: File) {
        tabs.filter { it.file.toPath().startsWith(file.toPath()) }.forEach(::close)
        if (db?.toPath()?.startsWith(file.toPath()) == true) db = null
        recent.removeAll { it.toPath().startsWith(file.toPath()) }
    }
    fun newFile(dir: File = folder) = ask("New file", "main.py") {
        val file = dir.fresh(it)
        file.parentFile!!.mkdirs()
        check(file.createNewFile())
        revision++
        open(file)
    }
    fun addSession() {
        val index = slots.indices.firstOrNull { i -> sessions.none { it.index == i } }
            ?: error("All five Python processes are in use")
        terminal = Terminal(app,index).also { sessions.add(it) }
    }
    fun run(command: String, split: Boolean = false) = guard {
        saveAll()
        if (terminal.busy) terminal = sessions.firstOrNull { !it.busy } ?: run { addSession(); terminal }
        terminal.send(root, command,githubToken,githubAccount)
        if (split) panel = true else page = Page.Terminal
    }
    override fun onCleared() { sessions.forEach { it.stop() } }
}
private fun File.firstComponent() = invariantSeparatorsPath.substringBefore('/')
fun shellArg(value: String) = "'" + value.replace("'", "'\\''") + "'"
